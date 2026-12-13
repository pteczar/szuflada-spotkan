package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Źródło audio decyduje, czy nagranie rozmowy ma obie strony. Czytamy je z logu demona,
 * bo telefon nie zapisuje tego nigdzie indziej.
 */
class CaptureSourceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun log(text: String): File = tmp.newFile("daemon.log").apply { writeText(text) }

    @Test
    fun `voice call is read as four`() {
        val file = log("READ#0 => 48000\nSOURCE 4 rate=48000 ch=1\nREADY /x/audio.pcm state=1\n")
        assertEquals(4, CallImporter.readCaptureSource(file))
    }

    @Test
    fun `microphone fallback is read as one`() {
        val file = log("SOURCE_FAIL 4 Cannot request private capture\nSOURCE 1 rate=48000 ch=1\n")
        assertEquals(1, CallImporter.readCaptureSource(file))
    }

    @Test
    fun `failed source line alone gives nothing`() {
        val file = log("SOURCE_FAIL 4 Cannot request private capture with source\nERROR no usable source\n")
        assertNull(CallImporter.readCaptureSource(file))
    }

    @Test
    fun `empty session older than an hour is junk`() {
        val dir = tmp.newFolder("20261212_221752")
        File(dir, "audio.stop").writeText("")
        val old = System.currentTimeMillis() - 2L * 60 * 60 * 1000
        dir.setLastModified(old)
        File(dir, "audio.stop").setLastModified(old)
        assertEquals(true, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `fresh empty session is left alone`() {
        val dir = tmp.newFolder("20261213_000100")
        File(dir, "daemon.log").writeText("READY")
        assertEquals(false, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `session without a stop marker is left alone`() {
        val dir = tmp.newFolder("20261213_010000")
        File(dir, "daemon.log").writeText("READY /x/audio.pcm")
        val old = System.currentTimeMillis() - 3L * 60 * 60 * 1000
        dir.setLastModified(old)
        File(dir, "daemon.log").setLastModified(old)
        assertEquals(false, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `two calls in one session are cut at the byte offsets the daemon logged`() {
        val dir = tmp.newFolder("20261213_103737")
        val log = File(dir, "daemon.log")
        log.writeText(
            """
            READY /x/audio.pcm state=1
            VOIP SEG_OPEN bytes=0 at=1797153073000
            VOIP SEG_CLOSE bytes=20256000 at=1797153213000
            VOIP SEG_OPEN bytes=20256000 at=1797153229000
            VOIP SEG_CLOSE bytes=24432000 at=1797153252000
            DONE bytes=0 voipBytes=24432000
            """.trimIndent()
        )
        val segments = CallImporter.readVoipSegments(log)
        assertEquals(2, segments.size)
        assertEquals(0L, segments[0].startByte)
        assertEquals(20256000L, segments[0].endByte)
        assertEquals(20256000L, segments[1].startByte)
        assertEquals(24432000L, segments[1].endByte)
        assertEquals(1797153073000L, segments[0].startAt)
        assertEquals(1797153252000L, segments[1].endAt)
    }

    @Test
    fun `unclosed call segment is ignored`() {
        val dir = tmp.newFolder("20261213_110000")
        val log = File(dir, "daemon.log")
        log.writeText(
            """
            VOIP SEG_OPEN bytes=0 at=1797153073000
            VOIP SEG_CLOSE bytes=96000 at=1797153085000
            VOIP SEG_OPEN bytes=96000 at=1797153099000
            """.trimIndent()
        )
        assertEquals(1, CallImporter.readVoipSegments(log).size)
    }

    @Test
    fun `phone calls are cut at the call state boundaries`() {
        val dir = tmp.newFolder("20261213_130000")
        val log = File(dir, "daemon.log")
        log.writeText(
            """
            SOURCE 4 rate=48000 ch=1
            CALL SEG_OPEN bytes=0 at=1797158400000
            CALL SEG_CLOSE bytes=2400000 at=1797158425000
            CALL SEG_OPEN bytes=3840000 at=1797158437000
            CALL SEG_CLOSE bytes=7200000 at=1797158472000
            AUTO_STOP reason=silence
            """.trimIndent()
        )
        val segments = CallImporter.readCallSegments(log)
        assertEquals(2, segments.size)
        assertEquals(0L, segments[0].startByte)
        assertEquals(2400000L, segments[0].endByte)
        assertEquals(3840000L, segments[1].startByte)
        assertEquals(7200000L, segments[1].endByte)
        assertTrue(CallImporter.readVoipSegments(log).isEmpty())
        // Import tnie nagranie na granicy z logu: po rozmowie demon dopisuje jeszcze ciszę
        // do auto-stopu i wpis pokazywał 00:34 zamiast 00:50 (13.12, test właściciela).
        assertEquals(7200000L, CallImporter.lastCallSegmentEnd(log))
    }

    @Test
    fun `session without markers stays a single call`() {
        val dir = tmp.newFolder("20261213_101034")
        val log = File(dir, "daemon.log")
        log.writeText("VOIP end bytes=7104000 peak=16529 at=10:13:00\nDONE bytes=0\n")
        assertTrue(CallImporter.readVoipSegments(log).isEmpty())
    }

    @Test
    fun `directory with no files at all is junk once it is ten minutes old`() {
        // Nieudane uzbrojenie zostawia pusty katalog; po testach było ich pięćdziesiąt i każde
        // uruchomienie raportowało je jako błędy importu.
        val dir = tmp.newFolder("20261213_094653")
        val old = System.currentTimeMillis() - 15L * 60 * 1000
        dir.setLastModified(old)
        assertEquals(true, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `directory with no files is left alone while it is fresh`() {
        val dir = tmp.newFolder("20261213_101500")
        assertEquals(false, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `session with audio is never junk`() {
        val dir = tmp.newFolder("20261213_000200")
        File(dir, "audio.pcm").writeBytes(ByteArray(16))
        val old = System.currentTimeMillis() - 5L * 60 * 60 * 1000
        dir.setLastModified(old)
        assertEquals(false, CallImporter.isEmptySessionJunk(dir))
    }

    @Test
    fun `missing log gives nothing`() {
        assertNull(CallImporter.readCaptureSource(File(tmp.root, "nie-ma.log")))
    }
}
