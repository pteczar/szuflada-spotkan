package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
