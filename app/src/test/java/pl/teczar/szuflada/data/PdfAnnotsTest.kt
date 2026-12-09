package pl.teczar.szuflada.data

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfAnnotsTest {

    private fun tempWith(bytes: ByteArray): File {
        val f = File.createTempFile("pdfannots", ".pdf")
        f.writeBytes(bytes)
        f.deleteOnExit()
        return f
    }

    @Test
    fun `pdf bez adnotacji nie jest oznaczony`() {
        val f = tempWith("%PDF-1.7 test bez adnotacji".toByteArray())
        assertFalse(PdfAnnots.hasAnnotations(f))
    }

    @Test
    fun `pdf z adnotacjami jest oznaczony`() {
        val f = tempWith("%PDF-1.7 /Annots [1 0 R] traila".toByteArray())
        assertTrue(PdfAnnots.hasAnnotations(f))
    }

    @Test
    fun `znacznik przecięty na granicy porcji jest wykryty`() {
        // 1 MB - 3 bajty wypełniacza, żeby `/Annots` zaczynał się przed granicą porcji.
        val filler = ByteArray((1 shl 20) - 3) { 'x'.code.toByte() }
        val f = tempWith(filler + "/Annots".toByteArray() + ByteArray(64) { 'y'.code.toByte() })
        assertTrue(PdfAnnots.hasAnnotations(f))
    }

    @Test
    fun `pusty plik nie wywala sie`() {
        val f = tempWith(ByteArray(0))
        assertFalse(PdfAnnots.hasAnnotations(f))
    }
}
