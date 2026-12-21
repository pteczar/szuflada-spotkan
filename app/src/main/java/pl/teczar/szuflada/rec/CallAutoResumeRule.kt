package pl.teczar.szuflada.rec

/**
 * Reguły auto-wznowienia po rozmowie telefonicznej (#29). Czysta logika — bez Androida,
 * żeby dała się przetestować bez urządzenia.
 *
 * Cykl: nagranie trafia w tryb rozmowy (`audioManager.mode` IN_CALL / IN_COMMUNICATION) →
 * pauza z powodem CALL → czekamy, aż tryb wróci do NORMAL i utrzyma się przez [GRACE_MS] →
 * wznowienie tej samej sesji. Po [MAX_ATTEMPTS] próbach albo po [MAX_WAIT_MS] czekania
 * dajemy spokój i kończymy nagranie jako przerwane.
 */
internal object CallAutoResumeRule {

    const val GRACE_MS = 2_500L
    const val POLL_MS = 700L
    const val MAX_WAIT_MS = 15 * 60_000L
    const val MAX_ATTEMPTS = 3

    enum class Action { WAIT, RESUME, GIVE_UP, STOP_WAITING }

    /**
     * @param paused czy sesja jest w pauzie (fałsz = użytkownik ją zakończył albo już wznowił)
     * @param inCall czy `audioManager.mode` jest w trybie rozmowy
     * @param waitedMs jak długo trwa oczekiwanie na koniec rozmowy
     * @param normalMs jak długo tryb jest z powrotem NORMAL (0 = dopiero co wrócił)
     * @param attempts ile było prób wznowienia w tej sesji
     */
    fun decide(
        paused: Boolean,
        inCall: Boolean,
        waitedMs: Long,
        normalMs: Long,
        attempts: Int
    ): Action {
        if (!paused) return Action.STOP_WAITING
        if (waitedMs >= MAX_WAIT_MS) return Action.GIVE_UP
        if (inCall) return Action.WAIT
        if (normalMs < GRACE_MS) return Action.WAIT
        return if (attempts >= MAX_ATTEMPTS) Action.GIVE_UP else Action.RESUME
    }
}
