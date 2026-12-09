package pl.teczar.szuflada.rec

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/**
 * Zamiana dziennika ADTS na M4A. MediaMuxer dostaje jednostki AAC bez nagłówków
 * transportowych oraz csd-0; czasy prezentacji liczymy z liczby próbek, nie z
 * zegara systemowego, więc długość pliku odpowiada faktycznie zapisanemu audio.
 */
internal object RecordingMuxer {

    data class Result(
        val ok: Boolean,
        val path: String?,
        val sizeBytes: Long,
        val durationMs: Long,
        val frameCount: Long,
        val error: String? = null
    )

    fun mux(context: android.content.Context, meetingId: String, meta: RecordingMeta, journal: File): Result {
        if (!journal.isFile || journal.length() <= 0L) {
            return fail("Brak ramek audio do zapisania.")
        }

        val scan = JournalReader.scan(journal)
        if (scan.frameCount <= 0L) {
            return fail("Dziennik nie zawiera kompletnej ramki AAC.")
        }

        val sampleRate = if (scan.sampleRate > 0) scan.sampleRate else meta.sampleRate
        val channels = if (scan.channels > 0) scan.channels else meta.channels
        if (sampleRate <= 0 || channels <= 0) {
            return fail("Nieznane parametry strumienia AAC.")
        }

        val target = RecordingStorage.finalFile(context, meetingId)
        target.parentFile?.mkdirs()

        // Plik docelowy może już istnieć po przerwanym zapisie DB — wtedy go nie ruszamy.
        if (target.isFile && target.length() > 0L && RecordingStorage.looksLikeMp4(target)) {
            val duration = durationFromFrames(scan.frameCount, sampleRate)
            return Result(true, target.absolutePath, target.length(), duration, scan.frameCount)
        }

        val temp = File(target.parentFile, target.name + ".tmp")
        if (temp.exists()) temp.delete()

        val csd = meta.csd0?.takeIf { it.isNotEmpty() }
            ?: Adts.audioSpecificConfig(sampleRate, channels)
        var muxer: MediaMuxer? = null
        var samples = 0L
        var frames = 0L

        try {
            val activeMuxer = MediaMuxer(temp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val format = MediaFormat.createAudioFormat(
                meta.mime.ifBlank { MediaFormat.MIMETYPE_AUDIO_AAC },
                sampleRate,
                channels
            ).apply {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    if (meta.aacProfile in 1..5) meta.aacProfile else 2
                )
                setInteger(MediaFormat.KEY_BIT_RATE, meta.bitRate.coerceAtLeast(8_000))
                setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            }
            val track = activeMuxer.addTrack(format)
            activeMuxer.start()

            val bufferInfo = MediaCodec.BufferInfo()
            frames = JournalReader.forEachFrame(journal) { payload, size ->
                val ptsUs = samples * 1_000_000L / sampleRate
                bufferInfo.set(0, size, ptsUs, 0)
                activeMuxer.writeSampleData(track, ByteBuffer.wrap(payload, 0, size), bufferInfo)
                samples += Adts.SAMPLES_PER_FRAME
            }

            activeMuxer.stop()
            activeMuxer.release()
            muxer = null
        } catch (t: Throwable) {
            Log.e("Szuflada", "Muxowanie M4A nie powiodło się", t)
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            temp.delete()
            return fail("Nie udało się złożyć pliku M4A.")
        }

        if (frames <= 0L || samples <= 0L) {
            temp.delete()
            return fail("Nie udało się zapisać żadnej ramki audio.")
        }
        if (temp.length() <= 0L || !RecordingStorage.looksLikeMp4(temp)) {
            temp.delete()
            return fail("Plik M4A jest pusty lub uszkodzony.")
        }

        if (!RecordingStorage.atomicReplace(temp, target)) {
            temp.delete()
            return fail("Nie udało się atomowo opublikować pliku M4A.")
        }

        return Result(
            ok = true,
            path = target.absolutePath,
            sizeBytes = target.length(),
            durationMs = durationFromFrames(frames, sampleRate),
            frameCount = frames
        )
    }

    private fun durationFromFrames(frameCount: Long, sampleRate: Int): Long {
        if (sampleRate <= 0) return 0L
        val duration = frameCount * Adts.SAMPLES_PER_FRAME * 1000L / sampleRate
        return duration.coerceAtLeast(1L)
    }

    private fun fail(message: String) = Result(
        ok = false,
        path = null,
        sizeBytes = 0L,
        durationMs = 0L,
        frameCount = 0L,
        error = message
    )
}
