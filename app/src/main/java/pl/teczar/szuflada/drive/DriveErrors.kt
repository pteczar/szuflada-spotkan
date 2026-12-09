package pl.teczar.szuflada.drive

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Błędy warstwy Dysku. Każdy komunikat jest po polsku i nadaje się wprost do
 * pokazania użytkownikowi. Szczegóły techniczne zostają w [cause] i nigdy nie
 * zawierają nagłówka Authorization ani tokenu.
 */
sealed class DriveException(message: String, cause: Throwable? = null) : IOException(message, cause) {

    /**
     * Błąd przejściowy: brak sieci, 408, 429 albo 5xx. Operację warto ponowić,
     * a [retryAfterMs] mówi, po jakim czasie (z nagłówka Retry-After).
     */
    class Transient(
        val status: Int?,
        val retryAfterMs: Long?,
        message: String,
        cause: Throwable? = null
    ) : DriveException(message, cause)

    /** 401 — token wygasł albo został unieważniony. Wymaga odświeżenia zgody. */
    class Auth(message: String, cause: Throwable? = null) : DriveException(message, cause)

    /** 403 — brak uprawnień, folder tylko do odczytu, brak miejsca na Dysku. */
    class Forbidden(message: String, cause: Throwable? = null) : DriveException(message, cause)

    /** 404 — plik lub folder nie istnieje (także na innym koncie albo w koszu). */
    class NotFound(message: String, cause: Throwable? = null) : DriveException(message, cause)

    /** 409/412 — kolizja nazwy, nieaktualna wersja, plik o tym ID już istnieje. */
    class Conflict(message: String, cause: Throwable? = null) : DriveException(message, cause)

    /** Inny błąd wymagający decyzji człowieka. */
    class Other(val status: Int?, message: String, cause: Throwable? = null) : DriveException(message, cause)
}

/** Czy ponowienie ma szansę powodzenia bez działań użytkownika. */
val DriveException.retryable: Boolean
    get() = when (this) {
        is DriveException.Transient -> true
        // 401 ponawiamy raz po odświeżeniu tokenu; jeśli odświeżenie się nie uda,
        // warstwa wyżej zamienia to na NeedsReconnect i czeka na użytkownika.
        is DriveException.Auth -> true
        else -> false
    }

/** Czy błąd wymaga reakcji człowieka (ponowne połączenie, wybór pliku, miejsce). */
val DriveException.needsUserAction: Boolean
    get() = this is DriveException.Forbidden ||
        this is DriveException.Conflict ||
        (this is DriveException.Other && status != null && status in 400..499)

/**
 * Zamiana odpowiedzi HTTP Dysku na typy domenowe. Dzięki temu kolejka wysyłki
 * rozróżnia ponowienie od błędu wymagającego decyzji użytkownika.
 */
object DriveErrors {

    /**
     * Buduje wyjątek dla nieudanej odpowiedzi. [retryAfterMs] pochodzi z nagłówka
     * Retry-After (sekundy albo data HTTP).
     */
    fun fromHttp(
        status: Int,
        body: String?,
        retryAfterHeader: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): DriveException {
        val detail = messageFromBody(body)
        return when (status) {
            401 -> DriveException.Auth(
                "Dostęp do Dysku wygasł. Odświeżę go automatycznie; jeśli to nie pomoże, połącz konto ponownie."
            )

            403 -> DriveException.Forbidden(forbiddenMessage(detail))

            404 -> DriveException.NotFound(
                "Nie znaleziono pliku na Dysku. Mógł zostać usunięty albo należy do innego konta."
            )

            409 -> DriveException.Conflict(
                "Na Dysku jest już plik o tej nazwie lub o tym identyfikatorze. " +
                    "Zmień nazwę albo usuń duplikat, żeby nie nadpisać danych."
            )

            410 -> DriveException.NotFound(
                "Sesja wysyłki wygasła, a plik nie został zapisany. Wznawiam od nowa."
            )

            412 -> DriveException.Conflict(
                "Plik zmienił się na innym urządzeniu. Odśwież szufladę i spróbuj ponownie."
            )

            416 -> DriveException.Other(
                416,
                "Zapisana pozycja odsłuchu wykracza poza plik na Dysku. Odtwarzanie zacznie się od początku."
            )

            408, 429 -> DriveException.Transient(
                status,
                retryAfterMs(retryAfterHeader, nowMs),
                "Dysk jest chwilowo zajęty. Ponowię automatycznie."
            )

            in 500..599 -> DriveException.Transient(
                status,
                retryAfterMs(retryAfterHeader, nowMs),
                "Dysk nie odpowiada prawidłowo. Ponowię automatycznie."
            )

            else -> DriveException.Other(
                status,
                "Dysk zwrócił nieoczekiwany błąd ($status)." + if (detail != null) " $detail" else ""
            )
        }
    }

    /** Brak sieci albo przerwane połączenie — zawsze ponawialne, nigdy nie gubi danych. */
    fun network(cause: IOException): DriveException = DriveException.Transient(
        status = null,
        retryAfterMs = null,
        message = "Brak połączenia z internetem. Zmiany poczekają i wyślą się po odzyskaniu sieci.",
        cause = cause
    )

    /** Odpowiedź, której nie da się odczytać jako JSON. */
    fun malformed(code: Int, cause: Throwable?): DriveException = DriveException.Other(
        code,
        "Dysk zwrócił odpowiedź, której nie potrafię odczytać. Spróbuj ponownie.",
        cause
    )

    /**
     * Nagłówek Retry-After przyjmuje liczbę sekund albo datę HTTP. Zwracamy
     * milisekundy oczekiwania albo null, gdy nagłówka nie ma lub jest błędny.
     */
    fun retryAfterMs(header: String?, nowMs: Long): Long? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds * 1000L).coerceIn(0L, MAX_RETRY_AFTER_MS)
        }
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (pattern in formats) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                val parsed = format.parse(value) ?: continue
                return (parsed.time - nowMs).coerceIn(0L, MAX_RETRY_AFTER_MS)
            } catch (_: ParseException) {
                // próbujemy kolejny format
            }
        }
        return null
    }

    /**
     * Wyciąga `error.message` **oraz** `error.errors[].reason` z ciała odpowiedzi Dysku.
     *
     * Sam `message` nie wystarcza: przy 403 Drive pisze ogólnie „insufficient permissions”, a prawdziwy
     * powód (brak miejsca, folder tylko do odczytu) siedzi dopiero w `reason`. Bez tego użytkownik
     * dostawał „Dysk odmówił dostępu” także wtedy, gdy problemem był pełny Dysk.
     */
    fun messageFromBody(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return try {
            val root = JSONObject(body)
            val error = root.optJSONObject("error")
            val message = error?.optString("message").orEmpty().take(300)
            val reasons = error?.optJSONArray("errors")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.optString("reason")?.takeIf { it.isNotBlank() }
                }
            }.orEmpty()
            val combined = (listOf(message) + reasons).filter { it.isNotBlank() }.joinToString(" ")
            combined.ifBlank { null }
        } catch (_: JSONException) {
            null
        }
    }

    /**
     * 403 ma kilka różnych przyczyn; użytkownik musi wiedzieć, czy chodzi
     * o uprawnienia, o miejsce, czy o folder tylko do odczytu.
     */
    private fun forbiddenMessage(detail: String?): String {
        val reason = detail.orEmpty()
        return when {
            reason.contains("storageQuota", ignoreCase = true) ||
                reason.contains("quota", ignoreCase = true) ->
                "Na Dysku brakuje miejsca. Zwolnij miejsce albo wybierz inny folder biblioteki."

            reason.contains("insufficientFilePermissions", ignoreCase = true) ||
                reason.contains("forbidden", ignoreCase = true) ->
                "Brak uprawnień do tego pliku lub folderu na Dysku. " +
                    "Sprawdź, czy konto ma prawo zapisu w wybranej bibliotece."

            reason.contains("cannotAddChildren", ignoreCase = true) ->
                "W tym folderze nie można tworzyć plików. Wskaż inny folder biblioteki."

            reason.contains("accessNotConfigured", ignoreCase = true) ||
                reason.contains("driveApi", ignoreCase = true) ->
                "Drive API nie jest włączone w projekcie Google. Zgłoś to osobie budującej aplikację."

            else -> "Dysk odmówił dostępu. Sprawdź uprawnienia konta i wybrany folder biblioteki."
        }
    }

    private const val MAX_RETRY_AFTER_MS = 6L * 60L * 60L * 1000L
}
