package pl.teczar.szuflada.rec

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pojedyncza sesja przechwytywania mikrofonu i kodowania do AAC-LC.
 *
 * Wątek czytający robi trzy rzeczy w pętli: odbiera wyjście kodeka do dziennika
 * ADTS, pobiera PCM z AudioRecord i wrzuca go do MediaCodec. Zatrzymanie jest
 * miękkie: ustawiamy flagę, przerywamy blokujący odczyt, a wątek domyka strumień
 * (EOS), syncuje dziennik i dopiero wtedy zwalnia kodek oraz mikrofon.
 */
@SuppressLint("MissingPermission")
internal class RecordingEngine(
    private val context: Context,
    private val meetingId: String,
    private val startedAtUtcMs: Long,
    private val zoneId: String,
    private val accountId: String?,
    private val rootFolderId: String?,
    /** Wznowienie po pauzie: dopisujemy do istniejącego dziennika zamiast kasować sesję. */
    private val append: Boolean = false
) {

    data class CaptureResult(
        val params: RecordingParams,
        val csd0: ByteArray?,
        val frameCount: Long,
        val durationMs: Long,
        val error: String?
    )

    @Volatile
    var totalSamples: Long = 0L
        private set

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var error: String? = null
        private set

    @Volatile
    private var captureResult: CaptureResult? = null

    private var audioRecord: AudioRecord? = null
    private var codec: MediaCodec? = null
    private var journal: FrameJournal? = null
    private var thread: Thread? = null

    private val stopRequested = AtomicBoolean(false)

    private var sampleRate = 48_000
    private var channels = 1
    private var bitRate = 64_000
    private var objectType = MediaCodecInfo.CodecProfileLevel.AACObjectLC

    @Volatile
    private var outputRate = 48_000
    @Volatile
    private var outputChannels = 1
    @Volatile
    private var csd0: ByteArray? = null

    private var metaFile: File? = null
    private var lastMetaWriteMs = 0L
    private var inputSamples = 0L

    @Volatile
    private var outputFrames = 0L
    private var lastSpaceCheckMs = 0L

    fun start(): StartResult {
        if (isRunning) return StartResult(false, "Nagrywanie już trwa.")
        if (stopRequested.get()) return StartResult(false, "Nagrywanie zostało zatrzymane.")

        val candidates = runCatching { codecCandidates() }.getOrElse { emptyList() }
        if (candidates.isEmpty()) {
            return StartResult(false, "Urządzenie nie udostępnia kodera AAC-LC.")
        }

        var lastError: Throwable? = null
        for (choice in candidates) {
            var record: AudioRecord? = null
            var encoder: MediaCodec? = null
            try {
                val openedEncoder = openCodec(choice)
                encoder = openedEncoder
                val openedRecord = openAudioRecord(choice.sampleRate)
                record = openedRecord
                openedRecord.startRecording()
                if (openedRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("Mikrofon nie rozpoczął zapisu")
                }

                audioRecord = openedRecord
                codec = openedEncoder
                sampleRate = choice.sampleRate
                channels = 1
                bitRate = choice.bitRate
                outputRate = sampleRate
                outputChannels = channels

                val dir = RecordingStorage.sessionDir(context, meetingId)
                // Wznowienie po pauzie dopisuje do tego samego dziennika — sesji nie kasujemy.
                if (dir.exists() && !append) dir.deleteRecursively()
                if (!dir.mkdirs() && !dir.isDirectory) {
                    throw IllegalStateException("Nie można utworzyć katalogu nagrania")
                }
                val journalFile = File(dir, "frame.log")
                metaFile = File(dir, "meta.json")
                val seeded = if (append) JournalReader.truncateIncompleteTail(journalFile) else null
                journal = FrameJournal(journalFile).also { sink ->
                    if (seeded != null) {
                        sink.seed(seeded.frameCount, seeded.completeBytes)
                        totalSamples = seeded.frameCount * Adts.SAMPLES_PER_FRAME
                    }
                }
                writeMeta(force = true, completed = false)

                isRunning = true
                thread = Thread({ recordLoop() }, "szuflada-recorder").apply {
                    isDaemon = true
                    start()
                }
                Log.i("Szuflada", "Nagrywanie: ${sampleRate} Hz, mono, ${bitRate / 1000} kb/s AAC-LC")
                return StartResult(true)
            } catch (t: Throwable) {
                lastError = t
                Log.w("Szuflada", "Nie udało się otworzyć pary mikrofon/koder dla ${choice.sampleRate} Hz", t)
                isRunning = false
                journal?.close()
                journal = null
                runCatching { record?.stop() }
                runCatching { record?.release() }
                runCatching { encoder?.stop() }
                runCatching { encoder?.release() }
                // Przy wznowieniu katalog z dziennikiem zostaje — nie tracimy dotychczasowego nagrania.
                if (!append) runCatching { RecordingStorage.sessionDir(context, meetingId).deleteRecursively() }
                audioRecord = null
                codec = null
            }
        }

        val reason = when {
            lastError is SecurityException ->
                "Brak zgody na mikrofon. Zezwól na dostęp do mikrofonu w Ustawieniach."
            else ->
                "Nie można otworzyć mikrofonu. Może być używany przez inną aplikację."
        }
        return StartResult(false, reason)
    }

    /** Prosi wątek o zakończenie; AudioRecord.stop() odblokowuje read(). */
    fun requestStop() {
        stopRequested.set(true)
        runCatching { audioRecord?.stop() }
    }

    fun awaitFinished(timeoutMs: Long): Boolean {
        val t = thread ?: return true
        runCatching { t.join(timeoutMs) }
        return !t.isAlive
    }

    fun resultOrNull(): CaptureResult? = captureResult

    /** Identyfikator sesji AudioRecord — pozwala rozpoznać własne wyciszenie przez system. */
    fun audioSessionId(): Int =
        runCatching { audioRecord?.audioSessionId ?: 0 }.getOrDefault(0)

    /** Parametry obowiązujące w tej chwili — po zmianie formatu przez kodek też aktualne. */
    fun currentParams(): RecordingParams = RecordingParams(
        sampleRate = outputRate,
        channels = outputChannels,
        bitRate = bitRate,
        mime = MIME_TYPE,
        startedAtUtcMs = startedAtUtcMs,
        zoneId = zoneId
    )

    fun elapsedMs(): Long = if (outputRate <= 0) 0L else totalSamples * 1000L / outputRate

    // ------------------------------------------------------------------ kodowanie

    private fun recordLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val record = audioRecord ?: return
        val encoder = codec ?: return
        val sink = journal ?: return
        val info = MediaCodec.BufferInfo()
        val pcm = ByteArray(READ_BUFFER_BYTES)
        var fatal: String? = null

        try {
            while (!stopRequested.get()) {
                drainEncoder(encoder, sink, info, endOfStream = false)
                if (stopRequested.get()) break

                val inputIndex = encoder.dequeueInputBuffer(INPUT_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val input = encoder.getInputBuffer(inputIndex)
                    if (input == null) {
                        runCatching { encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0) }
                        continue
                    }
                    input.clear()
                    val capacity = (minOf(input.remaining(), pcm.size) / 2) * 2
                    if (capacity < 2) {
                        runCatching { encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0) }
                        continue
                    }

                    val read = record.read(pcm, 0, capacity)
                    when {
                        read > 0 -> {
                            input.put(pcm, 0, read)
                            val pts = inputPtsUs()
                            encoder.queueInputBuffer(inputIndex, 0, read, pts, 0)
                            inputSamples += read.toLong() / (2L * channels)
                        }
                        read == AudioRecord.ERROR_DEAD_OBJECT -> {
                            fatal = MIC_LOST
                            runCatching { encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0) }
                            break
                        }
                        read < 0 -> {
                            if (stopRequested.get()) {
                                runCatching { encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0) }
                                break
                            }
                            fatal = MIC_FAILED
                            runCatching { encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0) }
                            break
                        }
                        else -> runCatching {
                            encoder.queueInputBuffer(inputIndex, 0, 0, inputPtsUs(), 0)
                        }
                    }
                }

                val spaceProblem = checkFreeSpace()
                if (spaceProblem != null) {
                    fatal = spaceProblem
                    break
                }
            }
        } catch (t: Throwable) {
            if (!stopRequested.get()) {
                Log.e("Szuflada", "Błąd pętli kodowania", t)
                fatal = if (t is java.io.IOException) WRITE_FAILED else ENCODER_FAILED
            }
        } finally {
            if (fatal != null) error = fatal
            finishEncoding(encoder, sink, info)
        }
    }

    private fun finishEncoding(encoder: MediaCodec, sink: FrameJournal, info: MediaCodec.BufferInfo) {
        runCatching { drainEncoder(encoder, sink, info, endOfStream = true) }
            .onFailure { Log.w("Szuflada", "Nie udało się opróżnić kodeka", it) }

        sink.syncIfDue(force = true)
        writeMeta(force = true, completed = true)

        runCatching { encoder.stop() }
        runCatching { encoder.release() }
        val record = audioRecord
        runCatching { record?.stop() }
        runCatching { record?.release() }

        codec = null
        audioRecord = null
        sink.close()
        isRunning = false

        captureResult = CaptureResult(
            params = RecordingParams(
                sampleRate = outputRate,
                channels = outputChannels,
                bitRate = bitRate,
                mime = MIME_TYPE,
                startedAtUtcMs = startedAtUtcMs,
                zoneId = zoneId
            ),
            csd0 = csd0,
            frameCount = sink.frameCount,
            durationMs = durationMs(),
            error = error
        )
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        sink: FrameJournal,
        info: MediaCodec.BufferInfo,
        endOfStream: Boolean
    ) {
        if (endOfStream) queueEndOfStream(encoder)

        val deadline = if (endOfStream) SystemClock.elapsedRealtime() + EOS_DRAIN_TIMEOUT_MS else 0L
        while (true) {
            val outIndex = try {
                encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            } catch (t: IllegalStateException) {
                Log.w("Szuflada", "Kodek zakończył pracę podczas opróżniania", t)
                return
            }

            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    if (SystemClock.elapsedRealtime() >= deadline) return
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> applyOutputFormat(encoder)
                outIndex >= 0 -> {
                    val buffer = runCatching { encoder.getOutputBuffer(outIndex) }.getOrNull()
                    if (buffer != null && info.size > 0) {
                        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            if (csd0 == null) csd0 = copyBytes(buffer, info)
                        } else {
                            appendFrame(sink, buffer, info)
                        }
                    }
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    runCatching { encoder.releaseOutputBuffer(outIndex, false) }
                    if (eos) return
                }
                else -> {
                    if (!endOfStream) return
                }
            }
        }
    }

    private fun queueEndOfStream(encoder: MediaCodec) {
        val deadline = SystemClock.elapsedRealtime() + EOS_INPUT_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            val index = runCatching { encoder.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
            if (index >= 0) {
                runCatching {
                    encoder.queueInputBuffer(
                        index, 0, 0, inputPtsUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                }
                return
            }
        }
    }

    private fun applyOutputFormat(encoder: MediaCodec) {
        val format = runCatching { encoder.outputFormat }.getOrNull() ?: return
        val rate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
            .getOrDefault(sampleRate)
        val channelCount = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
            .getOrDefault(channels)
        if (rate > 0) outputRate = rate
        if (channelCount > 0) outputChannels = channelCount

        val profile = runCatching { format.getInteger(MediaFormat.KEY_AAC_PROFILE) }
            .getOrDefault(MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        if (profile > 0) objectType = profile

        if (csd0 == null) {
            val buffer = runCatching { format.getByteBuffer("csd-0") }.getOrNull()
            if (buffer != null) {
                val duplicate = buffer.duplicate()
                val bytes = ByteArray(duplicate.remaining())
                duplicate.get(bytes)
                if (bytes.isNotEmpty()) csd0 = bytes
            }
        }
        writeMeta(force = true, completed = false)
    }

    private fun appendFrame(sink: FrameJournal, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        val payload = copyBytes(buffer, info)
        if (payload.isEmpty()) return
        val frame = Adts.buildFrame(payload, payload.size, outputRate, outputChannels, objectType)
        sink.append(frame)
        outputFrames++
        totalSamples += Adts.SAMPLES_PER_FRAME

        val now = SystemClock.elapsedRealtime()
        if (sink.syncIfDue(now)) writeMeta(force = false, completed = false)
    }

    private fun copyBytes(buffer: ByteBuffer, info: MediaCodec.BufferInfo): ByteArray {
        val duplicate = buffer.duplicate()
        val start = info.offset.coerceAtLeast(0)
        val size = info.size.coerceAtLeast(0)
        duplicate.position(start)
        duplicate.limit((start + size).coerceAtMost(duplicate.capacity()))
        val bytes = ByteArray(duplicate.remaining())
        duplicate.get(bytes)
        return bytes
    }

    private fun inputPtsUs(): Long = inputSamples * 1_000_000L / sampleRate.coerceAtLeast(1)

    private fun durationMs(): Long =
        if (outputRate <= 0) 0L else totalSamples * 1000L / outputRate

    private fun checkFreeSpace(): String? {
        val now = SystemClock.elapsedRealtime()
        if (now - lastSpaceCheckMs < SPACE_CHECK_INTERVAL_MS) return null
        lastSpaceCheckMs = now
        // Zapas musi pomieścić dziennik oraz tymczasowy M4A przy domykaniu.
        val journalBytes = journal?.byteCount ?: 0L
        return if (RecordingStorage.hasRoomToContinue(context, journalBytes)) null else NO_SPACE
    }

    private fun writeMeta(force: Boolean, completed: Boolean) {
        val sink = journal ?: return
        val file = metaFile ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastMetaWriteMs < META_INTERVAL_MS) return
        lastMetaWriteMs = now

        val meta = RecordingMeta(
            meetingId = meetingId,
            sampleRate = outputRate,
            channels = outputChannels,
            bitRate = bitRate,
            mime = MIME_TYPE,
            aacProfile = objectType,
            startedAtUtcMs = startedAtUtcMs,
            zoneId = zoneId,
            frameCount = sink.frameCount,
            durationMs = durationMs(),
            csd0 = csd0,
            accountId = accountId,
            rootFolderId = rootFolderId,
            completed = completed
        )
        runCatching { meta.write(file) }
            .onFailure { Log.w("Szuflada", "Nie udało się zapisać meta.json", it) }
    }

    // ------------------------------------------------------------------ negocjacja

    private data class CodecChoice(val codecName: String?, val sampleRate: Int, val bitRate: Int)

    private fun codecCandidates(): List<CodecChoice> {
        val preferredRates = intArrayOf(48_000, 44_100, 32_000, 24_000, 22_050, 16_000)
        val result = LinkedHashSet<CodecChoice>()
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)

        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(MIME_TYPE, ignoreCase = true) }) continue
            val caps = runCatching { info.getCapabilitiesForType(MIME_TYPE) }.getOrNull() ?: continue
            val audio = caps as? MediaCodecInfo.AudioCapabilities ?: continue
            val hasLc = caps.profileLevels.isEmpty() ||
                caps.profileLevels.any {
                    it.profile == MediaCodecInfo.CodecProfileLevel.AACObjectLC
                }
            if (!hasLc) continue

            val rate = preferredRates.firstOrNull {
                audio.isSampleRateSupported(it) && audioRecordSupports(it)
            } ?: continue
            val mono = runCatching {
                audio.minInputChannelCount <= 1 && audio.maxInputChannelCount >= 1
            }.getOrDefault(true)
            if (!mono) continue

            val range = runCatching { audio.bitrateRange }.getOrNull()
            val chosenBitRate = if (range != null) {
                64_000.coerceIn(range.lower, range.upper)
            } else {
                64_000
            }
            result.add(CodecChoice(info.name, rate, chosenBitRate))
        }

        // Koder domyślny: przydatny, gdy producent nie raportuje AudioCapabilities.
        val fallbackRate = preferredRates.firstOrNull { audioRecordSupports(it) } ?: 48_000
        result.add(CodecChoice(null, fallbackRate, 64_000))
        return result.toList()
    }

    private fun audioRecordSupports(sampleRate: Int): Boolean = runCatching {
        AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ) > 0
    }.getOrDefault(false)

    private fun openCodec(choice: CodecChoice): MediaCodec {
        val encoder = if (choice.codecName != null) {
            MediaCodec.createByCodecName(choice.codecName)
        } else {
            MediaCodec.createEncoderByType(MIME_TYPE)
        }
        try {
            val format = MediaFormat.createAudioFormat(MIME_TYPE, choice.sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, choice.bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
            }
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            return encoder
        } catch (t: Throwable) {
            runCatching { encoder.release() }
            throw t
        }
    }

    private fun openAudioRecord(rate: Int): AudioRecord {
        val minBuffer = AudioRecord.getMinBufferSize(
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) throw IllegalStateException("Nieobsługiwana częstotliwość: $rate Hz")

        val bufferSize = maxOf(minBuffer * 2, 8 * 1024)
        val record = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .build()

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord nie zainicjował się")
        }
        return record
    }

    companion object {
        const val MIME_TYPE = MediaFormat.MIMETYPE_AUDIO_AAC

        private const val READ_BUFFER_BYTES = 8 * 1024
        private const val INPUT_TIMEOUT_US = 5_000L
        private const val EOS_INPUT_TIMEOUT_MS = 2_000L
        private const val EOS_DRAIN_TIMEOUT_MS = 5_000L
        private const val META_INTERVAL_MS = 5_000L
        private const val SPACE_CHECK_INTERVAL_MS = 5_000L

        const val MIC_FAILED = "Mikrofon przestał odpowiadać. Zapisano dotychczasową część nagrania."
        const val MIC_LOST = "Mikrofon został odłączony. Zapisano dotychczasową część nagrania."
        const val NO_SPACE = "Brak miejsca na urządzeniu. Zapisano dotychczasową część nagrania."
        const val WRITE_FAILED = "Nie udało się zapisać nagrania na dysku. Zapisano dotychczasową część."
        const val ENCODER_FAILED = "Błąd kodowania dźwięku. Zapisano dotychczasową część nagrania."
    }
}
