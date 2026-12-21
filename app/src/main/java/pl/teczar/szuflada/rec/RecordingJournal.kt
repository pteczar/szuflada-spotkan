package pl.teczar.szuflada.rec

import android.content.Context
import android.os.StatFs
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * ADTS — nagłówek transportowy dla strumienia AAC. Zapisujemy nim każdą ramkę
 * w dzienniku, dzięki czemu po nagłym zabiciu procesu można odciąć niedomknięty
 * ogon i zmuxować kompletne jednostki bez znajomości stanu MediaCodec.
 */
internal object Adts {

    /** AAC-LC zawsze koduje 1024 próbki na jednostkę. */
    const val SAMPLES_PER_FRAME = 1024

    const val MIN_FRAME_LENGTH = 7
    const val MAX_FRAME_LENGTH = 8191

    private val SAMPLE_RATES = intArrayOf(
        96_000, 88_200, 64_000, 48_000, 44_100, 32_000,
        24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350
    )

    fun samplingIndex(sampleRate: Int): Int? =
        SAMPLE_RATES.indexOf(sampleRate).takeIf { it >= 0 }

    fun sampleRateForIndex(index: Int): Int? = SAMPLE_RATES.getOrNull(index)

    /**
     * Buduje 7-bajtowy nagłówek ADTS bez CRC (protection_absent = 1).
     * objectType to numer profilu AAC (2 = AAC-LC).
     */
    fun headerFor(frameLength: Int, sampleRate: Int, channels: Int, objectType: Int = 2): ByteArray {
        val freqIndex = samplingIndex(sampleRate)
            ?: throw IllegalArgumentException("Nieobsługiwana częstotliwość próbkowania: $sampleRate")
        val channelConfig = when {
            channels <= 0 -> 0
            channels > 7 -> 0
            else -> channels
        }
        val profile = (objectType - 1) and 0x3
        val frame = frameLength.coerceIn(MIN_FRAME_LENGTH, MAX_FRAME_LENGTH)

        val header = ByteArray(7)
        header[0] = 0xFF.toByte()
        header[1] = 0xF1.toByte() // MPEG-4, layer 0, bez CRC
        header[2] = ((profile shl 6) or (freqIndex shl 2) or ((channelConfig shr 2) and 1)).toByte()
        header[3] = (((channelConfig and 0x3) shl 6) or ((frame shr 11) and 0x3)).toByte()
        header[4] = ((frame shr 3) and 0xFF).toByte()
        header[5] = (((frame and 0x7) shl 5) or 0x1F).toByte()
        header[6] = 0xFC.toByte()
        return header
    }

    /** Pełna ramka ADTS: nagłówek + ładunek AAC. */
    fun buildFrame(
        payload: ByteArray,
        payloadSize: Int,
        sampleRate: Int,
        channels: Int,
        objectType: Int = 2
    ): ByteArray {
        val header = headerFor(payloadSize + 7, sampleRate, channels, objectType)
        val frame = ByteArray(7 + payloadSize)
        System.arraycopy(header, 0, frame, 0, 7)
        System.arraycopy(payload, 0, frame, 7, payloadSize)
        return frame
    }

    data class Header(
        val frameLength: Int,
        val headerLength: Int,
        val sampleRate: Int,
        val channels: Int,
        val objectType: Int
    )

    /** Zwraca null, gdy brak poprawnego synchronizacji albo długość jest bez sensu. */
    fun parseHeader(bytes: ByteArray, offset: Int = 0): Header? {
        if (offset < 0 || offset + 7 > bytes.size) return null
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xF0) != 0xF0) return null

        val protectionAbsent = b1 and 0x1
        val headerLength = if (protectionAbsent == 1) 7 else 9
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        val b4 = bytes[offset + 4].toInt() and 0xFF
        val b5 = bytes[offset + 5].toInt() and 0xFF

        val profile = (b2 shr 6) and 0x3
        val freqIndex = (b2 shr 2) and 0xF
        val channelConfig = ((b2 and 0x1) shl 2) or ((b3 shr 6) and 0x3)
        val frameLength = ((b3 and 0x3) shl 11) or (b4 shl 3) or ((b5 shr 5) and 0x7)

        if (frameLength < headerLength || frameLength > MAX_FRAME_LENGTH) return null
        val sampleRate = sampleRateForIndex(freqIndex) ?: return null
        return Header(
            frameLength = frameLength,
            headerLength = headerLength,
            sampleRate = sampleRate,
            channels = channelConfig,
            objectType = profile + 1
        )
    }

    /**
     * AudioSpecificConfig dla AAC-LC. Używany, gdy meta.json nie zdążył zapisać
     * csd-0 z kodeka, a dziennik zawiera kompletne ramki.
     */
    fun audioSpecificConfig(sampleRate: Int, channels: Int): ByteArray {
        val freqIndex = samplingIndex(sampleRate) ?: 3 // 48 kHz jako bezpieczny zapas
        val channelConfig = channels.coerceIn(0, 7)
        val objectType = 2 // AAC-LC
        return byteArrayOf(
            ((objectType shl 3) or (freqIndex shr 1)).toByte(),
            (((freqIndex and 0x1) shl 7) or (channelConfig shl 3)).toByte()
        )
    }
}

/** Parametry i postęp sesji zapisane obok dziennika ramek. */
internal data class RecordingMeta(
    val meetingId: String,
    val sampleRate: Int,
    val channels: Int,
    val bitRate: Int,
    val mime: String,
    val aacProfile: Int,
    val startedAtUtcMs: Long,
    val zoneId: String,
    val frameCount: Long,
    val durationMs: Long,
    val csd0: ByteArray?,
    val accountId: String?,
    val rootFolderId: String?,
    val completed: Boolean,
    val version: Int = 1
) {

    fun toJson(): JSONObject {
        val json = JSONObject()
        json.put("version", version)
        json.put("meetingId", meetingId)
        json.put("sampleRate", sampleRate)
        json.put("channels", channels)
        json.put("bitRate", bitRate)
        json.put("mime", mime)
        json.put("aacProfile", aacProfile)
        json.put("startedAtUtcMs", startedAtUtcMs)
        json.put("zoneId", zoneId)
        json.put("frameCount", frameCount)
        json.put("durationMs", durationMs)
        json.put("completed", completed)
        json.put("accountId", accountId ?: JSONObject.NULL)
        json.put("rootFolderId", rootFolderId ?: JSONObject.NULL)
        csd0?.let { json.put("csd0", Base64.encodeToString(it, Base64.NO_WRAP)) }
        return json
    }

    fun write(file: File) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(toJson().toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!RecordingStorage.atomicReplace(temp, file)) {
                throw IOException("Nie udało się atomowo zapisać ${file.name}")
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    companion object {
        fun read(file: File): RecordingMeta? {
            if (!file.isFile) return null
            return try {
                val text = file.readText(Charsets.UTF_8)
                fromJson(JSONObject(text))
            } catch (t: Throwable) {
                Log.w("Szuflada", "Nieczytelny meta.json: ${file.absolutePath}", t)
                null
            }
        }

        fun fromJson(json: JSONObject): RecordingMeta? {
            val meetingId = json.optString("meetingId", "")
            if (meetingId.isBlank()) return null
            val csd = runCatching {
                if (json.isNull("csd0")) null
                else json.optString("csd0", "").takeIf { it.isNotBlank() }
                    ?.let { Base64.decode(it, Base64.NO_WRAP) }
            }.getOrNull()

            return RecordingMeta(
                meetingId = meetingId,
                sampleRate = json.optInt("sampleRate", 48_000),
                channels = json.optInt("channels", 1),
                bitRate = json.optInt("bitRate", 64_000),
                mime = json.optString("mime", android.media.MediaFormat.MIMETYPE_AUDIO_AAC),
                aacProfile = json.optInt("aacProfile", 2),
                startedAtUtcMs = json.optLong("startedAtUtcMs", 0L),
                zoneId = json.optString("zoneId", ""),
                frameCount = json.optLong("frameCount", 0L),
                durationMs = json.optLong("durationMs", 0L),
                csd0 = csd,
                accountId = optionalString(json, "accountId"),
                rootFolderId = optionalString(json, "rootFolderId"),
                completed = json.optBoolean("completed", false),
                version = json.optInt("version", 1)
            )
        }

        private fun optionalString(json: JSONObject, key: String): String? {
            if (json.isNull(key)) return null
            return json.optString(key, "").takeIf { it.isNotBlank() }
        }
    }
}

/**
 * Dopisywanie ramek ADTS do trwałego pliku. Każde write() trafia do jądra,
 * a co [SYNC_INTERVAL_MS] wymuszamy fsync — margines utraty jest mniejszy niż 5 s.
 */
internal class FrameJournal(private val file: File) : Closeable {

    private val stream = FileOutputStream(file, true)
    private val channel: FileChannel = stream.channel
    private var lastSyncAtMs = SystemClock.elapsedRealtime()

    @Volatile
    var frameCount: Long = 0L
        private set

    @Volatile
    var byteCount: Long = 0L
        private set

    /**
     * Wznowienie dopisywania do istniejącego dziennika: liczniki startują od tego,
     * co już zapisano (bez tego `frameCount` liczyłby tylko nowy fragment).
     */
    fun seed(frames: Long, bytes: Long) {
        frameCount = frames
        byteCount = bytes
    }

    fun append(frame: ByteArray) {
        stream.write(frame)
        byteCount += frame.size
        frameCount++
    }

    /** Zwraca true, jeśli wykonano fsync. */
    fun syncIfDue(nowMs: Long = SystemClock.elapsedRealtime(), force: Boolean = false): Boolean {
        if (!force && nowMs - lastSyncAtMs < SYNC_INTERVAL_MS) return false
        lastSyncAtMs = nowMs
        runCatching {
            stream.flush()
            channel.force(false)
        }.onFailure { Log.w("Szuflada", "fsync dziennika ramek nie powiódł się", it) }
        return true
    }

    override fun close() {
        runCatching {
            stream.flush()
            channel.force(false)
        }
        runCatching { stream.close() }
    }

    companion object {
        const val SYNC_INTERVAL_MS = 2_000L
    }
}

/** Odczyt i naprawa dziennika ADTS. */
internal object JournalReader {

    data class Scan(
        val frameCount: Long,
        val completeBytes: Long,
        val sampleRate: Int,
        val channels: Int,
        val objectType: Int
    )

    /** Skanuje plik i zwraca stan kompletnych ramek; nie modyfikuje pliku. */
    fun scan(file: File): Scan {
        if (!file.isFile || file.length() <= 0L) return Scan(0, 0, 0, 0, 2)
        var pos = 0L
        var frames = 0L
        var sampleRate = 0
        var channels = 0
        var objectType = 2
        val header = ByteArray(7)
        try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                while (pos + 7 <= length) {
                    raf.seek(pos)
                    raf.readFully(header)
                    val parsed = Adts.parseHeader(header) ?: break
                    if (pos + parsed.frameLength > length) break
                    if (frames == 0L) {
                        sampleRate = parsed.sampleRate
                        channels = parsed.channels
                        objectType = parsed.objectType
                    }
                    frames++
                    pos += parsed.frameLength
                }
            }
        } catch (t: Throwable) {
            Log.w("Szuflada", "Skanowanie dziennika przerwane: ${file.absolutePath}", t)
        }
        return Scan(frames, pos, sampleRate, channels, objectType)
    }

    /** Ucina wszystko po ostatniej kompletnej ramce (niedomknięty ogon po zabiciu procesu). */
    fun truncateIncompleteTail(file: File): Scan {
        val result = scan(file)
        if (result.completeBytes < file.length()) {
            runCatching {
                RandomAccessFile(file, "rw").use { it.setLength(result.completeBytes) }
            }.onFailure { Log.w("Szuflada", "Nie udało się uciąć ogona dziennika", it) }
        }
        return result
    }

    /**
     * Przekazuje kolejne ładunki AAC (bez nagłówka ADTS) do [onFrame].
     * Bufor jest wielokrotnie używany — konsument musi skopiować lub zużyć od razu.
     */
    fun forEachFrame(file: File, onFrame: (ByteArray, Int) -> Unit): Long {
        if (!file.isFile || file.length() <= 0L) return 0L
        var pos = 0L
        var frames = 0L
        val header = ByteArray(7)
        val payload = ByteArray(Adts.MAX_FRAME_LENGTH)
        try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                while (pos + 7 <= length) {
                    raf.seek(pos)
                    raf.readFully(header)
                    val parsed = Adts.parseHeader(header) ?: break
                    if (pos + parsed.frameLength > length) break
                    val payloadSize = parsed.frameLength - parsed.headerLength
                    if (payloadSize <= 0) break
                    raf.seek(pos + parsed.headerLength)
                    raf.readFully(payload, 0, payloadSize)
                    onFrame(payload, payloadSize)
                    frames++
                    pos += parsed.frameLength
                }
            }
        } catch (t: Throwable) {
            Log.w("Szuflada", "Odczyt ramek przerwany: ${file.absolutePath}", t)
        }
        return frames
    }
}

/** Ścieżki, miejsce na dysku i operacje atomowe wspólne dla nagrywania i odzysku. */
internal object RecordingStorage {

    const val MIN_FREE_TO_START_BYTES = 150L * 1024 * 1024
    const val MIN_FREE_TO_CONTINUE_BYTES = 48L * 1024 * 1024

    fun sessionsRoot(context: Context): File = File(context.filesDir, "rec")

    fun sessionDir(context: Context, meetingId: String): File =
        File(sessionsRoot(context), meetingId)

    fun journalFile(context: Context, meetingId: String): File =
        File(sessionDir(context, meetingId), "frame.log")

    fun metaFile(context: Context, meetingId: String): File =
        File(sessionDir(context, meetingId), "meta.json")

    fun spotsDir(context: Context): File = File(context.filesDir, "spots").apply { mkdirs() }

    fun finalFile(context: Context, meetingId: String): File =
        File(spotsDir(context), "$meetingId.m4a")

    fun availableBytes(context: Context): Long = runCatching {
        StatFs(context.filesDir.absolutePath).availableBytes
    }.getOrDefault(0L)

    fun hasRoomToStart(context: Context): Boolean =
        availableBytes(context) >= MIN_FREE_TO_START_BYTES

    fun hasRoomToContinue(context: Context, journalBytes: Long = 0L): Boolean =
        availableBytes(context) >= journalBytes.coerceAtLeast(0L) + MIN_FREE_TO_CONTINUE_BYTES

    fun startRefusal(context: Context): String? {
        val available = availableBytes(context)
        if (available >= MIN_FREE_TO_START_BYTES) return null
        val freeMb = available / (1024 * 1024)
        return "Za mało miejsca na nagranie (wolne $freeMb MB, wymagane 150 MB)."
    }

    /** Atomowa podmiana na tym samym woluminie; fallback dla systemów bez ATOMIC_MOVE. */
    fun atomicReplace(source: File, target: File): Boolean {
        target.parentFile?.mkdirs()
        return try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (_: AtomicMoveNotSupportedException) {
            runCatching {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                true
            }.getOrDefault(false)
        } catch (_: Throwable) {
            // Ostatnia próba: renameTo działa w obrębie tego samego systemu plików.
            runCatching { source.renameTo(target) }.getOrDefault(false)
        }
    }

    /** Minimalna weryfikacja kontenera M4A: nagłówek ftyp w pierwszych 12 bajtach. */
    fun looksLikeMp4(file: File): Boolean {
        if (!file.isFile || file.length() < 12L) return false
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(12)
                input.read(header) >= 12 &&
                    String(header, 4, 4, Charsets.US_ASCII).equals("ftyp", ignoreCase = true)
            }
        }.getOrDefault(false)
    }
}
