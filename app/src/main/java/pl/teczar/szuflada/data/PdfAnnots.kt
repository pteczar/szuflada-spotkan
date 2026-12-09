package pl.teczar.szuflada.data

import java.io.File

/**
 * Czy PDF ma adnotacje? Android `PdfRenderer` ich nie rysuje, a notatki z BOOX Notes trzymają
 * pismo odręczne właśnie jako adnotacje „Stamp” — bez tego wykrycia podgląd wygląda na pustą kartkę.
 *
 * Plik czytamy porcjami (1 MB z zakładką), więc działa też na notatkach wielomegabajtowych.
 */
object PdfAnnots {

    private const val CHUNK = 1 shl 20
    private val MARKER = "/Annots".toByteArray()

    fun hasAnnotations(file: File): Boolean {
        if (!file.isFile) return false
        return runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(CHUNK + MARKER.size)
                var carry = 0
                while (true) {
                    val read = input.read(buffer, carry, CHUNK)
                    if (read <= 0) return@use false
                    val length = carry + read
                    var i = 0
                    while (i <= length - MARKER.size) {
                        var hit = true
                        var j = 0
                        while (j < MARKER.size) {
                            if (buffer[i + j] != MARKER[j]) { hit = false; break }
                            j++
                        }
                        if (hit) return@use true
                        i++
                    }
                    // Zakładka: ostatnie bajty mogą przeciąć znacznik na granicy porcji.
                    carry = minOf(MARKER.size - 1, length)
                    System.arraycopy(buffer, length - carry, buffer, 0, carry)
                }
                @Suppress("UNREACHABLE_CODE")
                false
            }
        }.getOrDefault(false)
    }
}
