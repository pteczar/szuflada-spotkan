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
    fun `missing log gives nothing`() {
        assertNull(CallImporter.readCaptureSource(File(tmp.root, "nie-ma.log")))
    }
}
