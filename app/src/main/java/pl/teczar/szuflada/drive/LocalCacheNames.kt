package pl.teczar.szuflada.drive

/**
 * Nazwa pliku w lokalnej pamięci podręcznej treści (TXT/PDF).
 *
 * Klucz zawiera wersję pliku z Dysku, bo `version` rośnie przy każdej zmianie treści —
 * także przy podmianie w miejscu (to samo id pliku, nowa wersja). Sama id nie wystarczała:
 * stara kopia TXT/PDF zostawała w cache i karmiła indeks starą treścią.
 */
object LocalCacheNames {

    fun forContent(fileId: String, version: String?, sizeBytes: Long, ext: String): String {
        val ver = version
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "-" }
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: sizeBytes.toString()
        return "$fileId.$ver.$ext"
    }
}
