package pl.teczar.szuflada.drive

/**
 * Kto wygrywa spór o temat spotkania.
 *
 * Reguła siedzi osobno, bo łatwo ją zepsuć „na oko”: punkt odniesienia bywa zanieczyszczony,
 * a wtedy porównanie „kto zmienił względem bazy” pozwala starszej zmianie nadpisać nowszą.
 * Liczy się **czas zmiany pola**, a przy remisie decyduje człowiek — zegary e-inku bywają
 * rozjechane, więc różnicę mniejszą od tolerancji uznajemy za brak rozstrzygnięcia.
 */
object TopicMergeRule {

    enum class Pick { LOCAL, REMOTE, ASK }

    /** Poniżej tej różnicy nie ma jak orzec starszeństwa. */
    const val TOLERANCE_MS = 2_000L

    /**
     * Rozstrzygnięcie z punktem odniesienia: spór jest wtedy, gdy **obie strony zmieniły pole**
     * względem ostatniego stanu uzgodnionego z Dyskiem. Czas rozstrzyga tylko wtedy, gdy nie ma
     * punktu odniesienia — inaczej zegary i kolejność zapisów decydują za człowieka.
     */
    fun decideWithBase(
        baseTopic: String?,
        localTopic: String?,
        localUpdatedAtMs: Long,
        remoteTopic: String?,
        remoteUpdatedAtMs: Long,
        localDirty: Boolean = false,
        baseUpdatedAtMs: Long = 0L,
        toleranceMs: Long = TOLERANCE_MS
    ): Pick {
        val base = baseTopic?.trim().orEmpty()
        val local = localTopic?.trim().orEmpty()
        val remote = remoteTopic?.trim().orEmpty()
        if (local == remote) return Pick.LOCAL
        if (local.isEmpty() && remote.isEmpty()) return Pick.LOCAL
        // Miejscowa zmiana czeka w kolejce, a zdalna też odbiega od bazy — to spór, nawet gdy
        // punkt odniesienia jest zanieczyszczony (wtedy właśnie `remote != base` jest jedynym
        // wiarygodnym sygnałem, że druga strona też coś zmieniła).
        if (localDirty && base.isNotEmpty() && remote != base && remoteUpdatedAtMs > baseUpdatedAtMs) {
            return Pick.ASK
        }
        // Dokument starszy niż nasz punkt odniesienia to zaległa kopia — nasza gałąź zmian jest
        // nowsza, więc publikujemy swoje, bez straszenia konfliktem.
        if (localDirty && remoteUpdatedAtMs < baseUpdatedAtMs) return Pick.LOCAL
        if (base.isEmpty()) return decide(localTopic, localUpdatedAtMs, remoteTopic, remoteUpdatedAtMs, toleranceMs)
        val localChanged = local != base
        val remoteChanged = remote != base
        return when {
            localChanged && remoteChanged -> Pick.ASK
            remoteChanged -> Pick.REMOTE
            localChanged -> Pick.LOCAL
            // Ani jedno, ani drugie nie odbiega od bazy — zostaje miejscowa (np. pusta).
            else -> Pick.LOCAL
        }
    }

    fun decide(
        localTopic: String?,
        localUpdatedAtMs: Long,
        remoteTopic: String?,
        remoteUpdatedAtMs: Long,
        toleranceMs: Long = TOLERANCE_MS
    ): Pick {
        val local = localTopic?.trim().orEmpty()
        val remote = remoteTopic?.trim().orEmpty()
        if (local.isEmpty() && remote.isEmpty()) return Pick.LOCAL
        // Puste pole to „brak zdania”, nie konkurencyjna wersja.
        if (local.isEmpty()) return Pick.REMOTE
        if (remote.isEmpty()) return Pick.LOCAL
        if (local == remote) return Pick.LOCAL
        val delta = localUpdatedAtMs - remoteUpdatedAtMs
        return when {
            delta > toleranceMs -> Pick.LOCAL
            delta < -toleranceMs -> Pick.REMOTE
            else -> Pick.ASK
        }
    }
}
