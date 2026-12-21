package pl.teczar.szuflada.rec

/**
 * Wspólne nazwy akcji i dodatków dla usługi nagrywania, powiadomień i UI.
 * Trzymane w jednym miejscu, aby powiadomienie, receiver i ekran nie rozjechały się.
 */
object RecordingIntents {

    const val ACTION_START = "pl.teczar.szuflada.rec.action.START"
    const val ACTION_STOP = "pl.teczar.szuflada.rec.action.STOP"
    const val ACTION_PAUSE = "pl.teczar.szuflada.rec.action.PAUSE"
    const val ACTION_RESUME = "pl.teczar.szuflada.rec.action.RESUME"
    /** Anuluje oczekujące auto-wznowienie po rozmowie („Nie wznawiaj” w powiadomieniu). */
    const val ACTION_CANCEL_AUTO = "pl.teczar.szuflada.rec.action.CANCEL_AUTO"
    const val ACTION_ADD_TOPIC = "pl.teczar.szuflada.rec.action.ADD_TOPIC"

    /** Identyfikator spotkania; ten sam klucz czyta UI z intencji otwierającej ekran. */
    const val EXTRA_MEETING_ID = "meetingId"

    /** Powód zatrzymania przekazywany do usługi (diagnostyka, tekst dla użytkownika). */
    const val EXTRA_REASON = "pl.teczar.szuflada.rec.extra.REASON"

    /** UI może na tej podstawie od razu otworzyć pytanie o temat. */
    const val EXTRA_OPEN_TOPIC_PROMPT = "openTopicPrompt"

    /** Czas dotknięcia Nagraj — trafia do meta.json i do wpisu spotkania. */
    const val EXTRA_STARTED_AT_UTC_MS = "pl.teczar.szuflada.rec.extra.STARTED_AT_UTC_MS"

    /** Strefa z chwili startu; zapisywana także w meta.json. */
    const val EXTRA_ZONE_ID = "pl.teczar.szuflada.rec.extra.ZONE_ID"
}
