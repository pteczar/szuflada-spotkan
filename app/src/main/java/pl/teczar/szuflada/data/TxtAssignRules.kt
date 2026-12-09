package pl.teczar.szuflada.data

import pl.teczar.szuflada.drive.DriveNames
import pl.teczar.szuflada.drive.FolderNames
import pl.teczar.szuflada.drive.NameCheck
import pl.teczar.szuflada.text.DisplayFormats
import java.util.Locale

/**
 * Tryb nazwy pliku TXT wybierany przy przypisywaniu (A10).
 *
 * [INHERIT] liczy nazwę z aktualnego tematu spotkania, [CUSTOM] pozwala wpisać własną,
 * a [CURRENT] zostawia nazwę pliku bez zmian. Etykiety są gotowe do pokazania —
 * ekran nie składa ich sam, żeby testy pilnowały polskich nazw trybów.
 */
enum class TxtNameMode(val label: String, val hint: String) {
    INHERIT(
        label = "Taka jak nagranie",
        hint = "Nazwa z bieżącego tematu spotkania — zmieni się razem z tematem."
    ),
    CUSTOM(
        label = "Własna nazwa",
        hint = "Wpisz nazwę sam. Końcówkę .txt dopiszemy, jeśli jej nie ma."
    ),
    CURRENT(
        label = "Zachowaj obecną",
        hint = "Plik przeniesie się bez zmiany nazwy."
    );

    fun toNameMode(): NameMode = when (this) {
        INHERIT -> NameMode.INHERIT
        CUSTOM -> NameMode.CUSTOM
        CURRENT -> NameMode.CURRENT
    }
}

/** Jedno spotkanie na liście wyboru dla przypisywanego TXT-a. */
data class TxtMeetingTarget(
    val meetingId: String,
    val title: String,
    val startUtcMs: Long,
    val dateText: String,
    val timeText: String,
    val durationText: String,
    val hasTxt: Boolean,
    val existingTxtName: String? = null,
    /** Nazwa, jaką plik dostałby w trybie „Taka jak nagranie”. */
    val suggestedName: String
) {
    val metaText: String
        get() = listOf(dateText, timeText, durationText)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
}

/** Wynik walidacji wybranej nazwy. */
sealed interface TxtNameResult {
    data class Ok(val fileName: String) : TxtNameResult
    data object Empty : TxtNameResult
    data class Illegal(val char: Char) : TxtNameResult
    data object TooLong : TxtNameResult
    data object Reserved : TxtNameResult

    val fileNameOrNull: String?
        get() = (this as? Ok)?.fileName
}

/** Istniejące przypisanie TXT-a, potrzebne do wykrycia konkurencyjnej próby. */
data class TxtAssignment(
    val meetingId: String,
    val title: String,
    val fileId: String
)

/** Powód, dla którego TXT-a nie da się przypisać. */
enum class TxtAssignProblem {
    NO_FILE,
    NOT_TXT,
    UNREADABLE,
    EMPTY_FILE,
    COPY_FAILED,
    NO_MEETING,
    GONE,
    NO_PERMISSION,
    AUTH,
    NO_FOLDER_PERMISSION,
    NO_LIBRARY,
    ALREADY_ASSIGNED,
    NAME_IN_USE,
    NAME_INVALID,
    QUEUE_FAILED,
    MOVE_FAILED,
    UPLOAD_FAILED
}

/**
 * Reguły ekranu „Przypisz transkrypt”: dobór nazwy, walidacja i wykrywanie konfliktu
 * przypisania. Wszystko czyste — bez Androida i bez Dysku — więc każdy tryb nazwy
 * ma test jednostkowy.
 */
object TxtAssignRules {

    const val FALLBACK_FILE_NAME = "transkrypt.txt"
    const val EXTENSION = "txt"

    /** Czy plik wolno przyjąć jako transkrypt. Decyduje **końcowe** rozszerzenie. */
    fun isTxt(displayName: String?, mimeType: String?): Boolean {
        val name = baseNameOf(displayName)
        val dot = name.lastIndexOf('.')
        if (dot > 0) {
            // „zeskanowana-notatka.txt.gif” to GIF, nie transkrypt — liczy się ostatnia końcówka.
            return name.substring(dot + 1).lowercase(Locale.ROOT) == EXTENSION
        }
        // Bez rozszerzenia decyduje typ z intencji (np. „notatka” z text/plain).
        return mimeType?.trim()?.lowercase(Locale.ROOT)?.startsWith("text/plain") == true
    }

    /** Nazwa do pokazania i zapisania: sama nazwa pliku, z końcówką `.txt`. */
    fun cleanFileName(raw: String?, mimeType: String?): String {
        val name = baseNameOf(raw)
        if (name.isBlank()) return FALLBACK_FILE_NAME
        if (name.lastIndexOf('.') > 0) return name
        return "$name.$EXTENSION"
    }

    /** Lista spotkań z biblioteki — od najnowszego, jak przy PDF. */
    fun targets(rows: List<MeetingRow>): List<TxtMeetingTarget> = orderNewestFirst(
        rows.map { row ->
            TxtMeetingTarget(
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
                hasTxt = row.hasTxt,
                existingTxtName = row.txtName?.takeIf { it.isNotBlank() },
                suggestedName = suggestedName(row.meeting)
            )
        }
    )

    fun orderNewestFirst(targets: List<TxtMeetingTarget>): List<TxtMeetingTarget> =
        targets.sortedWith(
            compareByDescending<TxtMeetingTarget> { it.startUtcMs }.thenBy { it.meetingId }
        )

    /** „Taka jak nagranie”: nazwa liczona z aktualnego tematu, nie z zapamiętanej wartości. */
    fun suggestedName(meeting: MeetingEntity): String =
        DriveNames.fileName(DriveNames.baseNameFor(meeting), FileRole.TXT.name)

    /** Cel dla jednego spotkania — potrzebny warstwie Dysku przy zleceniu przenoszenia. */
    fun targetFor(meeting: MeetingEntity): TxtMeetingTarget = TxtMeetingTarget(
        meetingId = meeting.id,
        title = pl.teczar.szuflada.text.NameBuilder.displayTitle(meeting.topic, meeting.baseName),
        startUtcMs = meeting.startUtcMs,
        dateText = DisplayFormats.date(meeting.localStartDate),
        timeText = DisplayFormats.timeRange(meeting.startUtcMs, meeting.endUtcMs, meeting.zoneId),
        durationText = DisplayFormats.duration(meeting.durationMs),
        hasTxt = false,
        existingTxtName = null,
        suggestedName = suggestedName(meeting)
    )

    /**
     * Nazwa pliku po przypisaniu. Pusta własna nazwa i znaki niedozwolone w nazwach
     * plików wracają jako błąd — ekran nie może po cichu podstawić czegoś innego.
     */
    fun resolveName(
        mode: TxtNameMode,
        target: TxtMeetingTarget,
        currentName: String,
        customRaw: String
    ): TxtNameResult = when (mode) {
        TxtNameMode.INHERIT -> TxtNameResult.Ok(target.suggestedName)
        TxtNameMode.CURRENT ->
            TxtNameResult.Ok(currentName.trim().ifBlank { target.suggestedName })

        TxtNameMode.CUSTOM -> customName(customRaw)
    }

    /** Walidacja własnej nazwy: niepusta, bez znaków niedozwolonych, z końcówką `.txt`. */
    fun customName(raw: String): TxtNameResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return TxtNameResult.Empty
        // Sama końcówka to nie nazwa pliku.
        if (trimmed.equals(".$EXTENSION", ignoreCase = true)) return TxtNameResult.Empty
        val base = if (
            trimmed.length > EXTENSION.length + 1 &&
            trimmed.endsWith(".$EXTENSION", ignoreCase = true)
        ) {
            trimmed.dropLast(EXTENSION.length + 1)
        } else {
            trimmed
        }
        if (base.isBlank()) return TxtNameResult.Empty
        // „Notatka.” i „..” to nazwy, których Windows i macOS nie przyjmą.
        if (base == "." || base == ".." || base.endsWith(".")) return TxtNameResult.Reserved
        // Końcówkę zostawiamy tak, jak ją wpisano (`.TXT` nie staje się `.txt`).
        val withExtension = if (trimmed.length > EXTENSION.length + 1 &&
            trimmed.endsWith(".$EXTENSION", ignoreCase = true)
        ) {
            trimmed
        } else {
            "$base.$EXTENSION"
        }
        return when (val check = FolderNames.check(withExtension)) {
            is NameCheck.Ok -> TxtNameResult.Ok(check.value)
            NameCheck.Empty -> TxtNameResult.Empty
            is NameCheck.Illegal -> TxtNameResult.Illegal(check.char)
            NameCheck.TooLong -> TxtNameResult.TooLong
            NameCheck.Reserved -> TxtNameResult.Reserved
        }
    }

    /** Podgląd nazwy na ekranie; `null`, gdy własna nazwa jest jeszcze niepoprawna. */
    fun previewName(
        mode: TxtNameMode,
        target: TxtMeetingTarget,
        currentName: String,
        customRaw: String
    ): String? = resolveName(mode, target, currentName, customRaw).fileNameOrNull

    /** Komunikat pod polem własnej nazwy. */
    fun nameMessage(result: TxtNameResult): String = when (result) {
        is TxtNameResult.Ok -> ""
        TxtNameResult.Empty -> "Wpisz nazwę pliku."
        is TxtNameResult.Illegal -> "Znak „${result.char}” nie może wystąpić w nazwie pliku."
        TxtNameResult.TooLong -> "Ta nazwa jest za długa. Skróć ją do 255 bajtów."
        TxtNameResult.Reserved -> "Ta nazwa jest zarezerwowana. Wybierz inną."
    }

    /** Zamiana transkryptu wymaga osobnego pytania — nigdy nie odłączamy starego po cichu. */
    fun needsReplacePrompt(target: TxtMeetingTarget): Boolean = target.hasTxt

    fun confirmTitle(target: TxtMeetingTarget): String =
        if (target.hasTxt) "Zamienić transkrypt?" else "Przypisać transkrypt?"

    fun confirmText(fileName: String, target: TxtMeetingTarget): String =
        if (target.hasTxt) {
            val old = target.existingTxtName?.let { "„$it”" } ?: "dotychczasowy transkrypt"
            "Spotkanie „${target.title}” ma już transkrypt ($old). Plik „$fileName” go zastąpi. " +
                "Stary transkrypt zostanie odłączony od spotkania i pozostanie na Dysku."
        } else {
            "Plik „$fileName” zostanie przypisany do spotkania „${target.title}” (${target.metaText})."
        }

    fun confirmAction(target: TxtMeetingTarget): String = if (target.hasTxt) "Zamień" else "Przypisz"

    fun successText(target: TxtMeetingTarget, fileName: String): String =
        "Transkrypt „$fileName” przypisany do spotkania „${target.title}”."

    /**
     * Konkurencyjna próba przypisania tego samego pliku. Jeden TXT ma najwyżej jedno
     * aktywne przypisanie, więc plik wskazany innemu spotkaniu jest jawnym błędem.
     */
    fun assignmentElsewhere(
        fileId: String,
        currentMeetingId: String,
        assignments: List<TxtAssignment>
    ): TxtAssignment? = assignments.firstOrNull {
        it.fileId == fileId && it.meetingId != currentMeetingId
    }

    fun problemTitle(problem: TxtAssignProblem): String = when (problem) {
        TxtAssignProblem.NO_FILE -> "Nie wybrano pliku"
        TxtAssignProblem.NOT_TXT -> "To nie jest transkrypt"
        TxtAssignProblem.UNREADABLE -> "Nie udało się odczytać pliku"
        TxtAssignProblem.EMPTY_FILE -> "Plik jest pusty"
        TxtAssignProblem.COPY_FAILED -> "Nie udało się zapisać kopii"
        TxtAssignProblem.NO_MEETING -> "Nie znaleziono spotkania"
        TxtAssignProblem.GONE -> "Plik zniknął z Dysku"
        TxtAssignProblem.NO_PERMISSION -> "Brak uprawnień do pliku"
        TxtAssignProblem.AUTH -> "Sesja Google wygasła"
        TxtAssignProblem.NO_FOLDER_PERMISSION -> "Brak uprawnień do folderu spotkania"
        TxtAssignProblem.NO_LIBRARY -> "Nie wybrano biblioteki"
        TxtAssignProblem.ALREADY_ASSIGNED -> "Ten plik jest już przypisany"
        TxtAssignProblem.NAME_IN_USE -> "Ta nazwa jest już zajęta"
        TxtAssignProblem.NAME_INVALID -> "Nieprawidłowa nazwa pliku"
        TxtAssignProblem.QUEUE_FAILED -> "Nie udało się zlecić przeniesienia"
        TxtAssignProblem.MOVE_FAILED -> "Nie udało się przenieść pliku"
        TxtAssignProblem.UPLOAD_FAILED -> "Nie udało się wgrać pliku"
    }

    fun problemText(problem: TxtAssignProblem): String = when (problem) {
        TxtAssignProblem.NO_FILE ->
            "Wskaż plik TXT. Udostępnij go z innej aplikacji albo wybierz z Dysku."

        TxtAssignProblem.NOT_TXT ->
            "Szuflada przypisuje transkrypty w formacie TXT. Wybierz plik z końcówką .txt."

        TxtAssignProblem.UNREADABLE ->
            "Nie udało się odczytać pliku. Sprawdź, czy plik nadal istnieje, i wskaż go ponownie."

        TxtAssignProblem.EMPTY_FILE ->
            "Plik jest pusty — nie ma w nim żadnego tekstu. Wybierz inny transkrypt."

        TxtAssignProblem.COPY_FAILED ->
            "Nie udało się zapisać kopii pliku w pamięci aplikacji. Spróbuj ponownie."

        TxtAssignProblem.NO_MEETING ->
            "To spotkanie zniknęło z szuflady. Wróć do biblioteki i spróbuj jeszcze raz."

        TxtAssignProblem.GONE ->
            "Ten plik nie jest już dostępny na Dysku. Wybierz inny transkrypt."

        TxtAssignProblem.NO_PERMISSION ->
            "Twoje konto Google nie ma prawa zmiany tego pliku. Poproś właściciela o dostęp " +
                "albo wybierz plik, który możesz edytować. Nic nie zostało zmienione."

        TxtAssignProblem.AUTH ->
            "Sesja Google wygasła. Połącz konto ponownie w Ustawieniach i spróbuj jeszcze raz. " +
                "Nic nie zostało zmienione."

        TxtAssignProblem.NO_FOLDER_PERMISSION ->
            "Folder dnia tego spotkania jest tylko do odczytu. Nie można do niego przenieść pliku. " +
                "Nic nie zostało zmienione."

        TxtAssignProblem.NO_LIBRARY ->
            "Nie wybrano folderu biblioteki. Wskaż go w Ustawieniach i spróbuj ponownie."

        TxtAssignProblem.ALREADY_ASSIGNED ->
            "Ten plik jest już przypisany do innego spotkania. Jeden transkrypt może mieć " +
                "tylko jedno przypisanie. Odłącz go tam, a potem spróbuj ponownie."

        TxtAssignProblem.NAME_IN_USE ->
            "W folderze dnia jest już plik o tej nazwie. Wybierz inną nazwę."

        TxtAssignProblem.NAME_INVALID ->
            "Popraw nazwę pliku i spróbuj ponownie."

        TxtAssignProblem.QUEUE_FAILED ->
            "Nie udało się zlecić przeniesienia. Spróbuj ponownie."

        TxtAssignProblem.MOVE_FAILED ->
            "Plik nie został przeniesiony. Sprawdź komunikat kolejki i spróbuj ponownie."

        TxtAssignProblem.UPLOAD_FAILED ->
            "Nie udało się wgrać pliku do folderu spotkania. Spróbuj ponownie."
    }

    fun fileSizeText(bytes: Long): String = PdfShareRules.fileSizeText(bytes)

    /**
     * Nazwa pliku w pamięci aplikacji dla udostępnionego TXT. `mid` nie może wyprowadzić
     * zapisu poza katalog `txt`, a znacznik czasu rozdziela dwie próby tego samego spotkania.
     */
    fun storageName(meetingId: String, timestampMs: Long): String {
        val safe = meetingId.map { ch ->
            if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_'
        }.joinToString("")
        val prefix = safe.ifBlank { "spotkanie" }
        return "txt-$prefix-$timestampMs.$EXTENSION"
    }

    private fun baseNameOf(raw: String?): String = raw
        ?.trim()
        ?.replace('\\', '/')
        ?.substringAfterLast('/')
        ?.trim()
        .orEmpty()
}
