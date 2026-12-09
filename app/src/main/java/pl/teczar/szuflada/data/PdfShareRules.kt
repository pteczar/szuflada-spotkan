package pl.teczar.szuflada.data

import pl.teczar.szuflada.text.DisplayFormats
import java.util.Locale

/**
 * Jedno spotkanie na liście wyboru dla udostępnionego PDF-a.
 *
 * `meetingId` to `mid` spotkania. Przypisanie idzie wyłącznie po nim — tytuł
 * bywa powtórzony (dwa spotkania „Spotkanie”), a nazwa pliku zmienia się przy
 * zmianie tematu, więc żadne z nich nie może być tożsamością.
 */
data class PdfMeetingTarget(
    val meetingId: String,
    val title: String,
    val startUtcMs: Long,
    val dateText: String,
    val timeText: String,
    val durationText: String,
    val hasPdf: Boolean,
    val existingPdfName: String? = null
) {
    /** `8 grudnia 2026 · 10:00–11:00 · 1:00:00` — jeden wiersz pod tytułem. */
    val metaText: String
        get() = listOf(dateText, timeText, durationText)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
}

/** Powód, dla którego udostępnionego pliku nie da się przypisać. */
enum class PdfShareProblem {
    NO_FILE,
    NOT_PDF,
    UNREADABLE,
    EMPTY_FILE,
    COPY_FAILED,
    NO_MEETING,
    REPLACE_FAILED,
    QUEUE_FAILED
}

/**
 * Reguły ekranu „Przypisz notatkę PDF”. Wszystko, co da się sprawdzić bez Androida,
 * mieszka tutaj — dzięki temu wybór spotkania, zamiana i teksty mają testy jednostkowe.
 */
object PdfShareRules {

    const val FALLBACK_FILE_NAME = "notatka.pdf"

    /** Czy udostępniony plik wolno przyjąć jako notatkę. Rozszerzenie ratuje brak typu MIME. */
    fun isPdf(displayName: String?, mimeType: String?): Boolean {
        val mime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (mime == "application/pdf" || mime.startsWith("application/pdf;") || mime.endsWith("/pdf")) {
            return true
        }
        return displayName?.trim()?.lowercase(Locale.ROOT)?.endsWith(".pdf") == true
    }

    /**
     * Nazwa do pokazania i do wpisu w bazie. Ścieżki z niektórych dostawców
     * zamieniamy na samą nazwę pliku, a brak rozszerzenia uzupełniamy.
     */
    fun cleanFileName(raw: String?): String {
        val name = raw
            ?.trim()
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.trim()
            .orEmpty()
        if (name.isBlank()) return FALLBACK_FILE_NAME
        return if (name.lowercase(Locale.ROOT).endsWith(".pdf")) name else "$name.pdf"
    }

    /** Lista spotkań z biblioteki — od najnowszego. */
    fun targets(rows: List<MeetingRow>): List<PdfMeetingTarget> = orderNewestFirst(
        rows.map { row ->
            PdfMeetingTarget(
                meetingId = row.meeting.id,
                title = row.title,
                startUtcMs = row.meeting.startUtcMs,
                dateText = DisplayFormats.date(row.meeting.localStartDate),
                timeText = DisplayFormats.timeRange(
                    row.meeting.startUtcMs,
                    row.meeting.endUtcMs,
                    row.meeting.zoneId
                ),
                durationText = DisplayFormats.duration(row.meeting.durationMs),
                hasPdf = row.hasPdf,
                existingPdfName = row.pdfName?.takeIf { it.isNotBlank() }
            )
        }
    )

    /** Najnowsze na górze; przy tym samym czasie porządek po `mid`, żeby lista nie skakała. */
    fun orderNewestFirst(targets: List<PdfMeetingTarget>): List<PdfMeetingTarget> =
        targets.sortedWith(
            compareByDescending<PdfMeetingTarget> { it.startUtcMs }.thenBy { it.meetingId }
        )

    /** Zamiana wymaga osobnego pytania — nigdy nie nadpisujemy notatki po cichu. */
    fun needsReplacePrompt(target: PdfMeetingTarget): Boolean = target.hasPdf

    fun confirmTitle(target: PdfMeetingTarget): String =
        if (target.hasPdf) "Zamienić notatkę PDF?" else "Przypisać notatkę PDF?"

    fun confirmText(fileName: String, target: PdfMeetingTarget): String =
        if (target.hasPdf) {
            val old = target.existingPdfName?.let { "„$it”" } ?: "dotychczasowa notatka"
            "Spotkanie „${target.title}” ma już notatkę PDF ($old). Nowa notatka ją zastąpi. " +
                "Stara notatka zostanie odłączona od spotkania; jeśli jest na Dysku, trafi do kosza."
        } else {
            "Notatka „$fileName” zostanie przypisana do spotkania „${target.title}” (${target.metaText})."
        }

    fun confirmAction(target: PdfMeetingTarget): String = if (target.hasPdf) "Zamień" else "Przypisz"

    fun successText(target: PdfMeetingTarget): String =
        "Notatka PDF przypisana do spotkania „${target.title}”."

    fun problemTitle(problem: PdfShareProblem): String = when (problem) {
        PdfShareProblem.NO_FILE -> "Nie wybrano pliku"
        PdfShareProblem.NOT_PDF -> "To nie jest notatka PDF"
        PdfShareProblem.UNREADABLE -> "Nie udało się odczytać pliku"
        PdfShareProblem.EMPTY_FILE -> "Plik jest pusty"
        PdfShareProblem.COPY_FAILED -> "Nie udało się zapisać kopii"
        PdfShareProblem.NO_MEETING -> "Nie znaleziono spotkania"
        PdfShareProblem.REPLACE_FAILED -> "Nie udało się zamienić notatki"
        PdfShareProblem.QUEUE_FAILED -> "Nie udało się zlecić wysyłki"
    }

    fun problemText(problem: PdfShareProblem): String = when (problem) {
        PdfShareProblem.NO_FILE ->
            "Udostępnij notatkę PDF jeszcze raz i wybierz Szufladę spotkań."

        PdfShareProblem.NOT_PDF ->
            "Szuflada przyjmuje notatki w formacie PDF. Wybierz plik .pdf i udostępnij go ponownie."

        PdfShareProblem.UNREADABLE ->
            "Nie udało się odczytać pliku. Sprawdź, czy plik nadal istnieje, i udostępnij go ponownie."

        PdfShareProblem.EMPTY_FILE ->
            "Plik jest pusty. Wybierz inną notatkę i udostępnij ją ponownie."

        PdfShareProblem.COPY_FAILED ->
            "Nie udało się zapisać kopii notatki w pamięci aplikacji. Spróbuj ponownie."

        PdfShareProblem.NO_MEETING ->
            "To spotkanie zniknęło z szuflady. Wróć do biblioteki i spróbuj jeszcze raz."

        PdfShareProblem.REPLACE_FAILED ->
            "Nie udało się odłączyć starej notatki od Dysku. Sprawdź połączenie z internetem i spróbuj ponownie."

        PdfShareProblem.QUEUE_FAILED ->
            "Nie udało się zlecić wysyłki notatki. Spróbuj ponownie."
    }

    /** `1,5 MB` / `240 kB` / `900 B` — rozmiar do podglądu nazwy pliku. */
    fun fileSizeText(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1_048_576L -> String.format(Locale.forLanguageTag("pl"), "%.1f MB", safe / 1_048_576.0)
            safe >= 1024L -> "${safe / 1024L} kB"
            else -> "$safe B"
        }
    }

    /**
     * Nazwa pliku w pamięci aplikacji. Nazwa wyświetlana zostaje własna (np. z BOOX Notes),
     * ale plik na dysku dostaje nazwę z `mid` i czasu — dwie notatki tego samego spotkania
     * nie mogą się nadpisać, a `mid` nie może wyprowadzić zapisu poza katalog `pdf`.
     */
    fun storageName(meetingId: String, timestampMs: Long): String {
        val safe = meetingId.map { ch ->
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_'
        }.joinToString("")
        val prefix = safe.ifBlank { "spotkanie" }
        return "pdf-$prefix-$timestampMs.pdf"
    }
}
