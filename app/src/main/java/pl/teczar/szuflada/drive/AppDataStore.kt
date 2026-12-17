package pl.teczar.szuflada.drive

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.PlaybackEntity
import pl.teczar.szuflada.data.Settings
import pl.teczar.szuflada.data.SzufladaDatabase
import java.io.File

/** Postęp odsłuchu jednego urządzenia w pliku stanu spotkania. */
data class AppPlayback(
    val positionMs: Long,
    val updatedAtMs: Long,
    val deviceId: String,
    val revision: Long
)

/** Zapamiętana odpowiedź na propozycję tematu z nazwy PDF. */
data class AppPdfSuggestion(
    val pdfFileId: String,
    val proposedTopic: String,
    val decision: String,
    val decidedAt: Long
)

/**
 * Mały, wersjonowany dokument spotkania w `appDataFolder`. Wersja schematu
 * ([SCHEMA]) pozwala odrzucić dokument z przyszłego wydania bez psucia danych.
 */
data class MeetingAppState(
    val meetingId: String,
    val revision: Long,
    val updatedAtMs: Long,
    val deviceId: String,
    val topic: String?,
    val topicMode: String,
    val topicUpdatedAtMs: Long,
    val baseName: String?,
    val summaryFileId: String?,
    val playback: AppPlayback?,
    val pdfSuggestion: AppPdfSuggestion?
) {
    fun toJson(): JSONObject = JSONObject()
        .put("schema", SCHEMA)
        .put("app", "szuflada")
        .put("meetingId", meetingId)
        .put("revision", revision)
        .put("updatedAtMs", updatedAtMs)
        .put("deviceId", deviceId)
        .put("topic", topic ?: JSONObject.NULL)
        .put("topicMode", topicMode)
        .put("topicUpdatedAtMs", topicUpdatedAtMs)
        .put("baseName", baseName ?: JSONObject.NULL)
        .put("summaryFileId", summaryFileId ?: JSONObject.NULL)
        .put("playback", playback?.let {
            JSONObject()
                .put("positionMs", it.positionMs)
                .put("updatedAtMs", it.updatedAtMs)
                .put("deviceId", it.deviceId)
                .put("revision", it.revision)
        } ?: JSONObject.NULL)
        .put("pdfSuggestion", pdfSuggestion?.let {
            JSONObject()
                .put("pdfFileId", it.pdfFileId)
                .put("proposedTopic", it.proposedTopic)
                .put("decision", it.decision)
                .put("decidedAt", it.decidedAt)
        } ?: JSONObject.NULL)

    companion object {
        const val SCHEMA = 1

        fun fromJson(json: JSONObject): MeetingAppState? {
            if (json.optInt("schema", 0) != SCHEMA) return null
            val meetingId = json.strOrNull("meetingId") ?: return null
            val playback = json.optJSONObject("playback")?.let {
                AppPlayback(
                    positionMs = it.optLong("positionMs", 0L),
                    updatedAtMs = it.optLong("updatedAtMs", 0L),
                    deviceId = it.strOrNull("deviceId").orEmpty(),
                    revision = it.optLong("revision", 0L)
                )
            }
            val suggestion = json.optJSONObject("pdfSuggestion")?.let {
                AppPdfSuggestion(
                    pdfFileId = it.strOrNull("pdfFileId") ?: return@let null,
                    proposedTopic = it.optString("proposedTopic"),
                    decision = it.optString("decision"),
                    decidedAt = it.optLong("decidedAt", 0L)
                )
            }
            return MeetingAppState(
                meetingId = meetingId,
                revision = json.optLong("revision", 0L),
                updatedAtMs = json.optLong("updatedAtMs", 0L),
                deviceId = json.strOrNull("deviceId").orEmpty(),
                topic = json.strOrNull("topic"),
                topicMode = json.optString("topicMode", "NONE"),
                topicUpdatedAtMs = json.optLong("topicUpdatedAtMs", 0L),
                baseName = json.strOrNull("baseName"),
                summaryFileId = json.strOrNull("summaryFileId"),
                playback = playback,
                pdfSuggestion = suggestion
            )
        }
    }
}

sealed interface AppDataResult {
    data class Published(val revision: Long) : AppDataResult
    data class Conflict(val meetingId: String, val revision: Long) : AppDataResult
    data class Failed(val message: String) : AppDataResult
}

/**
 * Stan spotkania w `appDataFolder`: jeden mały plik na spotkanie
 * (`szuflada-meeting-<id>.json`), nigdy jeden wspólny plik konta.
 *
 * Konflikt wykrywamy przez ETag/rewizję dokumentu z ostatniego udanego
 * odczytu. Różne pola są łączone; sprzeczny temat albo postęp odsłuchu trafia
 * w całości do `PlaybackEntity.conflictJson`, a UI pokazuje wybór obu propozycji.
 */
class AppDataStore(
    context: Context,
    private val client: DriveClient,
    private val db: SzufladaDatabase,
    private val settings: Settings
) {

    private val appContext = context.applicationContext
    private val registryFile = File(appContext.filesDir, "drive/appdata-index.json")
    private val registryMutex = Mutex()

    data class RemoteDocument(val file: DriveFile, val state: MeetingAppState)

    data class ApplyReport(
        val applied: Int = 0,
        val conflicts: Int = 0,
        val unknown: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val message: String? = null
    )

    // ------------------------------------------------------------- odczyt

    /** Lista dokumentów spotkań; pobiera tylko te, których spotkania są lokalne. */
    suspend fun listMeetingDocuments(): List<DriveFile> {
        val page = client.listAll(
            DriveQuery.build(
                DriveQuery.appData(),
                DriveQuery.notTrashed(),
                "name contains 'szuflada-meeting-'"
            ),
            pageSize = 200,
            maxPages = 20,
            spaces = "appDataFolder"
        )
        // Ten sam dokument mógł powstać dwa razy (np. gdy rejestr wskazywał nieaktualny
        // `fileId`). Bierzemy po jednym na spotkanie — z najwyższą wersją, a przy remisie
        // z późniejszą modyfikacją; inaczej urządzenie czyta starą kopię i uznaje stan za aktualny.
        pl.teczar.szuflada.rec.RecLog.event(
            "state.raw n=" + page.files.size + " " +
                page.files.filter { it.name.contains("25569a7a") }
                    .joinToString(";") { (it.id.take(8) + "@" + (it.version ?: "-") + "@" + (it.modifiedTime ?: "-")) }
        )
        return page.files
            .filter { it.name.startsWith(MEETING_PREFIX) && it.name.endsWith(".json") }
            .groupBy { it.name }
            .mapNotNull { (_, copies) ->
                copies.maxWithOrNull(
                    compareBy<DriveFile> { it.modifiedTime ?: "" }.thenBy { it.version ?: "" }
                )
            }
    }

    suspend fun read(file: DriveFile): MeetingAppState? {
        val text = withContext(Dispatchers.IO) {
            client.openMediaStream(file.id, 0L).use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            }
        }
        return runCatching { MeetingAppState.fromJson(JSONObject(text)) }.getOrNull()
    }

    suspend fun readMeeting(meetingId: String): MeetingAppState? {
        val name = documentName(meetingId)
        val page = client.listFiles(
            DriveQuery.build(
                DriveQuery.appData(),
                DriveQuery.notTrashed(),
                DriveQuery.nameEquals(name)
            ),
            pageSize = 5
        )
        val file = page.files.firstOrNull() ?: return null
        return read(file)
    }

    // ------------------------------------------------------------- zapis

    /**
     * Zapisuje aktualny stan spotkania. Gdy dokument zmienił się zdalnie,
     * najpierw scala pola; konflikt zapisuje do `PlaybackEntity.conflictJson`.
     */
    suspend fun publishSnapshot(meetingId: String): AppDataResult {
        val result = publishSnapshotInner(meetingId)
        pl.teczar.szuflada.rec.RecLog.event(
            "state.push id=" + meetingId.take(8) + " result=" + result::class.simpleName +
                " msg=" + ((result as? AppDataResult.Failed)?.message ?: "")
        )
        return result
    }

    /** Czy zapis wnosi cokolwiek wobec stanu, który już leży na Dysku. */
    private fun sameContent(a: MeetingAppState, b: MeetingAppState): Boolean =
        a.topic == b.topic &&
            a.topicMode == b.topicMode &&
            a.topicUpdatedAtMs == b.topicUpdatedAtMs &&
            a.baseName == b.baseName &&
            a.summaryFileId == b.summaryFileId &&
            a.playback?.positionMs == b.playback?.positionMs &&
            a.playback?.updatedAtMs == b.playback?.updatedAtMs

    private suspend fun publishSnapshotInner(meetingId: String): AppDataResult {
        val meeting = db.meetingDao().byId(meetingId)
            ?: return AppDataResult.Failed("Nie znaleziono spotkania do zapisania stanu.")
        val entry = registryGet(meetingId)
        val local = snapshot(meeting, entry?.revision ?: 0L)
        val name = documentName(meetingId)
        val existing = findDocument(fileId = entry?.fileId, name = name)
        if (existing == null) {
            val created = createDocument(local)
            saveRegistry(meetingId, created.first, created.second, local)
            return AppDataResult.Published(local.revision)
        }
        val remoteState = read(existing) ?: return AppDataResult.Failed(
            "Nie potrafię odczytać stanu spotkania z Dysku. Spróbuj ponownie później."
        )
        // Punkt odniesienia: ostatni stan, który uzgodniliśmy z Dyskiem (odczyt), nie nasz zapis.
        val base = entry?.appliedJson?.let { runCatching { MeetingAppState.fromJson(JSONObject(it)) }.getOrNull() }
        val changedRemotely = entry == null ||
            (existing.etag != null && entry.etag != null && existing.etag != entry.etag) ||
            (existing.version != null && entry.version != null && existing.version != entry.version) ||
            remoteState.revision != entry.revision
        if (!changedRemotely) {
            val written = writeDocument(existing, local, existing.etag)
            if (written != null) {
                // Baseline to stan uzgodniony (odczytany), nie nasz zapis — inaczej po własnej
                // zmianie nie da się już wykryć, że druga strona też zmieniła to samo pole.
                saveRegistry(meetingId, written.first, written.second, base ?: remoteState)
                return AppDataResult.Published(local.revision)
            }
        }
        pl.teczar.szuflada.rec.RecLog.event(
            "state.pub id=" + meetingId.take(8) +
                " fid=" + (existing?.id?.take(8) ?: "-") +
                " ver=" + (existing?.version ?: "-") +
                " mt=" + (existing?.modifiedTime ?: "-") +
                " remoteTopic=" + (remoteState.topic ?: "-").take(24) +
                " localTopic=" + (local.topic ?: "-").take(24) +
                " baseTopic=" + (base?.topic ?: "-").take(24) +
                " localSummary=" + (local.summaryFileId ?: "-").take(8) +
                " remoteSummary=" + (remoteState.summaryFileId ?: "-").take(8) +
                " localTs=" + local.topicUpdatedAtMs +
                " remoteTs=" + remoteState.topicUpdatedAtMs +
                " baseTs=" + (base?.topicUpdatedAtMs ?: -1)
        )
        // Miejscowa zmiana nazwy czeka jeszcze w kolejce → podczas scalania wiemy, że to „nasza”
        // nieuzgodniona edycja, a nie zapis sprzed godziny.
        val localDirtyTopic = runCatching {
            db.operationDao().pendingTopicRenames(meetingId) > 0
        }.getOrDefault(false)
        var merge = merge(base, local, remoteState, localDirtyTopic)
        var remoteNow = remoteState
        var targetDoc: DriveFile = existing
        // Świeży odczyt tuż przed zapisem: między naszym odczytem a zapisem drugie urządzenie mogło
        // dopisać własną zmianę. Zapis „z pamięci” cofał ją bez śladu, a dokument wyglądał na zgodny.
        runCatching { findDocument(existing.id, name) }.getOrNull()?.let { fresh ->
            if ((fresh.version ?: "") != (existing.version ?: "")) {
                val freshState = read(fresh)
                if (freshState != null) {
                    pl.teczar.szuflada.rec.RecLog.event(
                        "state.fresh id=" + meetingId.take(8) + " ver=" + (fresh.version ?: "-") +
                            " topic=" + (freshState.topic ?: "-").take(24)
                    )
                    remoteNow = freshState
                    targetDoc = fresh
                    merge = merge(base, local, freshState, localDirtyTopic)
                }
            }
        }
        if (merge.conflict != null) {
            pl.teczar.szuflada.rec.RecLog.event(
                "state.conflict id=" + meetingId.take(8) + " what=" + merge.conflict.toString().take(160)
            )
            if (merge.conflict.optJSONObject("topic") != null) {
                // Spór, nie „zmiana z drugiej strony”: baner musi pokazać wybór
                // („Użyj tamtej / Zostaw moją”), a nie tylko cofnięcie.
                pl.teczar.szuflada.data.TopicNotices.put(
                    meetingId, local.topic, remoteNow.topic, remoteNow.playback?.deviceId,
                    pl.teczar.szuflada.data.TopicNotices.KIND_CONF
                )
            }
            recordConflict(meetingId, merge.conflict, local, remoteNow)
            return AppDataResult.Conflict(meetingId, remoteNow.revision)
        }
        // Zapis, który nic nie zmienia, tylko podbija wersję — dla drugiego urządzenia wygląda to jak
        // świeża zmiana, a przy nieświeżym obrazie potrafi cofnąć cudze pole. Nie piszemy.
        if (sameContent(merge.state, remoteNow)) {
            pl.teczar.szuflada.rec.RecLog.event(
                "state.noop id=" + meetingId.take(8) + " ver=" + (targetDoc.version ?: "-")
            )
            saveRegistry(meetingId, targetDoc, targetDoc.version ?: remoteNow.revision.toString(), remoteNow)
            return AppDataResult.Published(remoteNow.revision)
        }
        val written = writeDocument(targetDoc, merge.state, targetDoc.etag)
        // Drive nie daje atomowego locka, a `If-Match` bywa ignorowany przy zapisie treści.
        // Jeśli numer wersji nie drgnął, zapis najprawdopodobniej nie dotarł — mówimy o tym wprost,
        // zamiast raportować „Published" po cichu.
        val versionChanged = written != null &&
            (written.first.version ?: "") != (targetDoc.version ?: "")
        if (written != null && !versionChanged) {
            pl.teczar.szuflada.rec.RecLog.event(
                "state.staleWrite id=" + meetingId.take(8) + " ver=" + (written.first.version ?: "-")
            )
            return AppDataResult.Conflict(meetingId, remoteNow.revision)
        }
        pl.teczar.szuflada.rec.RecLog.event(
            "state.write id=" + meetingId.take(8) + " fid=" + (written?.first?.id?.take(8) ?: "NULL") +
                " ver=" + (written?.first?.version ?: "-") + " mt=" + (written?.first?.modifiedTime ?: "-")
        )
        if (written == null) {
            // Ktoś zapisał w międzyczasie — jedno ponowienie z ponownym scaleniem.
            val newer = findDocument(existing.id, name) ?: return AppDataResult.Failed(
                "Stan spotkania zniknął z Dysku w trakcie zapisu. Spróbuj ponownie."
            )
            val newerState = read(newer) ?: return AppDataResult.Failed(
                "Nie potrafię odczytać stanu spotkania z Dysku."
            )
            val second = merge(localAfterConflict(meeting, entry), merge.state, newerState, localDirtyTopic)
            if (second.conflict != null) {
                recordConflict(meetingId, second.conflict, merge.state, newerState)
                return AppDataResult.Conflict(meetingId, newerState.revision)
            }
            val retried = writeDocument(newer, second.state, newer.etag) ?: return AppDataResult.Failed(
                "Nie udało się zapisać stanu spotkania na Dysku. Spróbuj ponownie."
            )
            saveRegistry(meetingId, retried.first, retried.second, base ?: newerState)
            applyState(meeting, second.state)
            return AppDataResult.Published(second.state.revision)
        }
        saveRegistry(meetingId, written.first, written.second, base ?: remoteNow)
        applyState(meeting, merge.state)
        return AppDataResult.Published(merge.state.revision)
    }

    /** Wczytuje zdalne stany i scala je z lokalną bazą. */
    suspend fun applyToLocal(): ApplyReport {
        val meetings = db.meetingDao().observeAll().first()
        if (meetings.isEmpty()) return ApplyReport()
        val byId = meetings.associateBy { it.id }
        val documents = listMeetingDocuments()
        var applied = 0
        var conflicts = 0
        var unknown = 0
        var skipped = 0
        var failed = 0
        for (file in documents) {
            val meetingId = meetingIdFromName(file.name) ?: continue
            val meeting = byId[meetingId]
            if (meeting == null) {
                pl.teczar.szuflada.rec.RecLog.event(
                    "state.doc.unknown mid=" + meetingId.take(8) + " ver=" + file.version + " mt=" + file.modifiedTime
                )
                unknown++
                continue
            }
            val remote = try {
                read(file)
            } catch (_: DriveException) {
                failed++
                continue
            }
            if (remote == null) {
                skipped++
                continue
            }
            pl.teczar.szuflada.rec.RecLog.event(
                "state.doc fid=" + file.id.take(8) + " ver=" + (file.version ?: "-") +
                    " mt=" + (file.modifiedTime ?: "-") + " rev=" + remote.revision +
                    " topic=" + (remote.topic ?: "-").take(20) + " " +
                    "localTopic=" + (meeting.topic ?: "-").take(20)
            )
            pl.teczar.szuflada.rec.RecLog.event(
                "state.doc mid=" + meetingId.take(8) + " ver=" + file.version + " mt=" + file.modifiedTime +
                    " remotePos=" + (remote.playback?.positionMs ?: -1) +
                    " remoteUpd=" + (remote.playback?.updatedAtMs ?: -1)
            )
            val entry = registryGet(meetingId)
            val local = snapshot(meeting, remote.revision)
            val base = entry?.appliedJson?.let {
                runCatching { MeetingAppState.fromJson(JSONObject(it)) }.getOrNull()
            }
            val localDirtyTopic = runCatching {
                db.operationDao().pendingTopicRenames(meetingId) > 0
            }.getOrDefault(false)
            val merge = merge(base, local, remote, localDirtyTopic)
            val topicConflict = merge.conflict?.optJSONObject("topic") != null
            // Spór o nazwę zostawia OBIE wartości: do bazy wchodzi miejscowa, a zdalna czeka na
            // decyzję człowieka. Wcześniej `merge.state` wpisywał zdalną od razu, więc miejscowa
            // nazwa ginęła, mimo że log pokazywał konflikt.
            val appliedState = if (topicConflict) {
                merge.state.copy(topic = local.topic, topicMode = local.topicMode, baseName = local.baseName)
            } else {
                merge.state
            }
            if (merge.conflict != null) {
                recordConflict(meetingId, merge.conflict, local, remote)
                if (topicConflict) {
                    pl.teczar.szuflada.data.TopicNotices.put(
                        meetingId, local.topic, remote.topic, remote.playback?.deviceId,
                        pl.teczar.szuflada.data.TopicNotices.KIND_CONF
                    )
                }
                conflicts++
            } else {
                // Zmiana przyszła tylko z Dysku: miejscowa nazwa została zastąpiona — mówimy o tym.
                if (!local.topic.isNullOrBlank() && !appliedState.topic.isNullOrBlank() &&
                    local.topic != appliedState.topic
                ) {
                    pl.teczar.szuflada.data.TopicNotices.put(
                        meetingId, local.topic, appliedState.topic, appliedState.playback?.deviceId,
                        pl.teczar.szuflada.data.TopicNotices.KIND_SEQ
                    )
                }
                applied++
            }
            applyState(meeting, appliedState)
            // Przy sporze o nazwę NIE ruszamy punktu odniesienia: inaczej następna wysyłka
            // uzna miejscową nazwę za „już uzgodnioną" i nadpisze cudzą bez pytania.
            if (!topicConflict) {
                saveRegistry(meetingId, file, file.version ?: remote.revision.toString(), appliedState)
            }
        }
        pl.teczar.szuflada.rec.RecLog.event(
            "state.pull docs=" + documents.size + " applied=" + applied + " skipped=" + skipped +
                " unknown=" + unknown + " failed=" + failed + " conflicts=" + conflicts
        )
        return ApplyReport(applied, conflicts, unknown, skipped, failed)
    }

    /**
     * Rozstrzygnięcie konfliktu przez użytkownika: `useLocal` wybiera miejscową
     * propozycję, w przeciwnym razie zdalną. Po zapisie konflikt jest czyszczony
     * i nowy stan trafia do `appDataFolder`.
     */
    suspend fun resolveConflict(meetingId: String, useLocal: Boolean): Boolean {
        val playback = db.playbackDao().get(meetingId) ?: return false
        val json = playback.conflictJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
        val meeting = db.meetingDao().byId(meetingId) ?: return false
        val topicBlock = json.optJSONObject("topic")
        if (topicBlock != null) {
            val chosen = if (useLocal) topicBlock.strOrNull("local") else topicBlock.strOrNull("remote")
            val mode = if (useLocal) {
                topicBlock.strOrNull("localMode") ?: meeting.topicMode
            } else {
                topicBlock.strOrNull("remoteMode") ?: meeting.topicMode
            }
            val base = if (useLocal) topicBlock.strOrNull("localBase") else topicBlock.strOrNull("remoteBase")
            db.meetingDao().setTopic(
                meetingId,
                chosen,
                mode,
                base ?: DriveNames.baseNameFor(meeting.copy(topic = chosen, topicMode = mode)),
                System.currentTimeMillis()
            )
        }
        val playbackBlock = json.optJSONObject("playback")
        if (playbackBlock != null) {
            val chosen = if (useLocal) playbackBlock.optJSONObject("local") else playbackBlock.optJSONObject("remote")
            if (chosen != null) {
                db.playbackDao().upsert(
                    playback.copy(
                        positionMs = chosen.optLong("positionMs", playback.positionMs),
                        updatedAtMs = chosen.optLong("updatedAtMs", playback.updatedAtMs),
                        revision = playback.revision + 1,
                        syncedRevision = playback.revision + 1,
                        conflictJson = null
                    )
                )
            }
        } else {
            db.playbackDao().upsert(playback.copy(conflictJson = null))
        }
        if (useLocal) {
            // Po decyzji człowieka dokument nie może już „wygrać”: bazą staje się stan zdalny,
            // więc scalanie widzi wyłącznie naszą zmianę i zapis przechodzi.
            val entry = registryGet(meetingId)
            val doc = findDocument(entry?.fileId, documentName(meetingId))
            val remoteState = doc?.let { runCatching { read(it) }.getOrNull() }
            if (doc != null && remoteState != null) {
                saveRegistry(meetingId, doc, doc.version ?: remoteState.revision.toString(), remoteState)
                pl.teczar.szuflada.rec.RecLog.event(
                    "state.resolve.base id=" + meetingId.take(8) + " ver=" + (doc.version ?: "-")
                )
            }
        }
        publishSnapshot(meetingId)
        return true
    }

    // ------------------------------------------------------------- dokument

    private suspend fun findDocument(fileId: String?, name: String): DriveFile? {
        // Rejestr mógł wskazywać starszą kopię dokumentu (po wcześniejszych błędach zapisu jest ich
        // kilka). Wtedy urządzenie czytało stan sprzed zmiany z drugiego urządzenia i cofało ją
        // własnym zapisem. Bierzemy najnowszą kopię spośród „tej z rejestru” i wszystkich o tej nazwie.
        val byId = if (!fileId.isNullOrBlank()) {
            try {
                client.getFile(fileId).takeIf { !it.trashed }
            } catch (_: DriveException.NotFound) {
                null
            }
        } else {
            null
        }
        // To samo `spaces`, co przy liście dokumentów. Bez tego szukanie po nazwie nie
        // widziało istniejącego dokumentu i każde ustawienie tematu tworzyło nową kopię
        // stanu — potem jedna kopia miała nową pozycję, a druga (czytana) starą.
        val page = client.listFiles(
            DriveQuery.build(DriveQuery.appData(), DriveQuery.notTrashed(), DriveQuery.nameEquals(name)),
            pageSize = 5,
            spaces = "appDataFolder"
        )
        // `version` jest napisem, a `modifiedTime` ISO — sortujemy po czasie, wersja jako remis.
        val sorted = page.files
            .sortedWith(compareByDescending<DriveFile> { it.modifiedTime ?: "" }.thenByDescending { it.version ?: "" })
        val newest = sorted.firstOrNull()
        if (byId != null && newest != null && newest.id != byId.id) {
            pl.teczar.szuflada.rec.RecLog.event(
                "state.newer id=" + newest.id.take(8) + " ver=" + (newest.version ?: "-") +
                    " zamiast=" + byId.id.take(8) + "@" + (byId.version ?: "-")
            )
            return newest
        }
        if (byId != null) return byId
        // Duplikaty tej samej nazwy zostały po wcześniejszym błędzie zapisu. Czytamy najnowszą
        // kopię, a stare odsyłamy do kosza — inaczej przy każdym odczycie wracały jako „nowszy” stan.
        sorted.drop(1).forEach { stale ->
            runCatching { client.trashFile(stale.id) }
            pl.teczar.szuflada.rec.RecLog.event("state.dedupe trashed=" + stale.id.take(8) + " mt=" + stale.modifiedTime)
        }
        return sorted.firstOrNull()
    }

    private suspend fun createDocument(state: MeetingAppState): Pair<DriveFile, String?> {
        val metadata = JSONObject()
            .put("name", documentName(state.meetingId))
            .put("parents", JSONArray().put("appDataFolder"))
            .put("mimeType", DriveMime.JSON)
        val file = client.createFileWithContent(
            metadata,
            DriveMime.JSON,
            state.toJson().toString().toByteArray(Charsets.UTF_8)
        )
        return file to file.version
    }

    private suspend fun writeDocument(
        file: DriveFile,
        state: MeetingAppState,
        etag: String?
    ): Pair<DriveFile, String?>? = try {
        val updated = client.updateContent(
            file.id,
            state.toJson().toString(),
            ifMatchEtag = etag,
            fields = "id,name,version,modifiedTime,size,trashed"
        )
        // Potwierdzenie zapisu: ponowny odczyt metadanych.
        val verified = client.getFile(updated.id, "id,name,version,size,trashed")
        if (verified.trashed) null else verified to verified.version
    } catch (_: DriveException.Conflict) {
        null
    }

    private fun documentName(meetingId: String): String = "$MEETING_PREFIX$meetingId.json"

    private fun meetingIdFromName(name: String): String? {
        if (!name.startsWith(MEETING_PREFIX) || !name.endsWith(".json")) return null
        val id = name.removePrefix(MEETING_PREFIX).removeSuffix(".json")
        return id.takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------- scalanie

    private data class MergeResult(val state: MeetingAppState, val conflict: JSONObject?)

    private data class Merge3<T>(val value: T, val conflict: Boolean)

    private fun merge(
        base: MeetingAppState?,
        local: MeetingAppState,
        remote: MeetingAppState,
        localDirty: Boolean = false
    ): MergeResult {
        val conflicts = JSONObject()
        // Pusty temat to brak zdania, nie druga wersja nazwy. Dokument zapisany przed
        // nadaniem tematu ma `topic = null`; bez tej reguły każde późniejsze nadanie
        // tematu kończyło się konfliktem, a przy okazji blokowało zapis pozycji odsłuchu.
        val localHasTopic = !local.topic.isNullOrBlank()
        val remoteHasTopic = !remote.topic.isNullOrBlank()
        // Czas zmiany tematu rozstrzyga spór, zanim ktokolwiek zobaczy okno. Punkt odniesienia
        // bywa zanieczyszczony (rejestr zapisany po miejscowej zmianie), więc porównywanie
        // „kto zmienił względem bazy" pozwalało starszej zmianie nadpisać nowszą.
        // Różnica mniejsza niż 2 s to remis — zegary urządzeń bywają rozjechane.
        val topicMerge = when (
            TopicMergeRule.decideWithBase(
                base?.topic,
                local.topic, local.topicUpdatedAtMs,
                remote.topic, remote.topicUpdatedAtMs,
                localDirty = localDirty,
                baseUpdatedAtMs = base?.topicUpdatedAtMs ?: 0L
            )
        ) {
            TopicMergeRule.Pick.REMOTE -> Merge3(remote.topic to remote.topicMode, false)
            TopicMergeRule.Pick.LOCAL -> Merge3(local.topic to local.topicMode, false)
            // Remis albo rozjechane zegary: nie zgadujemy, pytamy człowieka.
            TopicMergeRule.Pick.ASK -> Merge3(local.topic to local.topicMode, true)
        }
        val topic = topicMerge.value?.first
        val topicMode = topicMerge.value?.second ?: local.topicMode
        val baseName = when {
            topicMerge.conflict -> remote.baseName
            local.topic == base?.topic && local.topicMode == base?.topicMode -> remote.baseName
            remote.topic == base?.topic && remote.topicMode == base?.topicMode -> local.baseName
            else -> topic?.let { DriveNames.sanitizeTopic(it) }?.let { local.baseName }
        }
        // Nazwa bazowa musi zgadzać się z tematem: dokument stanu bywa starszy niż import,
        // który odczytał nazwę z pliku na Dysku (import.renamed) — nie cofamy jej przy scaleniu.
        val reconciledBase = if (topicMerge.conflict) {
            baseName
        } else {
            BaseNameMerge.reconcile(baseName, topic, listOf(local.baseName, remote.baseName))
        }
        if (topicMerge.conflict) {
            conflicts.put(
                "topic",
                JSONObject()
                    .put("local", local.topic ?: JSONObject.NULL)
                    .put("remote", remote.topic ?: JSONObject.NULL)
                    .put("localMode", local.topicMode)
                    .put("remoteMode", remote.topicMode)
                    .put("localBase", local.baseName ?: JSONObject.NULL)
                    .put("remoteBase", remote.baseName ?: JSONObject.NULL)
                    .put("localUpdatedAtMs", local.topicUpdatedAtMs)
                    .put("remoteUpdatedAtMs", remote.topicUpdatedAtMs)
            )
        }
        val summaryMerge = mergeValue(base?.summaryFileId, local.summaryFileId, remote.summaryFileId)
        val playbackMerge = mergePlayback(base?.playback, local.playback, remote.playback)
        if (playbackMerge.conflict) {
            conflicts.put(
                "playback",
                JSONObject()
                    .put("local", playbackMerge.localJson)
                    .put("remote", playbackMerge.remoteJson)
            )
        }
        val pdf = mergePdf(base?.pdfSuggestion, local.pdfSuggestion, remote.pdfSuggestion)
        val now = System.currentTimeMillis()
        val merged = MeetingAppState(
            meetingId = local.meetingId,
            revision = maxOf(local.revision, remote.revision) + 1,
            updatedAtMs = now,
            deviceId = settings.deviceId,
            topic = topic,
            topicMode = topicMode,
            topicUpdatedAtMs = maxOf(local.topicUpdatedAtMs, remote.topicUpdatedAtMs),
            baseName = reconciledBase,
            summaryFileId = summaryMerge.value,
            playback = playbackMerge.value,
            pdfSuggestion = pdf
        )
        return MergeResult(
            merged,
            if (conflicts.length() > 0) {
                conflicts.put("schema", 1).put("detectedAtMs", now)
            } else {
                null
            }
        )
    }

    private fun <T> mergeValue(base: T?, local: T?, remote: T?): Merge3<T?> = when {
        local == remote -> Merge3(local, false)
        local == base -> Merge3(remote, false)
        remote == base -> Merge3(local, false)
        else -> Merge3(remote, true)
    }

    private data class PlaybackMerge(
        val value: AppPlayback?,
        val conflict: Boolean,
        val localJson: JSONObject,
        val remoteJson: JSONObject
    )

    private fun mergePlayback(base: AppPlayback?, local: AppPlayback?, remote: AppPlayback?): PlaybackMerge {
        fun json(value: AppPlayback?) = JSONObject()
            .put("positionMs", value?.positionMs ?: 0L)
            .put("updatedAtMs", value?.updatedAtMs ?: 0L)
            .put("deviceId", value?.deviceId ?: "")
            .put("revision", value?.revision ?: 0L)
        pl.teczar.szuflada.rec.RecLog.event(
            "state.pb local=${local?.positionMs} remote=${remote?.positionMs} " +
                "localUpd=${local?.updatedAtMs} remoteUpd=${remote?.updatedAtMs}"
        )
        val localJson = json(local)
        val remoteJson = json(remote)
        if (local == null || remote == null) {
            val chosen = local ?: remote
            return PlaybackMerge(chosen, false, localJson, remoteJson)
        }
        if (local.positionMs == remote.positionMs) {
            return PlaybackMerge(
                local.copy(updatedAtMs = maxOf(local.updatedAtMs, remote.updatedAtMs)),
                false,
                localJson,
                remoteJson
            )
        }
        if (Math.abs(local.positionMs - remote.positionMs) <= PLAYBACK_TOLERANCE_MS) {
            return PlaybackMerge(
                if (local.updatedAtMs >= remote.updatedAtMs) local else remote,
                false,
                localJson,
                remoteJson
            )
        }
        // Pozycja odsłuchu nie jest treścią — zawsze wygrywa nowszy zapis. Okno
        // „wybierz pozycję” przy dwóch urządzeniach tylko blokowało synchronizację,
        // bo punkt odniesienia bywał nieaktualny i spór wracał przy każdym otwarciu.
        return PlaybackMerge(
            if (local.updatedAtMs >= remote.updatedAtMs) local else remote,
            false,
            localJson,
            remoteJson
        )
    }

    private fun mergePdf(
        base: AppPdfSuggestion?,
        local: AppPdfSuggestion?,
        remote: AppPdfSuggestion?
    ): AppPdfSuggestion? {
        if (local == null) return remote
        if (remote == null) return local
        if (local == remote) return local
        if (local == base) return remote
        if (remote == base) return local
        if (local.pdfFileId == remote.pdfFileId) {
            // Ta sama propozycja, dwie decyzje: wygrywa wcześniejsza (pierwsza odpowiedź użytkownika).
            return if (local.decidedAt <= remote.decidedAt) local else remote
        }
        return if (local.decidedAt >= remote.decidedAt) local else remote
    }

    // ------------------------------------------------------------- baza

    /** Buduje stan dokumentu z lokalnych tabel. */
    private suspend fun snapshot(meeting: MeetingEntity, baseRevision: Long): MeetingAppState {
        val playback = db.playbackDao().get(meeting.id)
        val suggestion = db.pdfSuggestionDao().forMeeting(meeting.id).firstOrNull()
        val now = System.currentTimeMillis()
        return MeetingAppState(
            meetingId = meeting.id,
            revision = baseRevision + 1,
            updatedAtMs = now,
            deviceId = settings.deviceId,
            topic = meeting.topic,
            topicMode = meeting.topicMode,
            topicUpdatedAtMs = if (meeting.topic != null) meeting.updatedAt else 0L,
            baseName = meeting.baseName,
            // Do dokumentu stanu trafia wyłącznie wskaźnik, który naprawdę istnieje w folderze:
            // wiersz SUMMARY po skasowaniu pliku (absent) publikujemy jako null, a nie martwe id.
            summaryFileId = summaryFileIdFor(meeting),
            playback = playback?.let {
                AppPlayback(it.positionMs, it.updatedAtMs, it.deviceId, it.revision)
            },
            pdfSuggestion = suggestion?.let {
                AppPdfSuggestion(it.pdfFileId, it.proposedTopic, it.decision, it.decidedAt)
            }
        )
    }

    private suspend fun summaryFileIdFor(meeting: MeetingEntity): String? {
        val row = db.fileDao().one(meeting.id, FileRole.SUMMARY.name) ?: return meeting.summaryFileId
        if (row.absent) return null
        return row.driveFileId
    }

    private fun localAfterConflict(meeting: MeetingEntity, entry: RegistryEntry?): MeetingAppState =
        MeetingAppState(
            meetingId = meeting.id,
            revision = entry?.revision ?: 0L,
            updatedAtMs = meeting.updatedAt,
            deviceId = settings.deviceId,
            topic = meeting.topic,
            topicMode = meeting.topicMode,
            topicUpdatedAtMs = meeting.updatedAt,
            baseName = meeting.baseName,
            summaryFileId = meeting.summaryFileId,
            playback = null,
            pdfSuggestion = null
        )

    private suspend fun applyState(meeting: MeetingEntity, state: MeetingAppState) {
        val now = System.currentTimeMillis()
        val sameTopic = meeting.topic == state.topic && meeting.topicMode == state.topicMode
        // Przy tym samym temacie nazwa bazowa z dokumentu bywa starsza niż ta odczytana
        // z nazwy pliku na Dysku (import.renamed) — wtedy zostawiamy miejscową.
        val newBase = if (sameTopic) (meeting.baseName ?: state.baseName) else state.baseName
        if (meeting.topic != state.topic || meeting.topicMode != state.topicMode ||
            meeting.baseName != newBase
        ) {
            // Zdalna nazwa nadpisuje miejscową — zostawiamy ślad, żeby użytkownik mógł ją cofnąć.
            pl.teczar.szuflada.data.TopicNotices.put(
                meeting.id, meeting.topic, state.topic, state.playback?.deviceId
            )
            db.meetingDao().setTopic(meeting.id, state.topic, state.topicMode, newBase, now)
        }
        if (state.summaryFileId != null && state.summaryFileId != meeting.summaryFileId) {
            // Nie wskrzeszamy wskaźnika pliku, którego już nie ma w folderze (absent).
            val summaryRow = db.fileDao().one(meeting.id, FileRole.SUMMARY.name)
            if (summaryRow?.absent != true) db.meetingDao().setSummaryFileId(meeting.id, state.summaryFileId)
        }
        state.playback?.let { remote ->
            val local = db.playbackDao().get(meeting.id)
            if (local == null) {
                db.playbackDao().upsert(
                    PlaybackEntity(
                        meetingId = meeting.id,
                        positionMs = remote.positionMs,
                        updatedAtMs = remote.updatedAtMs,
                        deviceId = settings.deviceId,
                        revision = remote.revision,
                        syncedRevision = remote.revision,
                        conflictJson = null,
                        remotePositionMs = remote.positionMs,
                        remoteUpdatedAtMs = remote.updatedAtMs,
                        remoteDeviceId = remote.deviceId
                    )
                )
            } else {
                // Pozycja odsłuchu jest zawsze brana z Dysku (nowszy zapis), więc zaległy wpis
                // konfliktu nie może blokować importu — inaczej urządzenie zostaje na 00:00
                // mimo świeżego stanu. Konflikt TEMATU zostaje, bo to jedyny nośnik wyboru
                // dla przycisków „Użyj tamtej / Zostaw moją”.
                val keepTopicConflict = local.conflictJson?.contains("\"topic\"") == true
                db.playbackDao().upsert(
                    local.copy(
                        positionMs = remote.positionMs,
                        updatedAtMs = remote.updatedAtMs,
                        conflictJson = if (keepTopicConflict) local.conflictJson else null,
                        revision = remote.revision,
                        syncedRevision = remote.revision,
                        remotePositionMs = remote.positionMs,
                        remoteUpdatedAtMs = remote.updatedAtMs,
                        remoteDeviceId = remote.deviceId
                    )
                )
            }
        }
        state.pdfSuggestion?.let { remote ->
            val existing = db.pdfSuggestionDao().get(meeting.id, remote.pdfFileId)
            if (existing == null) {
                db.pdfSuggestionDao().upsert(
                    pl.teczar.szuflada.data.PdfSuggestionEntity(
                        meetingId = meeting.id,
                        pdfFileId = remote.pdfFileId,
                        proposedTopic = remote.proposedTopic,
                        decision = remote.decision,
                        decidedAt = remote.decidedAt
                    )
                )
            } else if (existing.decision != remote.decision && existing.decidedAt <= remote.decidedAt) {
                db.pdfSuggestionDao().upsert(
                    existing.copy(
                        proposedTopic = remote.proposedTopic,
                        decision = remote.decision,
                        decidedAt = remote.decidedAt
                    )
                )
            }
        }
    }

    private suspend fun recordConflict(
        meetingId: String,
        conflict: JSONObject,
        local: MeetingAppState,
        remote: MeetingAppState
    ) {
        val existing = db.playbackDao().get(meetingId)
        val base = existing ?: PlaybackEntity(
            meetingId = meetingId,
            positionMs = local.playback?.positionMs ?: 0L,
            updatedAtMs = local.playback?.updatedAtMs ?: 0L,
            deviceId = settings.deviceId,
            revision = 0L,
            syncedRevision = 0L,
            conflictJson = null,
            remotePositionMs = null,
            remoteUpdatedAtMs = null,
            remoteDeviceId = null
        )
        db.playbackDao().upsert(
            base.copy(
                conflictJson = conflict.toString(),
                remotePositionMs = remote.playback?.positionMs ?: base.remotePositionMs,
                remoteUpdatedAtMs = remote.playback?.updatedAtMs ?: base.remoteUpdatedAtMs,
                remoteDeviceId = remote.playback?.deviceId ?: base.remoteDeviceId
            )
        )
    }

    // ------------------------------------------------------------- rejestr

    private data class RegistryEntry(
        val fileId: String,
        val etag: String?,
        val version: String?,
        val revision: Long,
        val appliedJson: String
    )

    private suspend fun registryGet(meetingId: String): RegistryEntry? = registryMutex.withLock {
        readRegistry()[meetingId]
    }

    private suspend fun saveRegistry(
        meetingId: String,
        file: DriveFile,
        version: String?,
        state: MeetingAppState
    ) {
        registryMutex.withLock {
            val entries = readRegistry().toMutableMap()
            entries[meetingId] = RegistryEntry(
                fileId = file.id,
                etag = file.etag,
                version = version,
                revision = state.revision,
                appliedJson = state.toJson().toString()
            )
            writeRegistry(entries)
        }
    }

    private fun readRegistry(): Map<String, RegistryEntry> {
        if (!registryFile.isFile) return emptyMap()
        return runCatching {
            val root = JSONObject(registryFile.readText())
            if (root.optInt("schema", 0) != 1) return emptyMap()
            val entries = root.optJSONObject("entries") ?: return emptyMap()
            val out = HashMap<String, RegistryEntry>()
            for (key in entries.keys()) {
                val item = entries.optJSONObject(key) ?: continue
                out[key] = RegistryEntry(
                    fileId = item.optString("fileId"),
                    etag = item.strOrNull("etag"),
                    version = item.strOrNull("version"),
                    revision = item.optLong("revision", 0L),
                    appliedJson = item.optString("appliedJson")
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun writeRegistry(entries: Map<String, RegistryEntry>) {
        val root = JSONObject().put("schema", 1)
        val objectEntries = JSONObject()
        for ((key, value) in entries) {
            objectEntries.put(
                key,
                JSONObject()
                    .put("fileId", value.fileId)
                    .put("etag", value.etag ?: JSONObject.NULL)
                    .put("version", value.version ?: JSONObject.NULL)
                    .put("revision", value.revision)
                    .put("appliedJson", value.appliedJson)
            )
        }
        root.put("entries", objectEntries)
        registryFile.parentFile?.mkdirs()
        val temp = File(registryFile.parentFile, registryFile.name + ".tmp")
        temp.writeText(root.toString())
        if (!temp.renameTo(registryFile)) {
            registryFile.writeText(root.toString())
            temp.delete()
        }
    }

    companion object {
        private const val MEETING_PREFIX = "szuflada-meeting-"
        private const val PLAYBACK_TOLERANCE_MS = 2_000L
        /** Poniżej tej różnicy czasów zmiany tematu uznajemy, że nie da się orzec starszeństwa. */
        private const val TOPIC_CLOCK_TOLERANCE_MS = 2_000L
    }
}
