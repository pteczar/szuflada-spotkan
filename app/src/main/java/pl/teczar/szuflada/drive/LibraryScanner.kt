package pl.teczar.szuflada.drive

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.teczar.szuflada.data.FileHistoryRules
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.Settings
import pl.teczar.szuflada.data.SzufladaDatabase
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

/**
 * Odczyt biblioteki na Dysku: folder dnia, stronicowanie, pary audio–TXT/PDF.
 *
 * Folder dnia to `<rootFolderId>/<yyyy-MM-dd>`; szukamy go po nazwie, a gdy nie
 * ma — tworzymy. Skan nigdy nie usuwa wpisów: niepełny wynik (błąd sieci,
 * przerwane stronicowanie) nie oznacza, że plik zniknął.
 */
class LibraryScanner(
    private val client: DriveClient,
    private val db: SzufladaDatabase,
    private val settings: Settings
) {

    /** Serializuje tworzenie folderów dnia w obrębie procesu. */
    private val dayFolderLock = Mutex()

    data class DayScan(
        val date: String,
        val dayFolderId: String?,
        val files: List<DriveFile> = emptyList(),
        val complete: Boolean = false,
        val message: String? = null
    )

    data class Pairing(
        val audio: DriveFile,
        val txt: DriveFile?,
        val pdf: DriveFile?,
        val txtCandidates: List<DriveFile>,
        val pdfCandidates: List<DriveFile>
    ) {
        val ambiguousTxt: Boolean get() = txt == null && txtCandidates.size > 1
        val ambiguousPdf: Boolean get() = pdf == null && pdfCandidates.size > 1
    }

    data class LinkResult(
        val linked: Boolean,
        val fileId: String? = null,
        val message: String? = null
    )

    // ------------------------------------------------------------- foldery

    /**
     * Zwraca ID folderu dnia, tworząc go, gdy nie istnieje.
     *
     * Tworzenie jest serializowane, bo dwie równoległe wysyłki (audio i TXT)
     * sprawdzały folder w tej samej chwili, obie go nie widziały i każda
     * zakładała własny — Drive pozwala na dwa foldery o identycznej nazwie.
     */
    suspend fun ensureDayFolder(rootFolderId: String, date: String, existingFolderId: String? = null): String {
        require(date.matches(ISO_DATE)) { "Data folderu musi mieć postać yyyy-MM-dd." }
        return dayFolderLock.withLock {
            if (!existingFolderId.isNullOrBlank()) {
                try {
                    val existing = client.getFile(existingFolderId, "id,name,trashed,mimeType,parents")
                    // Zapisany folder dnia mógł pochodzić z innej biblioteki — wtedy
                    // nie wolno do niego pisać, bo pliki rozjadą się między rooty.
                    if (!existing.trashed && existing.isFolder && rootFolderId in existing.parents) {
                        return@withLock existing.id
                    }
                } catch (_: DriveException.NotFound) {
                    // folder zniknął — szukamy po nazwie
                }
            }
            findDayFolder(rootFolderId, date)?.let { return@withLock it.id }
            val created = client.createFolder(date, rootFolderId)
            // Inne urządzenie mogło zdążyć przed nami. Po utworzeniu wybieramy
            // najstarszy folder dnia, a własny duplikat usuwamy, jeśli jest pusty.
            val winner = findDayFolder(rootFolderId, date)
            if (winner != null && winner.id != created.id) {
                val children = listFolder(created.id)
                if (children.files.isEmpty()) runCatching { client.trashFile(created.id) }
                winner.id
            } else {
                created.id
            }
        }
    }

    /**
     * Scala duplikaty folderów dnia: pliki przenosi do najstarszego, a puste
     * duplikaty wysyła do kosza. Zwraca mapę „duplikat → folder kanoniczny”,
     * żeby wołający poprawił `dayFolderId` w bazie.
     */
    suspend fun mergeDayDuplicates(rootFolderId: String): Map<String, String> {
        val page = client.listAll(
            DriveQuery.build(
                DriveQuery.inParents(rootFolderId),
                DriveQuery.folderOnly(),
                DriveQuery.notTrashed()
            ),
            pageSize = 200,
            maxPages = 3
        )
        val groups = page.files
            .filter { it.isFolder && it.name.matches(ISO_DATE) }
            .groupBy { it.name }
        val merged = LinkedHashMap<String, String>()
        for ((_, folders) in groups) {
            if (folders.size < 2) continue
            val sorted = folders.sortedWith(compareBy({ it.createdTime ?: "" }, { it.id }))
            val canonical = sorted.first()
            for (duplicate in sorted.drop(1)) {
                val listing = listFolder(duplicate.id)
                for (file in listing.files) {
                    runCatching { client.moveFile(file.id, listOf(duplicate.id), canonical.id) }
                }
                val left = listFolder(duplicate.id)
                if (left.files.isEmpty()) runCatching { client.trashFile(duplicate.id) }
                merged[duplicate.id] = canonical.id
            }
        }
        return merged
    }

    suspend fun findDayFolder(rootFolderId: String, date: String): DriveFile? {
        val page = client.listFiles(
            DriveQuery.build(
                DriveQuery.inParents(rootFolderId),
                DriveQuery.nameEquals(date),
                DriveQuery.folderOnly(),
                DriveQuery.notTrashed()
            ),
            pageSize = 20,
            fields = "files(id,name,createdTime,parents,trashed,mimeType)"
        )
        val candidates = page.files.filter { it.isFolder && it.name == date }
        if (candidates.isEmpty()) return null
        // Dwie strony mogły utworzyć ten sam folder: wybieramy deterministycznie
        // najstarszy, żeby oba urządzenia trafiły do tego samego miejsca.
        return candidates.sortedWith(compareBy({ it.createdTime ?: "" }, { it.id })).first()
    }

    suspend fun listFolder(folderId: String): DayScanResult {
        return try {
            val page = client.listAll(
                DriveQuery.build(DriveQuery.inParents(folderId), DriveQuery.notTrashed()),
                pageSize = 200,
                maxPages = 40
            )
            DayScanResult(page.files, page.nextPageToken == null, null)
        } catch (e: DriveException) {
            DayScanResult(emptyList(), false, e.message)
        }
    }

    data class DayScanResult(
        val files: List<DriveFile>,
        val complete: Boolean,
        val message: String?
    )

    /** Skan folderu dnia. Gdy `createIfMissing`, brak folderu nie jest błędem. */
    suspend fun scanDay(
        date: String,
        rootFolderId: String,
        existingFolderId: String? = null,
        createIfMissing: Boolean = false
    ): DayScan {
        // Zapisany folder mógł zostać scalony i wyrzucony do kosza — wtedy
        // wracamy do wyszukania po nazwie, inaczej skan czyta pustkę.
        val usableExisting = existingFolderId?.takeIf { id ->
            runCatching { !client.getFile(id, "id,trashed,mimeType").trashed }.getOrDefault(false)
        }
        val folderId = when {
            !usableExisting.isNullOrBlank() -> usableExisting
            else -> findDayFolder(rootFolderId, date)?.id
                ?: if (createIfMissing) ensureDayFolder(rootFolderId, date) else null
        } ?: return DayScan(date, null, emptyList(), true, null)
        val listing = listFolder(folderId)
        return DayScan(date, folderId, listing.files, listing.complete, listing.message)
    }

    // ------------------------------------------------------------- parowanie

    /**
     * Pary audio–TXT–PDF po pełnej nazwie bazowej: wielkość liter rozszerzenia
     * jest ignorowana, nazwy porównujemy po normalizacji NFC (macOS zapisuje NFD).
     */
    fun pair(files: List<DriveFile>): List<Pairing> {
        val audios = files.filter { DriveEntryKind.of(it) == DriveEntryKind.AUDIO }
        val txts = files.filter { DriveEntryKind.of(it) == DriveEntryKind.TXT }
            .groupBy { normalizeBase(it.name) }
        val pdfs = files.filter { DriveEntryKind.of(it) == DriveEntryKind.PDF }
            .groupBy { normalizeBase(it.name) }
        return audios.map { audio ->
            val key = normalizeBase(audio.name)
            val txtCandidates = txts[key].orEmpty()
            val pdfCandidates = pdfs[key].orEmpty()
            Pairing(
                audio = audio,
                txt = txtCandidates.singleOrNull(),
                pdf = pdfCandidates.singleOrNull(),
                txtCandidates = txtCandidates,
                pdfCandidates = pdfCandidates
            )
        }
    }

    fun normalizeBase(name: String): String {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
        val dot = normalized.lastIndexOf('.')
        return if (dot <= 0) normalized else normalized.substring(0, dot)
    }

    fun extensionLower(name: String): String {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
        val dot = normalized.lastIndexOf('.')
        return if (dot <= 0) "" else normalized.substring(dot + 1).lowercase(Locale.ROOT)
    }

    // ------------------------------------------------------------- łączenie

    /** Odświeża jeden folder dnia i aktualizuje powiązania spotkania. */
    suspend fun refreshMeeting(meeting: MeetingEntity): LinkResult {
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return LinkResult(false, null, "Nie wybrano folderu biblioteki.")
        val scan = scanDay(
            date = meeting.localStartDate,
            rootFolderId = rootId,
            existingFolderId = meeting.dayFolderId,
            createIfMissing = false
        )
        if (scan.dayFolderId == null) {
            return LinkResult(false, null, null)
        }
        if (scan.dayFolderId != meeting.dayFolderId) {
            db.meetingDao().upsert(meeting.copy(dayFolderId = scan.dayFolderId))
        }
        if (!scan.complete) {
            // Niepełny wynik nie może oznaczać usunięcia czegokolwiek.
            return LinkResult(false, null, scan.message)
        }
        val byId = scan.files.associateBy { it.id }
        updateAbsentFlags(meeting.id, byId)

        // Plik z `appProperties.mid` sam mówi, do jakiego spotkania należy — także wtedy,
        // gdy ma własną nazwę (PDF z Notes). Bez tego powiązanie zostawało tylko na urządzeniu,
        // które plik przypisało, i drugie urządzenie widziało pustą zakładkę „Notatka PDF".
        pl.teczar.szuflada.rec.RecLog.event(
            "refresh.mid id=${meeting.id.take(8)} base=${meeting.baseName} files=" +
                scan.files.joinToString(";") {
                    "${it.name}=${it.id.take(8)}/${it.appProperties["mid"]?.take(8)}/${it.appProperties["role"]}"
                }
        )
        // Jedno nagranie = jeden plik audio. Dwie kopie pod różnymi nazwami dają „skaczący" temat,
        // bo import czyta nazwę pliku. Nic nie usuwamy — zapisujemy listę i pytamy człowieka.
        val audioCopies = scan.files.filter { file ->
            file.appProperties["mid"] == meeting.id &&
                !file.trashed &&
                extensionLower(file.name) == "m4a"
        }.sortedByDescending { it.modifiedTime ?: "" }
        pl.teczar.szuflada.data.AudioCopies.put(
            meeting.id,
            audioCopies.map {
                pl.teczar.szuflada.data.AudioCopies.Copy(
                    fileId = it.id,
                    name = it.name,
                    sizeBytes = it.sizeBytes ?: 0L,
                    modifiedTime = it.modifiedTime.orEmpty()
                )
            }
        )
        var linkedByProperty = false
        for (file in scan.files) {
            if (file.appProperties["mid"] != meeting.id) continue
            val role = when (extensionLower(file.name)) {
                "txt" -> FileRole.TXT.name
                "pdf" -> FileRole.PDF.name
                else -> null
            } ?: continue
            // Pusty wiersz roli (bez pliku) nie może blokować podpięcia — blokuje tylko
            // wiersz już powiązany z innym plikiem na Dysku.
            val existingRow = db.fileDao().one(meeting.id, role)
            // Powiązanie z plikiem, którego nie ma już w folderze dnia, jest martwe —
            // nie może blokować pliku, który sam wskazuje to spotkanie przez `mid`.
            val existingAlive = existingRow?.driveFileId?.let { byId.containsKey(it) } == true
            if (existingRow?.driveFileId != null && existingAlive) {
                pl.teczar.szuflada.rec.RecLog.event(
                    "link.mid skip=${meeting.id.take(8)} role=$role existing=${existingRow.driveFileId?.take(8)}"
                )
                continue
            }
            if (existingRow?.driveFileId != null) {
                // Wiersz wskazuje plik, którego nie ma w folderze — odpinamy, zanim podepniemy nowy.
                db.fileDao().delete(meeting.id, role)
            }
            val result = linkFile(meeting, role, file, NameMode.CUSTOM.name, quiet = true)
            pl.teczar.szuflada.rec.RecLog.event(
                "link.mid result=${meeting.id.take(8)} role=$role linked=${result.linked} msg=${result.message}"
            )
            linkedByProperty = linkedByProperty || result.linked
        }
        val base = meeting.baseName
        if (base.isNullOrBlank()) return LinkResult(linkedByProperty, null, null)
        val pair = pair(scan.files).firstOrNull { normalizeBase(it.audio.name) == base }
        if (pair == null) {
            pl.teczar.szuflada.data.FileCandidates.put(meeting.id, emptyList())
            return LinkResult(false, null, null)
        }
        var linked = linkedByProperty
        var message: String? = null
        val candidates = ArrayList<pl.teczar.szuflada.data.FileCandidates.Candidate>()
        val txt = pair.txt
        if (txt != null) {
            val near = nearDuplicates(base, scan.files, DriveEntryKind.TXT)
            if (near.isNotEmpty()) {
                // Dwa pliki o tym samym czasie nagrania — decyduje człowiek, nie synchronizacja.
                message = "W folderze dnia są też pliki podobne do tego nagrania: " +
                    near.joinToString(", ") + ". Wybierz właściwy ręcznie."
            } else {
                val (didLink, refusal) = linkOrAsk(meeting, FileRole.TXT.name, txt, candidates)
                linked = linked || didLink
                message = message ?: refusal
            }
        }
        val pdf = pair.pdf
        if (pdf != null) {
            val (didLink, refusal) = linkOrAsk(meeting, FileRole.PDF.name, pdf, candidates)
            linked = linked || didLink
            message = message ?: refusal
        }
        // Kandydat do podmiany (stary plik nadal w folderze pod inną nazwą) trafia na kartę
        // jako pytanie „Podmień / Zostaw”; skan nie podmienia po cichu.
        pl.teczar.szuflada.data.FileCandidates.put(meeting.id, candidates)
        return LinkResult(linked, null, message)
    }

    /**
     * Podpina plik do roli albo — gdy rola wskazuje na inny, wciąż istniejący plik —
     * zapisuje go jako kandydata do podmiany (pytanie na karcie). Zwraca (podpięto, komunikat).
     */
    private suspend fun linkOrAsk(
        meeting: MeetingEntity,
        role: String,
        file: DriveFile,
        candidates: MutableList<pl.teczar.szuflada.data.FileCandidates.Candidate>
    ): Pair<Boolean, String?> {
        val existing = db.fileDao().one(meeting.id, role)
        val mode = pl.teczar.szuflada.data.FileReplaceRule.decide(
            existing?.driveFileId,
            existing?.absent == true,
            file.id
        )
        if (mode == pl.teczar.szuflada.data.FileReplaceRule.Mode.ASK) {
            candidates += pl.teczar.szuflada.data.FileCandidates.Candidate(role, file.id, file.name)
            pl.teczar.szuflada.rec.RecLog.event(
                "link.candidate id=${meeting.id.take(8)} role=$role fid=${file.id.take(8)} name=${file.name}"
            )
            return false to null
        }
        val result = linkFile(meeting, role, file, NameMode.CURRENT.name, quiet = true)
        return result.linked to result.message
    }

    /** Pliki „obok” tej samej nazwy bazowej: `… — druga`, `… (1)`, `…_v2`. */
    private fun nearDuplicates(base: String, files: List<DriveFile>, kind: DriveEntryKind): List<String> =
        pl.teczar.szuflada.data.TxtDuplicates.near(
            base,
            files.filter { DriveEntryKind.of(it) == kind }.map { normalizeBase(it.name) }
        )

    /** Automatyczne dołączenie TXT (F08) — tylko jednoznaczna para. */
    suspend fun autoLink(meetingId: String, role: String): LinkResult {
        val meeting = db.meetingDao().byId(meetingId)
            ?: return LinkResult(false, null, "Nie znaleziono spotkania.")
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return LinkResult(false, null, "Nie wybrano folderu biblioteki.")
        val scan = scanDay(meeting.localStartDate, rootId, meeting.dayFolderId, createIfMissing = false)
        if (scan.dayFolderId == null) {
            return LinkResult(false, null, "Folder dnia nie istnieje jeszcze na Dysku.")
        }
        if (!scan.complete) {
            return LinkResult(false, null, scan.message ?: "Nie udało się odczytać folderu dnia.")
        }
        val base = meeting.baseName
            ?: return LinkResult(false, null, "Spotkanie nie ma jeszcze nazwy bazowej na Dysku.")
        val pair = pair(scan.files).firstOrNull { normalizeBase(it.audio.name) == base }
        if (pair == null) {
            return LinkResult(false, null, "Nie znaleziono nagrania tego spotkania w folderze dnia.")
        }
        val candidates = if (role == FileRole.TXT.name) pair.txtCandidates else pair.pdfCandidates
        val chosen = if (role == FileRole.TXT.name) pair.txt else pair.pdf
        val alreadyLinked = db.fileDao().one(meeting.id, role) != null
        if (chosen != null && !alreadyLinked) {
            // Ten sam czas nagrania, a obok leży plik z dopiskiem („— druga”, „(1)”, „- kopia”).
            // Nie wybieramy po cichu: przy dwóch kandydatach decyduje człowiek.
            val wantedKind = if (role == FileRole.TXT.name) DriveEntryKind.TXT else DriveEntryKind.PDF
            val near = nearDuplicates(base, scan.files, wantedKind)
            pl.teczar.szuflada.rec.RecLog.event(
                "autolink base=$base role=$role txtFiles=${scan.files.count { DriveEntryKind.of(it) == wantedKind }} near=${near.size} chosen=${chosen?.name}"
            )
            if (near.isNotEmpty()) {
                return LinkResult(
                    false,
                    null,
                    "W folderze dnia są też pliki podobne do tego nagrania: " +
                        near.joinToString(", ") + ". Wybierz właściwy ręcznie."
                )
            }
        }
        if (chosen == null) {
            return when {
                candidates.size > 1 -> LinkResult(
                    false,
                    null,
                    "W folderze dnia jest kilka plików o tej nazwie bazowej. Wybierz właściwy ręcznie."
                )

                else -> LinkResult(false, null, "Brak pliku pasującego do nazwy nagrania.")
            }
        }
        return linkFile(meeting, role, chosen, NameMode.CURRENT.name, quiet = false)
    }

    /**
     * Podmienia plik roli na wskazany plik z folderu dnia — wywoływane po „Podmień”
     * człowieka (kandydat z [pl.teczar.szuflada.data.FileCandidates]). Stary plik na Dysku
     * zostaje nietknięty.
     */
    suspend fun replaceRole(meeting: MeetingEntity, role: String, fileId: String): LinkResult {
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return LinkResult(false, null, "Nie wybrano folderu biblioteki.")
        val scan = scanDay(meeting.localStartDate, rootId, meeting.dayFolderId, createIfMissing = false)
        if (scan.dayFolderId == null) {
            return LinkResult(false, null, "Folder dnia nie istnieje na Dysku.")
        }
        if (!scan.complete) {
            return LinkResult(false, null, scan.message ?: "Nie udało się odczytać folderu dnia.")
        }
        val file = scan.files.firstOrNull { it.id == fileId }
            ?: return LinkResult(false, null, "Pliku nie ma już w folderze dnia.")
        val result = linkFile(meeting, role, file, NameMode.CURRENT.name, quiet = false, replaceExisting = true)
        if (result.linked) pl.teczar.szuflada.data.FileCandidates.remove(meeting.id, role)
        return result
    }

    private suspend fun linkFile(
        meeting: MeetingEntity,
        role: String,
        file: DriveFile,
        nameMode: String,
        quiet: Boolean,
        replaceExisting: Boolean = false
    ): LinkResult {
        val existing = db.fileDao().one(meeting.id, role)
        if (existing?.driveFileId == file.id) {
            if (FileHistoryRules.contentChanged(existing.version, file.version, existing.sizeBytes, file.sizeBytes)) recordHistory(existing)
            db.fileDao().upsert(existing.copy(absent = false, version = file.version, displayName = file.name))
            return LinkResult(false, file.id, null)
        }
        val takenBy = db.fileDao().byDriveId(file.id).firstOrNull {
            it.role == role && it.meetingId != meeting.id
        }
        if (takenBy != null) {
            return LinkResult(
                false,
                null,
                "Ten plik jest już dołączony do innego spotkania. Jeden plik może mieć jedno przypisanie."
            )
        }
        if (existing?.driveFileId != null) {
            // Podmiana roli na nowy plik jest dozwolona, gdy stary zniknął z folderu (absent)
            // albo człowiek kliknął „Podmień”. Na Dysku nic nie kasujemy: stary plik usunął
            // człowiek, a w wariancie „Podmień” nadal leży w folderze (np. przemianowany).
            if (!replaceExisting && !existing.absent) {
                return LinkResult(
                    false,
                    null,
                    "Spotkanie ma już inny plik w roli $role. Odłącz go przed połączeniem nowego."
                )
            }
            recordHistory(existing)
            db.fileDao().upsert(
                existing.copy(
                    driveFileId = file.id,
                    parentId = file.parents.firstOrNull() ?: existing.parentId,
                    version = file.version,
                    sizeBytes = file.sizeBytes ?: 0L,
                    sha256 = null,
                    localPath = null,
                    nameMode = nameMode,
                    displayName = file.name,
                    linkedAt = System.currentTimeMillis(),
                    verifiedAt = System.currentTimeMillis(),
                    origin = "DRIVE",
                    absent = false
                )
            )
            pl.teczar.szuflada.rec.RecLog.event(
                "link.replace id=${meeting.id.take(8)} role=$role old=${existing.driveFileId?.take(8)} " +
                    "new=${file.id.take(8)} why=" + (if (replaceExisting) "user" else "absent")
            )
            return LinkResult(true, file.id, null)
        }
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meeting.id,
                role = role,
                driveFileId = file.id,
                parentId = file.parents.firstOrNull(),
                version = file.version,
                sizeBytes = file.sizeBytes ?: 0L,
                sha256 = null,
                localPath = null,
                nameMode = nameMode,
                displayName = file.name,
                linkedAt = System.currentTimeMillis(),
                verifiedAt = System.currentTimeMillis(),
                origin = "DRIVE",
                absent = false
            )
        )
        return LinkResult(true, file.id, if (quiet) null else null)
    }

    /**
     * Dokłada wiersz do historii ról (#23 etap 2): referencję do pliku, który właśnie traci
     * aktywną rolę (podmiana, „Podmień”, nowa wersja w miejscu). Bez kopii treści.
     */
    private suspend fun recordHistory(row: MeetingFileEntity) {
        val entry = FileHistoryRules.entryFor(row, System.currentTimeMillis()) ?: return
        val rows = db.fileHistoryDao().forMeeting(row.meetingId)
        if (rows.any { FileHistoryRules.same(it, entry) }) return
        db.fileHistoryDao().insert(entry)
        val perRole = db.fileHistoryDao().forMeeting(row.meetingId)
            .filter { it.role == row.role }
            .sortedWith(compareBy({ it.replacedAt }, { it.id }))
        if (perRole.size > FileHistoryRules.CAP) {
            perRole.take(perRole.size - FileHistoryRules.CAP).forEach { db.fileHistoryDao().delete(it.id) }
        }
        pl.teczar.szuflada.rec.RecLog.event(
            "history.add id=${row.meetingId.take(8)} role=${row.role} fid=${entry.driveFileId.take(8)}"
        )
    }

    /**
     * „Użyj tego pliku” z historii: rola wraca do wcześniejszego pliku z folderu dnia
     * (bez kopii treści — tylko wskaźnik), a dotychczas aktywny plik trafia do historii.
     */
    suspend fun useHistoryFile(meetingId: String, historyId: Long): LinkResult {
        val entry = db.fileHistoryDao().byId(historyId)
            ?: return LinkResult(false, null, "Nie ma już tego wpisu historii.")
        val meeting = db.meetingDao().byId(meetingId)
            ?: return LinkResult(false, null, "Nie ma takiego spotkania.")
        val result = replaceRole(meeting, entry.role, entry.driveFileId)
        if (result.linked) db.fileHistoryDao().delete(historyId)
        return result
    }

    private suspend fun updateAbsentFlags(meetingId: String, remoteById: Map<String, DriveFile>) {
        val rows = db.fileDao().forMeeting(meetingId)
        for (row in rows) {
            val id = row.driveFileId ?: continue
            val remote = remoteById[id]
            if (remote == null) {
                if (!row.absent) db.fileDao().upsert(row.copy(absent = true))
            } else {
                if (FileHistoryRules.contentChanged(row.version, remote.version, row.sizeBytes, remote.sizeBytes)) recordHistory(row)
                val updated = row.copy(
                    absent = false,
                    version = remote.version,
                    displayName = remote.name,
                    sizeBytes = remote.sizeBytes ?: row.sizeBytes
                )
                if (updated != row) db.fileDao().upsert(updated)
            }
        }
    }

    // ------------------------------------------------------------- ostatnie pliki

    /**
     * Pliki ostatnio otwierane na koncie, posortowane po `viewedByMeTime`.
     * Kolejne strony pobieramy, gdy poprzednie nie mają pasującego rozszerzenia.
     */
    suspend fun recentFiles(kind: DriveEntryKind, limit: Int = 20): List<DriveFile> {
        val accepted = when (kind) {
            DriveEntryKind.TXT -> setOf("txt")
            DriveEntryKind.PDF -> setOf("pdf")
            DriveEntryKind.AUDIO -> setOf("m4a", "aac", "mp4", "wav", "opus")
            else -> emptySet()
        }
        if (accepted.isEmpty()) return emptyList()
        val out = ArrayList<DriveFile>()
        var token: String? = null
        var pages = 0
        // Zbieramy dwa razy więcej niż potrzeba: porządek „po otwarciu” liczymy dopiero tutaj.
        // Drive API nie umie sortować po `viewedByMeTime` z klauzulą `or`, a pliki utworzone
        // przez aplikację (i przez synchronizację Dysku) w ogóle nie mają `viewedByMeTime` —
        // wcześniejsze zapytanie z `viewedByMeTime != null` dawało pustą listę.
        val collected = ArrayList<DriveFile>()
        do {
            val page = client.listFiles(
                DriveQuery.build(DriveQuery.userFilesNoShortcuts()),
                pageToken = token,
                pageSize = 100,
                orderBy = "modifiedTime desc",
                fields = DriveClient.LIST_FIELDS
            )
            for (file in page.files) {
                if (extensionLower(file.name) !in accepted) continue
                // Odrzucamy `x.txt.gif` i inne podwójne rozszerzenia: liczy się końcowe.
                collected += file
            }
            token = page.nextPageToken
            pages++
        } while (token != null && pages < 3)

        // Otwarte pliki idą pierwsze (najświeżej otwarte), a za nimi te, których nikt nie
        // otwierał — po czasie modyfikacji. Dzięki temu wybór nigdy nie jest pusty,
        // gdy na Dysku są transkrypty utworzone zdalnie.
        // Znaczniki są w ISO 8601, więc porządek leksykograficzny = porządek czasu.
        collected.sortByDescending { it.viewedByMeTime ?: it.modifiedTime ?: "" }
        for (file in collected) {
            if (file.viewedByMeTime == null && file.modifiedTime == null) continue
            out += file
            if (out.size >= limit) break
        }
        return out
    }

    private companion object {
        val ISO_DATE = Regex("""\d{4}-\d{2}-\d{2}""")
    }
}
