package pl.teczar.szuflada.playback

/**
 * Skoki „−15 s / +15 s” muszą się zatrzymać na granicach nagrania.
 *
 * Wcześniej przycisk wołał `pozycja + 15 000` bez ograniczenia, więc w nagraniu 12-sekundowym
 * stan pokazywał 1:15 / 0:12, a takiej pozycji nie da się ani ustawić w odtwarzaczu, ani zapisać
 * jako postępu. Reguła jest osobno, żeby dała się przetestować bez urządzenia.
 */
object SeekRules {

    const val STEP_MS = 15_000L

    /**
     * Skok zatrzymuje się sekundę przed końcem. Ustawienie pozycji dokładnie na końcu kończy
     * odtwarzanie (koniec strumienia), a wtedy odtwarzacz wraca do zera i wracał też zapisany
     * wcześniej postęp — wyglądało to jak „cofkę po kliknięciu +15 s”.
     */
    const val EDGE_GUARD_MS = 1_000L

    sealed class Result {
        /** Przesuń odtwarzanie na [toMs] (zawsze w granicach 0..długość). */
        data class Move(val toMs: Long) : Result()

        /** Już jesteśmy na końcu — dalej nie ma czego odtwarzać. */
        data class AtEnd(val durationMs: Long) : Result()

        /** Już jesteśmy na początku. */
        data object AtStart : Result()

        /** Nie znamy długości (nagranie jeszcze się nie wczytało). */
        data object UnknownDuration : Result()
    }

    fun forward(positionMs: Long, durationMs: Long, stepMs: Long = STEP_MS): Result {
        if (durationMs <= 0) return Result.UnknownDuration
        val limit = (durationMs - EDGE_GUARD_MS).coerceAtLeast(0)
        if (positionMs >= limit) return Result.AtEnd(durationMs)
        val target = positionMs + stepMs
        return Result.Move(if (target > limit) limit else target)
    }

    fun backward(positionMs: Long, durationMs: Long, stepMs: Long = STEP_MS): Result {
        if (positionMs <= 0) return Result.AtStart
        val target = positionMs - stepMs
        return Result.Move(if (target < 0) 0 else target)
    }
}
