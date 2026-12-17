package pl.teczar.szuflada.data

/**
 * Reguły historii plików roli (#23 etap 2). Czyste funkcje — bez bazy i Dysku — żeby dały się
 * przetestować bez Androida: co trafia do historii, kiedy wpis jest duplikatem, jak działa limit
 * i co zrobić z wpisem użytym ponownie („Użyj tego pliku”).
 */
object FileHistoryRules {

    /** Górny limit wpisów na rolę jednego spotkania; najstarsze wypadają pierwsze. */
    const val CAP = 20

    /** Wpis historii z wiersza, który właśnie przestaje być aktywny. */
    fun entryFor(row: MeetingFileEntity, atMs: Long): MeetingFileHistoryEntity? {
        val id = row.driveFileId ?: return null
        return MeetingFileHistoryEntity(
            meetingId = row.meetingId,
            role = row.role,
            driveFileId = id,
            name = row.displayName,
            version = row.version,
            sizeBytes = row.sizeBytes,
            replacedAt = atMs
        )
    }

    /**
     * Zmiana treści w miejscu (to samo id): nowa wersja pliku **i** inny rozmiar. Samo
     * przemianowanie w Dysku też podbija `version`, a nie jest nową treścią — stąd rozmiar.
     */
    fun contentChanged(oldVersion: String?, newVersion: String?, oldSize: Long, newSize: Long?): Boolean =
        oldVersion != newVersion && newSize != null && oldSize != newSize

    /** Ten sam plik w tej samej wersji — drugi raz nie ma czego dopisywać. */
    fun same(a: MeetingFileHistoryEntity, b: MeetingFileHistoryEntity): Boolean =
        a.role == b.role && a.driveFileId == b.driveFileId && a.version == b.version

    /**
     * Historia po dołożeniu wpisu: bez duplikatu, posortowana rosnąco (replacedAt, id),
     * przycięta do [cap] najnowszych wpisów na rolę.
     */
    fun append(
        existing: List<MeetingFileHistoryEntity>,
        entry: MeetingFileHistoryEntity,
        cap: Int = CAP
    ): List<MeetingFileHistoryEntity> {
        if (existing.any { same(it, entry) }) return existing
        val combined = existing + entry
        val kept = combined.groupBy { it.role }.flatMap { (_, rows) ->
            val sorted = rows.sortedWith(compareBy({ it.replacedAt }, { it.id }))
            if (sorted.size <= cap) sorted else sorted.takeLast(cap)
        }
        return kept.sortedWith(compareBy({ it.replacedAt }, { it.id }))
    }

    /**
     * „Użyj tego pliku”: użyty wpis wraca na rolę aktywną, więc znika z historii, a dotychczas
     * aktywny plik (jeśli był) trafia do historii zamiast niego.
     */
    fun afterReuse(
        existing: List<MeetingFileHistoryEntity>,
        reused: MeetingFileHistoryEntity,
        previousActive: MeetingFileEntity?,
        atMs: Long
    ): List<MeetingFileHistoryEntity> {
        val without = existing.filterNot { it.id == reused.id }
        val old = previousActive?.let { entryFor(it, atMs) } ?: return without
        return append(without, old)
    }
}
