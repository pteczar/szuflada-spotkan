package pl.teczar.szuflada.auth

/**
 * Warstwa uwierzytelnienia (#32) — czysta logika blokady aplikacji, bez Androida, więc
 * testuje się w JVM. Zasady:
 *  - zimny start: bramka od razu, jeśli blokada włączona;
 *  - powrót z tła: bramka po [timeoutMs] od `onStop` (0 = natychmiast);
 *  - wyłączona blokada nigdy nie zasłania aplikacji.
 */
object AuthLockPolicy {

    const val DEFAULT_TIMEOUT_MS = 60_000L

    /** Opcje „Blokuj ponownie” w kolejności na ekranie Ustawień. */
    val TIMEOUTS: List<Pair<Long, String>> = listOf(
        0L to "Natychmiast",
        60_000L to "Po 1 min",
        300_000L to "Po 5 min",
        900_000L to "Po 15 min"
    )

    fun coldStartLocked(enabled: Boolean): Boolean = enabled

    fun relockOnReturn(enabled: Boolean, timeoutMs: Long, awayMs: Long): Boolean =
        enabled && awayMs >= timeoutMs

    /** Przełącznik w Ustawieniach może być włączony tylko, gdy system ma czym potwierdzić tożsamość. */
    fun canEnable(canAuthenticate: Boolean): Boolean = canAuthenticate

    /** Czas spoza listy (np. po ręcznej zmianie prefs) wraca do domyślnego. */
    fun normalizeTimeout(timeoutMs: Long): Long =
        if (TIMEOUTS.any { it.first == timeoutMs }) timeoutMs else DEFAULT_TIMEOUT_MS
}
