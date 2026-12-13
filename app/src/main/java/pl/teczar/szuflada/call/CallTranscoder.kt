package pl.teczar.szuflada.call

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import pl.teczar.szuflada.rec.Adts
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Zamiana surowego PCM z demona nagrywającego rozmowy na dziennik ramek ADTS.
 *
 * Demon pisze PCM, bo tylko taki plik przeżywa `kill -9` — nagłówek WAV potrafi
 * nigdy nie powstać. Tutaj robimy z tego to samo, co robi silnik spotkań: strumień
 * ramek AAC z nagłówkami ADTS, który [pl.teczar.szuflada.rec.RecordingMuxer] zamienia
 * na M4A bez zmian w kodzie muxera.
 */
internal object CallTranscoder {

    data class Result(
        val ok: Boolean,
        val frameCount: Long = 0L,
        val durationMs: Long = 0L,
        val error: String? = null
    )

    private const val TIMEOUT_US = 10_000L
    private const val MAX_INPUT_SIZE = 64 * 1024

    /**
     * @param pcm plik PCM s16le (bez nagłówka) albo WAV — nagłówek RIFF jest wykrywany i pomijany
     * @param journal plik docelowy z ramkami ADTS
     */
    fun pcmToAdtsJournal(
        pcm: File,
        journal: File,
        sampleRate: Int,
        channels: Int,
        bitRate: Int = 64_000,
        maxBytes: Long = Long.MAX_VALUE
    ): Result {
        if (!pcm.isFile || pcm.length() <= 0L) return fail("Brak pliku PCM do przetworzenia.")
        val headerBytes = wavHeaderLength(pcm)
        val audioBytes = pcm.length() - headerBytes
        if (audioBytes < 2L) return fail("Plik PCM jest pusty.")
        val limit = minOf(audioBytes, maxBytes.coerceAtLeast(0L))
        if (limit < 2L) return fail("Plik PCM jest pusty.")

        journal.parentFile?.mkdirs()
        if (journal.exists()) journal.delete()

        var encoder: MediaCodec? = null
        var out: FileOutputStream? = null
        var frames = 0L
        var samples = 0L

        try {
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channels
            ).apply {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC
                )
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_SIZE)
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder = codec
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val stream = FileOutputStream(journal)
            out = stream

            val info = MediaCodec.BufferInfo()
            val chunk = ByteArray(MAX_INPUT_SIZE)
            var fed = 0L
            var inputDone = false
            var outputDone = false

            pcm.inputStream().use { input ->
                if (headerBytes > 0L) input.skip(headerBytes)

                while (!outputDone) {
                    // Zapełniamy kolejkę wejścia bez czekania, dopiero potem odbieramy wyjście.
                    // Poprzednia wersja podawała jedną porcję i czekała na bufor wyjścia, więc
                    // 41 s nagrania kodowało się 20 s (13.12) — na tym telefonie koder jest
                    // znacznie szybszy niż to, co widział import.
                    var progressed = false
                    while (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(0L)
                        if (inIndex < 0) break
                        val buffer = codec.getInputBuffer(inIndex) ?: break
                        buffer.clear()
                        // Końcówka nagrania to cisza po rozłączeniu — kodujemy tylko do granicy
                        // rozmowy wyliczonej przez importer (13.12).
                        val want = minOf(
                            chunk.size.toLong(),
                            buffer.remaining().toLong(),
                            limit - fed
                        ).toInt()
                        val read = if (want <= 0) -1 else input.read(chunk, 0, want)
                        if (read <= 0) {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                ptsUs(fed, sampleRate, channels),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            buffer.put(chunk, 0, read)
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                read,
                                ptsUs(fed, sampleRate, channels),
                                0
                            )
                            fed += read
                        }
                        progressed = true
                    }

                    val outIndex = codec.dequeueOutputBuffer(info, if (progressed) 0L else TIMEOUT_US)
                    if (outIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outIndex)
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buffer != null && info.size > 0 && !isConfig) {
                            val payload = ByteArray(info.size)
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.get(payload)
                            val frame = Adts.buildFrame(payload, payload.size, sampleRate, channels)
                            stream.write(frame)
                            frames++
                            samples += Adts.SAMPLES_PER_FRAME
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        Log.d("Szuflada", "Koder AAC: format wyjściowy ${codec.outputFormat}")
                    }
                }
            }

            stream.flush()
            stream.fd.sync()
        } catch (t: Throwable) {
            Log.e("Szuflada", "Transkodowanie PCM → AAC nie powiodło się", t)
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { out?.close() }
            journal.delete()
            return fail("Nie udało się przetworzyć nagrania rozmowy.")
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { out?.close() }
        }

        if (frames <= 0L) {
            journal.delete()
            return fail("Koder nie zwrócił żadnej ramki audio.")
        }
        val durationMs = samples * 1000L / sampleRate
        return Result(true, frames, durationMs)
    }

    /** Faktyczna długość nagrania liczona z rozmiaru PCM, niezależna od kodera. */
    fun pcmDurationMs(pcm: File, sampleRate: Int, channels: Int): Long {
        if (!pcm.isFile) return 0L
        val bytes = (pcm.length() - wavHeaderLength(pcm)).coerceAtLeast(0L)
        val bytesPerSecond = sampleRate.toLong() * channels * 2L
        if (bytesPerSecond <= 0L) return 0L
        return bytes * 1000L / bytesPerSecond
    }

    /** Szczyt amplitudy PCM (0 = cisza, czyli nic nie zostało przechwycone). Liczony strumieniowo. */
    fun pcmPeak(pcm: File, headerBytes: Long = 0L): Int {
        if (!pcm.isFile || pcm.length() <= headerBytes) return 0
        var peak = 0
        val buf = ByteArray(64 * 1024)
        pcm.inputStream().use { input ->
            if (headerBytes > 0L) input.skip(headerBytes)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                var i = 0
                while (i + 1 < read) {
                    val lo = buf[i].toInt() and 0xFF
                    val hi = buf[i + 1].toInt()
                    val sample = (hi shl 8) or lo
                    val abs = if (sample < 0) -sample else sample
                    if (abs > peak) peak = abs
                    i += 2
                }
            }
        }
        return peak
    }

    /** WAV z nagłówkiem RIFF — szukamy chunku `data`, żeby nie wpuścić nagłówka do kodera. */
    private fun wavHeaderLength(file: File): Long {
        val buf = ByteArray(4096)
        var read = 0
        runCatching {
            file.inputStream().use { input ->
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
            }
        }.onFailure { return 0L }
        if (read < 12) return 0L
        if (String(buf, 0, 4, Charsets.US_ASCII) != "RIFF") return 0L
        if (String(buf, 8, 4, Charsets.US_ASCII) != "WAVE") return 0L

        var pos = 12
        while (pos + 8 <= read) {
            val id = String(buf, pos, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(buf, pos + 4, 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .int
                .toLong() and 0xFFFFFFFFL
            if (id == "data") return (pos + 8).toLong()
            if (size <= 0L) break
            pos += 8 + size.toInt()
        }
        return 44L
    }

    private fun ptsUs(bytes: Long, sampleRate: Int, channels: Int): Long {
        val frameBytes = channels * 2L
        if (frameBytes <= 0L) return 0L
        return (bytes / frameBytes) * 1_000_000L / sampleRate
    }

    private fun fail(message: String) = Result(false, error = message)
}
