package pl.teczar.szuflada.data

/**
 * Co zrobić z plikiem z folderu dnia, który pasuje do roli, gdy rola ma już wiersz w bazie.
 *
 * - [Mode.LINK] — rola nie ma jeszcze pliku, podpinamy.
 * - [Mode.KEEP] — to ten sam plik, nic nie zmieniamy.
 * - [Mode.REPLACE] — stary plik zniknął z folderu (absent): nowy przejmuje rolę bez pytania
 *   (człowiek już zdecydował, wrzucając stary do kosza; na Dysku nic nie kasujemy).
 * - [Mode.ASK] — stary plik wciąż istnieje (np. przemianowany): decyduje człowiek.
 */
object FileReplaceRule {

    enum class Mode { LINK, KEEP, REPLACE, ASK }

    fun decide(existingFileId: String?, existingAbsent: Boolean, candidateFileId: String): Mode = when {
        existingFileId == null -> Mode.LINK
        existingFileId == candidateFileId -> Mode.KEEP
        existingAbsent -> Mode.REPLACE
        else -> Mode.ASK
    }
}
