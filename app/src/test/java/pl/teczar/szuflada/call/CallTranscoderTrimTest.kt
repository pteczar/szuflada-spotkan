package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Cisza po rozłączeniu nie może trafiać do nagrania: 59-sekundowa rozmowa wychodziła jako 01:14,
 * bo demon czeka kilkanaście sekund na ciszę przed zamknięciem sesji (13.12).
 */
class CallTranscoderTrimTest {

    private val sampleRate = 48_000
    private val channels = 1

    @Test
    fun `przycina cisze po ostatnim slowie`() {
        val f = File.createTempFile("trim", ".pcm")
        try {
            val tone = ByteArray(sampleRate * 2)   // 1 s dźwięku
            for (i in 0 until tone.size / 2) {
                val v = if (i % 2 == 0) 5000 else -5000
                tone[i * 2] = (v and 0xFF).toByte()
                tone[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            val silence = ByteArray(sampleRate * 2 * 3) // 3 s ciszy
            f.outputStream().use { it.write(tone); it.write(silence) }

            val audible = CallTranscoder.audibleLength(f, sampleRate, channels)

            // 1 s dźwięku + 0,5 s ogona = 1,5 s ±60 ms
            val ms = audible * 1000L / (sampleRate.toLong() * channels * 2)
            assertTrue("przycięte za krótko: $ms ms", ms >= 1400L)
            assertTrue("przycięte za słabo: $ms ms", ms <= 1600L)
        } finally {
            f.delete()
        }
    }

    @Test
    fun `cichy plik nie ma slyszalnego konca`() {
        val f = File.createTempFile("quiet", ".pcm")
        try {
            f.writeBytes(ByteArray(sampleRate * 2))
            assertEquals(0L, CallTranscoder.audibleLength(f, sampleRate, channels))
        } finally {
            f.delete()
        }
    }

    @Test
    fun `wav ma naglowek, ktory nie jest dzwiekiem`() {
        val f = File.createTempFile("trimwav", ".wav")
        try {
            val tone = ByteArray(sampleRate * 2) // 1 s
            for (i in 0 until tone.size / 2) {
                val v = if (i % 2 == 0) 4000 else -4000
                tone[i * 2] = (v and 0xFF).toByte()
                tone[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            val silence = ByteArray(sampleRate * 2) // 1 s ciszy, żeby było miejsce na ogon
            f.outputStream().use { it.write(wavHeader(tone.size + silence.size)); it.write(tone); it.write(silence) }
            val audible = CallTranscoder.audibleLength(f, sampleRate, channels)
            val expected = tone.size.toLong() + sampleRate.toLong() // 1 s + 0,5 s ogona
            val tolerance = sampleRate.toLong() / 15 // ~66 ms
            assertTrue("przycięcie poza tolerancją: $audible vs $expected", abs(audible - expected) <= tolerance)
        } finally {
            f.delete()
        }
    }

    /** Poprawny nagłówek RIFF/WAVE PCM 16 bit mono — bez niego plik jest czytany jako surowy PCM. */
    private fun wavHeader(dataSize: Int): ByteArray {
        fun le32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
        )
        fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        val out = java.io.ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32(36 + dataSize))
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(le32(16))
        out.write(le16(1))
        out.write(le16(channels))
        out.write(le32(sampleRate))
        out.write(le32(sampleRate * channels * 2))
        out.write(le16(channels * 2))
        out.write(le16(16))
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(le32(dataSize))
        return out.toByteArray()
    }
}
