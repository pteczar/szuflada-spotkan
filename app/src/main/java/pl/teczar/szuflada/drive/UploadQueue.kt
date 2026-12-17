package pl.teczar.szuflada.drive

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.MeetingKind
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.OperationEntity
import pl.teczar.szuflada.data.Settings
import pl.teczar.szuflada.data.SzufladaDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/** Elementy lokalne, których nie wolno sprzątać w trakcie pracy z plikiem. */
interface LocalCopyGuard {
    fun isPinned(driveFileId: String): Boolean
    fun isReading(meetingId: String): Boolean
}

/** Typy operacji zdalnych zapisane w `OperationEntity.type`. */
object OperationType {
    const val UPLOAD_AUDIO = "UPLOAD_AUDIO"
    const val UPLOAD_SUMMARY = "UPLOAD_SUMMARY"
    const val UPLOAD_PDF = "UPLOAD_PDF"
    const val UPLOAD_TXT = "UPLOAD_TXT"
    const val LINK_TXT = "LINK_TXT"
    const val MOVE_FILE = "MOVE_FILE"
    const val APPLY_TOPIC = "APPLY_TOPIC"
    const val SYNC_PLAYBACK = "SYNC_PLAYBACK"
}

/** Etapy operacji zgodne z kontraktem (`OperationEntity.stage`). */
object OperationStage {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val VERIFYING = "VERIFYING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

/**
 * Trwała kolejka operacji Dysku.
 *
 * Każda wysyłka jest idempotentna: identyfikator pliku pochodzi z
 * `files.generateIds` i jest zapisany lokalnie **przed** pierwszym żądaniem,
 * więc ponowienie po restarcie trafia w ten sam obiekt. Po wysyłce odczytujemy
 * metadane (rodzic, kosz, rozmiar, wersja) i ponownie liczymy SHA-256
 * strumienia z Dysku; dopiero zgodność pozwala usunąć roboczą kopię audio.
 */
class UploadQueue(
    context: Context,
    private val db: SzufladaDatabase,
    private val settings: Settings,
    private val client: DriveClient,
    private val scanner: LibraryScanner,
    private val appData: AppDataStore,
    private val guard: LocalCopyGuard
) {

    private val appContext = context.applicationContext

    val pendingCount: Flow<Int> = db.operationDao().observePendingCount()

    data class ProcessReport(
        val done: Int = 0,
        val failed: Int = 0,
        val deferred: Int = 0,
        val skipped: Int = 0,
        val needsReconnect: Boolean = false,
        val message: String? = null
    )

    /** Dodaje operację, o ile identyczna nie czeka już w kolejce. */
    suspend fun enqueue(
        meetingId: String?,
        type: String,
        payload: JSONObject,
        dedupe: Boolean = true
    ): String {
        val now = System.currentTimeMillis()
        if (dedupe && meetingId != null) {
            // FAILED też się liczy: wcześniej nieudane zlecenia nie były „widziane" przez deduplikację,
            // więc każde odświeżenie dokładało nowy wiersz obok starego i kolejka rosła w nieskończoność.
            val waiting = db.operationDao().pending().firstOrNull {
                it.meetingId == meetingId && it.type == type && it.stage != OperationStage.DONE
            }
            if (waiting != null) {
                if (type == OperationType.APPLY_TOPIC || type == OperationType.SYNC_PLAYBACK) {
                    // Nowszy plan zastępuje poprzedni, ale zachowuje operationId.
                    db.operationDao().upsert(
                        waiting.copy(
                            payloadJson = payload.toString(),
                            stage = OperationStage.PENDING,
                            attempts = 0,
                            nextAttemptAtMs = now,
                            lastError = null,
                            updatedAt = now
                        )
                    )
                }
                return waiting.operationId
            }
        }
        val id = UUID.randomUUID().toString()
        db.operationDao().upsert(
            OperationEntity(
                operationId = id,
                meetingId = meetingId,
                type = type,
                payloadJson = payload.toString(),
                stage = OperationStage.PENDING,
                attempts = 0,
                nextAttemptAtMs = now,
                lastError = null,
                createdAt = now,
                updatedAt = now
            )
        )
        return id
    }

    // ------------------------------------------------------------- zlecenia

    suspend fun enqueueAudioUpload(
        meetingId: String,
        localPath: String,
        displayName: String? = null,
        sha256: String? = null
    ): String {
        val meeting = db.meetingDao().byId(meetingId)
        val payload = uploadPayload(
            accountId = settings.accountId,
            meetingId = meetingId,
            role = FileRole.AUDIO.name,
            localPath = localPath,
            displayName = displayName ?: meeting?.let {
                DriveNames.fileName(DriveNames.baseNameFor(it), FileRole.AUDIO.name)
            } ?: "nagranie.m4a",
            mimeType = DriveMime.M4A,
            parentFolderId = meeting?.dayFolderId,
            sha256 = sha256
        )
        return enqueue(meetingId, OperationType.UPLOAD_AUDIO, payload)
    }

    suspend fun enqueueSummaryUpload(meetingId: String, localPath: String): String {
        val meeting = db.meetingDao().byId(meetingId)
        val payload = uploadPayload(
            accountId = settings.accountId,
            meetingId = meetingId,
            role = FileRole.SUMMARY.name,
            localPath = localPath,
            displayName = meeting?.let {
                DriveNames.fileName(DriveNames.baseNameFor(it), FileRole.SUMMARY.name)
            } ?: "podsumowanie.podsumowanie.md",
            mimeType = DriveMime.MARKDOWN,
            parentFolderId = meeting?.dayFolderId,
            sha256 = null
        )
        return enqueue(meetingId, OperationType.UPLOAD_SUMMARY, payload)
    }

    suspend fun enqueuePdfUpload(
        meetingId: String,
        localPath: String,
        displayName: String? = null
    ): String {
        val meeting = db.meetingDao().byId(meetingId)
        val payload = uploadPayload(
            accountId = settings.accountId,
            meetingId = meetingId,
            role = FileRole.PDF.name,
            localPath = localPath,
            displayName = displayName ?: meeting?.let {
                DriveNames.fileName(DriveNames.baseNameFor(it), FileRole.PDF.name)
            } ?: "notatka.pdf",
            mimeType = DriveMime.PDF,
            parentFolderId = meeting?.dayFolderId,
            sha256 = null
        )
        return enqueue(meetingId, OperationType.UPLOAD_PDF, payload)
    }

    /**
     * Wgranie TXT udostępnionego z innej aplikacji (A10). Plik nie ma jeszcze ID na Dysku,
     * więc trafia do folderu dnia jako nowy obiekt. `newFileId` wymusza świeże ID przy
     * zamianie transkryptu — bez tego wysyłka nadpisałaby treść poprzedniego TXT-a.
     */
    suspend fun enqueueTxtUpload(
        meetingId: String,
        localPath: String,
        displayName: String,
        nameMode: String,
        newFileId: Boolean
    ): String {
        val meeting = db.meetingDao().byId(meetingId)
        val payload = uploadPayload(
            accountId = settings.accountId,
            meetingId = meetingId,
            role = FileRole.TXT.name,
            localPath = localPath,
            displayName = displayName,
            mimeType = DriveMime.TXT,
            parentFolderId = meeting?.dayFolderId,
            sha256 = null
        )
            .put("nameMode", nameMode)
            .put("newFile", newFileId)
        return enqueue(meetingId, OperationType.UPLOAD_TXT, payload)
    }

    suspend fun enqueueLinkTxt(
        meetingId: String,
        driveFileId: String,
        displayName: String? = null,
        moveFromParentId: String? = null
    ): String {
        val payload = JSONObject()
            .put("accountId", settings.accountId ?: JSONObject.NULL)
            .put("meetingId", meetingId)
            .put("role", FileRole.TXT.name)
            .put("driveFileId", driveFileId)
            .put("displayName", displayName ?: JSONObject.NULL)
            .put("moveFromParentId", moveFromParentId ?: JSONObject.NULL)
            .put("nameMode", NameMode.CURRENT.name)
        return enqueue(meetingId, OperationType.LINK_TXT, payload)
    }

    /** Ręczne połączenie pliku z Dysku bez przenoszenia (F09). */
    suspend fun enqueueLinkFile(
        meetingId: String,
        role: String,
        driveFileId: String,
        displayName: String? = null,
        moveFromParentId: String? = null
    ): String {
        val payload = JSONObject()
            .put("accountId", settings.accountId ?: JSONObject.NULL)
            .put("meetingId", meetingId)
            .put("role", role)
            .put("driveFileId", driveFileId)
            .put("displayName", displayName ?: JSONObject.NULL)
            .put("moveFromParentId", moveFromParentId ?: JSONObject.NULL)
            .put("nameMode", NameMode.CURRENT.name)
        return enqueue(meetingId, OperationType.LINK_TXT, payload)
    }

    suspend fun enqueueMove(
        meetingId: String,
        role: String,
        driveFileId: String,
        targetFolderId: String,
        newName: String?,
        nameMode: String
    ): String {
        val payload = JSONObject()
            .put("accountId", settings.accountId ?: JSONObject.NULL)
            .put("meetingId", meetingId)
            .put("role", role)
            .put("driveFileId", driveFileId)
            .put("targetFolderId", targetFolderId)
            .put("newName", newName ?: JSONObject.NULL)
            .put("nameMode", nameMode)
        return enqueue(meetingId, OperationType.MOVE_FILE, payload)
    }

    suspend fun enqueueApplyTopic(meetingId: String, baseName: String, plan: JSONArray): String {
        pl.teczar.szuflada.rec.RecLog.event(
            "topic.enqueue id=" + meetingId.take(8) + " plan=" + plan.length()
        )
        val payload = JSONObject()
            .put("accountId", settings.accountId ?: JSONObject.NULL)
            .put("meetingId", meetingId)
            .put("baseName", baseName)
            .put("plan", plan)
            .put("startedAtMs", System.currentTimeMillis())
        return enqueue(meetingId, OperationType.APPLY_TOPIC, payload)
    }

    suspend fun enqueuePlaybackSync(meetingId: String): String {
        val payload = JSONObject()
            .put("accountId", settings.accountId ?: JSONObject.NULL)
            .put("meetingId", meetingId)
            .put("requestedAtMs", System.currentTimeMillis())
        return enqueue(meetingId, OperationType.SYNC_PLAYBACK, payload)
    }

    private fun uploadPayload(
        accountId: String?,
        meetingId: String,
        role: String,
        localPath: String,
        displayName: String,
        mimeType: String,
        parentFolderId: String?,
        sha256: String?
    ): JSONObject = JSONObject()
        .put("accountId", accountId ?: JSONObject.NULL)
        .put("meetingId", meetingId)
        .put("role", role)
        .put("localPath", localPath)
        .put("displayName", displayName)
        .put("mimeType", mimeType)
        .put("parentFolderId", parentFolderId ?: JSONObject.NULL)
        .put("sha256", sha256 ?: JSONObject.NULL)
        .put("nameMode", NameMode.INHERIT.name)

    // ------------------------------------------------------------- przetwarzanie

    private sealed interface Outcome {
        data object Done : Outcome
        data class Retry(val message: String, val retryAfterMs: Long? = null, val needsReconnect: Boolean = false) : Outcome
        data class Failed(val message: String) : Outcome
        data object WaitingForAccount : Outcome
    }

    /** Wykonuje operacje, których termin nadszedł. */
    suspend fun processDue(now: Long = System.currentTimeMillis()): ProcessReport {
        val dueRaw = try {
            db.operationDao().due(now)
        } catch (t: Throwable) {
            return ProcessReport(message = "Nie udało się odczytać kolejki: ${t.message}")
        }
        // Nazwa i stan spotkania idą przed masową wysyłką. Bez tego dwadzieścia zaległych
        // podsumowań zajmowało całą partię i przemianowanie czekało w nieskończoność.
        fun priority(type: String): Int = when (type) {
            OperationType.APPLY_TOPIC -> 0
            OperationType.SYNC_PLAYBACK -> 1
            OperationType.MOVE_FILE -> 2
            else -> 3
        }
        val due = dueRaw.sortedWith(compareBy({ priority(it.type) }, { it.createdAt }))
        var done = 0
        var failed = 0
        var deferred = 0
        var needsReconnect = false
        var lastMessage: String? = null
        runCatching { pruneDuplicateSummaries() }
            .onFailure { pl.teczar.szuflada.rec.RecLog.event("queue.prune.fail " + it.message) }
        if (due.isNotEmpty()) {
            pl.teczar.szuflada.rec.RecLog.event(
                "queue.run due=" + due.size + " types=" + due.joinToString(",") { it.type }
            )
        }
        // Wysyłka stanu musi scalać na świeżych danych. Kolejka rusza sama po powrocie sieci,
        // więc bez tego kroku publikowała miejscowy stan, zanim zdążyła zobaczyć cudzy —
        // i o wyniku decydowało wyłącznie to, kto zapisał ostatni.
        // Zmiana nazwy też musi scalać na świeżych danych — inaczej offline rename publikuje się
        // po powrocie sieci z nieświeżego obrazu i cofa cudzą zmianę bez konfliktu.
        if (due.any { it.type == OperationType.SYNC_PLAYBACK || it.type == OperationType.APPLY_TOPIC }) {
            runCatching { pl.teczar.szuflada.data.ServiceLocator.drive.pullState() }
        }
        for (operation in due) {
            val outcome = try {
                execute(operation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveException) {
                outcomeFor(e)
            } catch (t: Throwable) {
                Outcome.Failed("Nieoczekiwany błąd wysyłki: ${t.message ?: t.javaClass.simpleName}")
            }
            when (outcome) {
                is Outcome.Done -> {
                    markDone(operation)
                    done++
                }

                is Outcome.Retry -> {
                    markRetry(operation, outcome)
                    deferred++
                    if (outcome.needsReconnect) needsReconnect = true
                    lastMessage = outcome.message
                }

                is Outcome.Failed -> {
                    markFailed(operation, outcome.message)
                    failed++
                    lastMessage = outcome.message
                }

                Outcome.WaitingForAccount -> {
                    markWaitingForAccount(operation)
                    deferred++
                }
            }
        }
        return ProcessReport(done, failed, deferred, 0, needsReconnect, lastMessage)
    }

    private fun outcomeFor(error: DriveException): Outcome = when (error) {
        is DriveException.Transient -> Outcome.Retry(
            error.message ?: "Błąd przejściowy Dysku.",
            error.retryAfterMs
        )

        is DriveException.Auth -> Outcome.Retry(
            error.message ?: "Dostęp do Dysku wygasł.",
            null,
            needsReconnect = true
        )

        is DriveException.Forbidden -> Outcome.Failed(error.message ?: "Brak uprawnień na Dysku.")
        is DriveException.NotFound -> Outcome.Failed(error.message ?: "Nie znaleziono pliku na Dysku.")
        is DriveException.Conflict -> Outcome.Failed(error.message ?: "Konflikt na Dysku.")
        is DriveException.Other -> Outcome.Failed(error.message ?: "Błąd Dysku.")
    }

    private suspend fun execute(operation: OperationEntity): Outcome {
        val payload = runCatching { JSONObject(operation.payloadJson) }.getOrElse {
            return Outcome.Failed("Uszkodzony opis operacji. Usuń ją i zleć ponownie.")
        }
        val accountId = payload.strOrNull("accountId")
        if (!accountId.isNullOrBlank() && !settings.accountId.isNullOrBlank() && accountId != settings.accountId) {
            return Outcome.WaitingForAccount
        }
        return when (operation.type) {
            OperationType.UPLOAD_AUDIO,
            OperationType.UPLOAD_SUMMARY,
            OperationType.UPLOAD_TXT,
            OperationType.UPLOAD_PDF -> upload(operation, payload)

            OperationType.LINK_TXT -> linkTxt(operation, payload)
            OperationType.MOVE_FILE -> moveFile(operation, payload)
            OperationType.APPLY_TOPIC -> applyTopic(operation, payload)
            OperationType.SYNC_PLAYBACK -> syncPlayback(operation, payload)
            else -> Outcome.Failed("Nieznany typ operacji: ${operation.type}.")
        }
    }

    // ------------------------------------------------------------- wysyłka plików

    private suspend fun upload(operation: OperationEntity, payload: JSONObject): Outcome {
        val meetingId = operation.meetingId
            ?: return Outcome.Failed("Operacja nie jest powiązana ze spotkaniem.")
        val role = payload.optString("role", FileRole.AUDIO.name)
        val localPath = payload.optString("localPath")
        if (localPath.isBlank()) return Outcome.Failed("Brak ścieżki lokalnego pliku do wysłania.")
        val localFile = File(localPath)
        if (!localFile.isFile || localFile.length() == 0L) {
            return Outcome.Failed("Lokalny plik do wysłania nie istnieje albo jest pusty: $localPath")
        }
        val meeting = db.meetingDao().byId(meetingId)
            ?: return Outcome.Failed("Nie znaleziono spotkania dla wysyłki.")
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return Outcome.Failed("Nie wybrano folderu biblioteki. Wskaż go w Ustawieniach.")
        val dayFolderId = try {
            scanner.ensureDayFolder(rootId, meeting.localStartDate, meeting.dayFolderId)
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (meeting.dayFolderId != dayFolderId) {
            db.meetingDao().upsert(meeting.copy(dayFolderId = dayFolderId))
        }
        val size = localFile.length()
        val sha = payload.strOrNull("sha256") ?: DriveDigest.sha256(localFile)
        // Nazwa liczona z AKTUALNEGO tematu, nie z chwili zlecenia: temat bywa nadawany
        // po zakończeniu nagrania, gdy operacja wysyłki już czeka w kolejce.
        val displayName = when (role) {
            FileRole.AUDIO.name, FileRole.SUMMARY.name ->
                DriveNames.fileName(DriveNames.baseNameFor(meeting), role)
            else -> payload.strOrNull("displayName")
                ?: DriveNames.fileName(DriveNames.baseNameFor(meeting), role)
        }
        val mimeType = payload.optString("mimeType").ifBlank { DriveMime.forRole(role) }
        val nameMode = payload.optString("nameMode", NameMode.INHERIT.name)
        val forceNewFile = payload.optBoolean("newFile", false)
        val fileId = reserveFileId(
            meetingId, role, dayFolderId, localFile, size, sha, displayName, localPath,
            nameMode, forceNewFile
        )
            ?: return Outcome.Failed("Nie udało się zarezerwować identyfikatora pliku na Dysku.")

        setStage(operation, OperationStage.UPLOADING)
        val remote = try {
            client.getFile(fileId, DriveClient.FILE_FIELDS)
        } catch (_: DriveException.NotFound) {
            null
        }
        if (remote != null) {
            if (remote.trashed) {
                if (role == FileRole.SUMMARY.name) {
                    // Dokument stanu potrafi trzymać summaryFileId pliku, który już jest w koszu.
                    // Zdejmujemy martwe id — następna próba zarezerwuje nowe zamiast pisać w kosz.
                    db.fileDao().one(meetingId, role)?.let { db.fileDao().upsert(it.copy(driveFileId = null)) }
                    db.meetingDao().setSummaryFileId(meetingId, null)
                    pl.teczar.szuflada.rec.RecLog.event(
                        "summary.trash id=${meetingId.take(8)} old=${fileId.take(8)}"
                    )
                    return Outcome.Retry("Podsumowanie wskazywało plik w koszu — wysyłam pod nowym identyfikatorem.", 5_000L)
                }
                return Outcome.Failed(
                    "Plik o zarezerwowanym ID jest w koszu Dysku. Przywróć go albo usuń wpis i wyślij ponownie."
                )
            }
            val remoteSize = remote.sizeBytes
            if (remoteSize != null && remoteSize != size) {
                return Outcome.Failed(
                    "Na Dysku jest plik o tym ID i innym rozmiarze ($remoteSize B zamiast $size B). " +
                        "Nie nadpisuję go — sprawdź plik ręcznie."
                )
            }
        } else {
            val uploadOutcome = uploadResumable(operation, payload, fileId, localFile, displayName, mimeType, dayFolderId)
            if (uploadOutcome != null) return uploadOutcome
        }
        return verifyUpload(operation, meetingId, role, fileId, localFile, size, sha, dayFolderId)
    }

    /** Rezerwuje ID i zapisuje je w bazie, zanim padnie pierwsze żądanie sieciowe. */
    private suspend fun reserveFileId(
        meetingId: String,
        role: String,
        parentId: String,
        localFile: File,
        size: Long,
        sha: String,
        displayName: String,
        localPath: String,
        nameMode: String,
        forceNewFile: Boolean
    ): String? {
        val existing = db.fileDao().one(meetingId, role)
        val now = System.currentTimeMillis()
        // Wiersz wskazujący plik usunięty z Dysku (absent) ma martwe id — nie reużywamy go,
        // tylko rezerwujemy nowe (inaczej wysyłka podsumowania wraca do pliku z kosza).
        if (existing?.driveFileId != null && !existing.absent) {
            if (!forceNewFile) {
                if (role == FileRole.SUMMARY.name) db.meetingDao().setSummaryFileId(meetingId, existing.driveFileId)
                return existing.driveFileId
            }
            // Zamiana TXT: powtórzenie TEJ SAMEJ wysyłki wraca do zarezerwowanego ID.
            // Bez tego przerwana wysyłka tworzyła drugi plik przy każdym ponowieniu.
            if (existing.localPath == localPath) return existing.driveFileId
        }
        if (!forceNewFile && role == FileRole.SUMMARY.name && existing?.absent != true) {
            val meeting = db.meetingDao().byId(meetingId)
            val shared = meeting?.summaryFileId
            if (!shared.isNullOrBlank()) {
                db.fileDao().upsert(
                    existing?.copy(driveFileId = shared) ?: MeetingFileEntity(
                        meetingId, role, shared, parentId, null, size, sha, localPath,
                        NameMode.INHERIT.name, displayName, now, null, "APP", false
                    )
                )
                return shared
            }
        }
        val id = try {
            client.generateIds(1).firstOrNull()
        } catch (e: DriveException) {
            throw e
        } ?: return null
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meetingId,
                role = role,
                driveFileId = id,
                parentId = parentId,
                version = null,
                sizeBytes = size,
                sha256 = sha,
                localPath = localPath,
                nameMode = nameMode,
                displayName = displayName,
                linkedAt = now,
                verifiedAt = null,
                origin = "APP",
                absent = false
            )
        )
        if (role == FileRole.SUMMARY.name) db.meetingDao().setSummaryFileId(meetingId, id)
        return id
    }

    /** Wysyłka wznawialna z zapisem adresu sesji i przesunięcia po każdym fragmencie. */
    private suspend fun uploadResumable(
        operation: OperationEntity,
        payload: JSONObject,
        fileId: String,
        localFile: File,
        displayName: String,
        mimeType: String,
        parentId: String
    ): Outcome? {
        val meetingRow = operation.meetingId
            ?.let { runCatching { db.meetingDao().byId(it) }.getOrNull() }
        val kind = meetingRow?.kind
        val voip = meetingRow?.voip == true
            ?: MeetingKind.MEETING.name
        val metadata = JSONObject()
            .put("id", fileId)
            .put("name", displayName)
            .put("mimeType", mimeType)
            .put("parents", JSONArray().put(parentId))
            // Tożsamość spotkania jest niezależna od nazwy pliku: `mid` przeżywa
            // zmianę nazwy i pozwala drugiemu urządzeniu rozpoznać ten sam wpis.
            .put(
                "appProperties",
                JSONObject()
                    .put("mid", operation.meetingId ?: "")
                    .put("role", payload.strOrNull("role") ?: "")
                    .put("rev", "1")
                    // Rodzaj wpisu jedzie razem z plikiem; brak = spotkanie (stare nagrania).
                    .put("kind", kind)
                    // Nagranie z komunikatora jedzie tym samym kanałem, żeby tablet pokazał
                    // ten sam chip co telefon.
                    .put("voip", if (voip) "1" else "0")
            )
        val total = localFile.length()
        var session = payload.strOrNull("sessionUri")
        var sent = payload.optLong("sentBytes", 0L)
        var attempts = 0
        while (attempts < 2) {
            attempts++
            if (session.isNullOrBlank()) {
                session = try {
                    client.startResumableUpload(metadata, mimeType, total)
                } catch (e: DriveException.Conflict) {
                    // Plik o tym ID już istnieje — przechodzimy do weryfikacji.
                    return null
                } catch (e: DriveException) {
                    return outcomeFor(e)
                }
                sent = 0
                saveProgress(operation, payload, session, sent)
            }
            if (sent >= total) {
                val activeSession = session
                    ?: return Outcome.Retry("Brak adresu sesji wysyłki. Wznawiam od nowa.")
                when (val status = runCatching { client.queryUploadStatus(activeSession, total) }.getOrElse { e ->
                    if (e is DriveException) return outcomeFor(e) else return Outcome.Retry("Nie udało się sprawdzić sesji wysyłki.")
                }) {
                    is ChunkResult.Complete -> return null
                    is ChunkResult.Incomplete -> {
                        sent = status.nextOffset
                        saveProgress(operation, payload, session, sent)
                    }
                }
            }
            while (sent < total) {
                val activeSession = session ?: break
                val result = try {
                    client.uploadChunk(activeSession, localFile, sent)
                } catch (e: DriveException.NotFound) {
                    // Sesja wygasła — sprawdzimy plik i ewentualnie zaczniemy od nowa.
                    payload.remove("sessionUri")
                    payload.remove("sentBytes")
                    saveProgress(operation, payload, null, 0L)
                    session = null
                    sent = 0L
                    break
                } catch (e: DriveException) {
                    return outcomeFor(e)
                }
                when (result) {
                    is ChunkResult.Complete -> return null
                    is ChunkResult.Incomplete -> {
                        sent = result.nextOffset
                        saveProgress(operation, payload, session, sent)
                    }
                }
            }
        }
        return Outcome.Retry("Wysyłka została przerwana. Wznawiam od zapisanego miejsca.")
    }

    private suspend fun saveProgress(
        operation: OperationEntity,
        payload: JSONObject,
        session: String?,
        sent: Long
    ) {
        if (session.isNullOrBlank()) {
            payload.remove("sessionUri")
        } else {
            payload.put("sessionUri", session)
        }
        payload.put("sentBytes", sent)
        db.operationDao().upsert(
            operation.copy(
                payloadJson = payload.toString(),
                stage = OperationStage.UPLOADING,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** Weryfikacja po wysyłce: metadane, ponowny odczyt SHA-256, dopiero potem sprzątanie. */
    private suspend fun verifyUpload(
        operation: OperationEntity,
        meetingId: String,
        role: String,
        fileId: String,
        localFile: File,
        size: Long,
        sha: String,
        dayFolderId: String
    ): Outcome {
        setStage(operation, OperationStage.VERIFYING)
        val remote = try {
            client.getFile(
                fileId,
                "id,name,parents,trashed,size,version,md5Checksum,capabilities/canEdit"
            )
        } catch (e: DriveException.NotFound) {
            return Outcome.Retry("Plik nie jest jeszcze widoczny na Dysku. Sprawdzę ponownie.", 5_000)
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (remote.trashed) {
            return Outcome.Failed("Plik na Dysku jest w koszu. Zostawiam kopię lokalną i czekam na decyzję.")
        }
        if (remote.parents.isNotEmpty() && dayFolderId !in remote.parents) {
            return Outcome.Failed(
                "Plik na Dysku jest w innym folderze niż folder dnia. Nie usuwam kopii lokalnej."
            )
        }
        val remoteSize = remote.sizeBytes
            ?: return Outcome.Retry("Dysk nie podał rozmiaru pliku. Sprawdzę ponownie.", 5_000)
        if (remoteSize != size) {
            return Outcome.Failed(
                "Rozmiar pliku na Dysku ($remoteSize B) różni się od lokalnego ($size B). " +
                    "Zostawiam kopię lokalną."
            )
        }
        val remoteSha = try {
            client.sha256Of(fileId)
        } catch (e: DriveException.Transient) {
            return Outcome.Retry(e.message ?: "Nie udało się odczytać pliku z Dysku.", e.retryAfterMs)
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (!remoteSha.equals(sha, ignoreCase = true)) {
            return Outcome.Failed(
                "Suma SHA-256 pliku na Dysku różni się od lokalnej. Zostawiam kopię lokalną."
            )
        }
        val row = db.fileDao().one(meetingId, role) ?: return Outcome.Failed(
            "Brak wpisu pliku w bazie po wysyłce. Zgłoś to jako błąd aplikacji."
        )
        db.fileDao().upsert(
            row.copy(
                parentId = remote.parents.firstOrNull() ?: row.parentId,
                version = remote.version,
                sizeBytes = remoteSize,
                sha256 = remoteSha.lowercase(),
                displayName = remote.name,
                verifiedAt = System.currentTimeMillis(),
                absent = false
            )
        )
        if (role == FileRole.SUMMARY.name) db.meetingDao().setSummaryFileId(meetingId, fileId)
        if (role == FileRole.AUDIO.name) releaseWorkingCopy(meetingId, fileId, localFile, role)
        return Outcome.Done
    }

    /**
     * Usuwa roboczą kopię audio wyłącznie po potwierdzonej weryfikacji i tylko
     * wtedy, gdy plik nie jest przypięty ani aktualnie odczytywany.
     */
    private suspend fun releaseWorkingCopy(meetingId: String, fileId: String, localFile: File, role: String) {
        if (guard.isPinned(fileId)) return
        if (guard.isReading(meetingId)) return
        val pinsDir = File(appContext.filesDir, "pins")
        if (File(pinsDir, "$fileId.m4a").exists()) return
        val insidePins = runCatching {
            localFile.parentFile?.canonicalPath == pinsDir.canonicalPath
        }.getOrDefault(true)
        if (insidePins) return
        // Nigdy nie ruszamy plików poza piaskownicą aplikacji.
        val insideApp = runCatching {
            localFile.canonicalPath.startsWith(appContext.filesDir.canonicalPath) ||
                localFile.canonicalPath.startsWith(appContext.cacheDir.canonicalPath)
        }.getOrDefault(false)
        if (!insideApp) return
        if (!localFile.delete()) return
        val row = db.fileDao().one(meetingId, role) ?: return
        db.fileDao().upsert(row.copy(localPath = null))
    }

    // ------------------------------------------------------------- łączenie TXT

    private suspend fun linkTxt(operation: OperationEntity, payload: JSONObject): Outcome {
        val meetingId = operation.meetingId
            ?: return Outcome.Failed("Operacja nie jest powiązana ze spotkaniem.")
        val role = payload.optString("role", FileRole.TXT.name)
        val fileId = payload.strOrNull("driveFileId")
            ?: return Outcome.Failed("Brak identyfikatora pliku do połączenia.")
        val meeting = db.meetingDao().byId(meetingId)
            ?: return Outcome.Failed("Nie znaleziono spotkania.")
        setStage(operation, OperationStage.VERIFYING)
        val remote = try {
            client.getFile(fileId, "id,name,parents,trashed,size,version")
        } catch (e: DriveException.NotFound) {
            return Outcome.Failed("Plik TXT nie istnieje już na Dysku. Wskaż inny plik.")
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (remote.trashed) return Outcome.Failed("Plik $role jest w koszu Dysku. Przywróć go i spróbuj ponownie.")
        val existing = db.fileDao().one(meetingId, role)
        if (existing?.driveFileId != null && existing.driveFileId != fileId) {
            return Outcome.Failed("Spotkanie ma już inny plik $role. Odłącz go przed połączeniem nowego.")
        }
        val taken = db.fileDao().byDriveId(fileId).firstOrNull {
            it.role == role && it.meetingId != meetingId
        }
        if (taken != null) {
            return Outcome.Failed("Ten plik jest już przypisany do innego spotkania.")
        }
        // Przeniesienie z innego folderu, jeśli operacja tego wymaga.
        val targetFolder = meeting.dayFolderId
        if (targetFolder != null && remote.parents.isNotEmpty() && targetFolder !in remote.parents) {
            val moveFrom = payload.strOrNull("moveFromParentId") ?: remote.parents.first()
            try {
                client.updateFile(
                    fileId,
                    JSONObject(),
                    addParents = listOf(targetFolder),
                    removeParents = listOf(moveFrom),
                    fields = "id,name,parents"
                )
            } catch (e: DriveException) {
                return outcomeFor(e)
            }
        }
        val moved = try {
            client.getFile(fileId, "id,name,parents,trashed,size,version")
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (moved.trashed) return Outcome.Failed("Plik TXT trafił do kosza w trakcie operacji.")
        val now = System.currentTimeMillis()
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meetingId,
                role = role,
                driveFileId = fileId,
                parentId = moved.parents.firstOrNull(),
                version = moved.version,
                sizeBytes = moved.sizeBytes ?: 0L,
                sha256 = null,
                localPath = null,
                nameMode = payload.optString("nameMode", NameMode.CURRENT.name),
                displayName = moved.name,
                linkedAt = now,
                verifiedAt = now,
                origin = "DRIVE",
                absent = false
            )
        )
        return Outcome.Done
    }

    // ------------------------------------------------------------- przenoszenie

    private suspend fun moveFile(operation: OperationEntity, payload: JSONObject): Outcome {
        val meetingId = operation.meetingId
            ?: return Outcome.Failed("Operacja nie jest powiązana ze spotkaniem.")
        val role = payload.optString("role", FileRole.TXT.name)
        val fileId = payload.strOrNull("driveFileId")
            ?: return Outcome.Failed("Brak identyfikatora pliku do przeniesienia.")
        val targetFolderId = payload.strOrNull("targetFolderId")
            ?: return Outcome.Failed("Brak folderu docelowego.")
        val newName = payload.strOrNull("newName")
        setStage(operation, OperationStage.UPLOADING)
        val remote = try {
            client.getFile(fileId, DriveClient.FILE_FIELDS)
        } catch (e: DriveException.NotFound) {
            return Outcome.Failed("Plik do przeniesienia nie istnieje już na Dysku.")
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (remote.canEdit == false) {
            return Outcome.Failed("Brak uprawnień do zmiany tego pliku na Dysku.")
        }
        val desiredName = newName?.takeIf { it.isNotBlank() } ?: remote.name
        val alreadyThere = targetFolderId in remote.parents && remote.name == desiredName
        if (!alreadyThere) {
            if (desiredName != remote.name) {
                val collision = try {
                    client.listFiles(
                        DriveQuery.build(
                            DriveQuery.inParents(targetFolderId),
                            DriveQuery.notTrashed(),
                            DriveQuery.nameEquals(desiredName)
                        ),
                        pageSize = 5,
                        fields = "files(id,name)"
                    ).files.firstOrNull { it.id != fileId }
                } catch (e: DriveException) {
                    return outcomeFor(e)
                }
                if (collision != null) {
                    return Outcome.Failed(
                        "W folderze docelowym jest już plik o nazwie \"$desiredName\". " +
                            "Zmień nazwę albo wskaż inne miejsce."
                    )
                }
            }
            val remove = remote.parents.filter { it != targetFolderId }
            try {
                client.updateFile(
                    fileId,
                    if (desiredName != remote.name) JSONObject().put("name", desiredName) else JSONObject(),
                    addParents = listOf(targetFolderId),
                    removeParents = remove.takeIf { it.isNotEmpty() },
                    fields = "id,name,parents,version"
                )
            } catch (e: DriveException) {
                return outcomeFor(e)
            }
        }
        setStage(operation, OperationStage.VERIFYING)
        val verified = try {
            client.getFile(fileId, "id,name,parents,trashed,size,version")
        } catch (e: DriveException) {
            return outcomeFor(e)
        }
        if (verified.trashed) return Outcome.Failed("Plik trafił do kosza w trakcie przenoszenia.")
        if (targetFolderId !in verified.parents) {
            return Outcome.Failed("Plik nie znalazł się w folderze docelowym. Spróbuj ponownie.")
        }
        if (verified.name != desiredName) {
            return Outcome.Failed("Nazwa pliku na Dysku jest inna niż uzgodniona. Spróbuj ponownie.")
        }
        val now = System.currentTimeMillis()
        val nameMode = payload.optString("nameMode", NameMode.CURRENT.name)
        val existing = db.fileDao().one(meetingId, role)
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meetingId,
                role = role,
                driveFileId = fileId,
                parentId = targetFolderId,
                version = verified.version,
                sizeBytes = verified.sizeBytes ?: existing?.sizeBytes ?: 0L,
                sha256 = existing?.sha256,
                localPath = existing?.localPath,
                nameMode = nameMode,
                displayName = verified.name,
                linkedAt = existing?.linkedAt ?: now,
                verifiedAt = now,
                origin = existing?.origin ?: "DRIVE",
                absent = false
            )
        )
        return Outcome.Done
    }

    // ------------------------------------------------------------- zmiana tematu

    /**
     * Podsumowanie jest jedno na spotkanie, więc powtarzające się zlecenia jego wysyłki to śmieci:
     * zostawiamy najnowsze, resztę zamykamy jako DONE (nic nie wysyłamy, nic nie kasujemy z Dysku).
     */
    private suspend fun pruneDuplicateSummaries() {
        val waiting = db.operationDao().pending()
            .filter { it.type == OperationType.UPLOAD_SUMMARY }
            .groupBy { it.meetingId ?: "" }
        var removed = 0
        waiting.forEach { (_, group) ->
            group.sortedByDescending { it.createdAt }.drop(1).forEach { stale ->
                db.operationDao().setStage(
                    stale.operationId,
                    OperationStage.DONE,
                    stale.attempts,
                    stale.nextAttemptAtMs,
                    "Scalone z nowszym zleceniem podsumowania.",
                    System.currentTimeMillis()
                )
                removed++
            }
        }
        if (removed > 0) {
            pl.teczar.szuflada.rec.RecLog.event("queue.prune removed=" + removed)
        }
    }

    private suspend fun applyTopic(operation: OperationEntity, payload: JSONObject): Outcome {
        val meetingId = operation.meetingId
            ?: return Outcome.Failed("Operacja nie jest powiązana ze spotkaniem.")
        val plan = payload.optJSONArray("plan") ?: JSONArray()
        pl.teczar.szuflada.rec.RecLog.event(
            "topic.exec id=" + meetingId.take(8) + " plan=" + plan.length()
        )
        if (plan.length() == 0) {
            // Spotkanie bez plików na Dysku też musi przekazać temat drugiemu urządzeniu —
            // inaczej zmiana nazwy zostaje lokalna i nikt się o niej nie dowie.
            return when (val result = appData.publishSnapshot(meetingId)) {
                is AppDataResult.Published -> Outcome.Done
                is AppDataResult.Conflict -> Outcome.Done
                is AppDataResult.Failed -> Outcome.Retry(result.message, 30_000)
            }
        }
        setStage(operation, OperationStage.UPLOADING)
        // Zlecenie niesie nazwę z chwili kliknięcia. Na Dysku mogła już wygrać nowsza zmiana
        // z drugiego urządzenia — wtedy stara nazwa przemianowywała pliki i publikowała się ponad nią.
        // Najpierw scal, potem licz nazwy z AKTUALNEGO tematu w bazie.
        runCatching { pl.teczar.szuflada.data.ServiceLocator.drive.pullState() }
        val baseNow = db.meetingDao().byId(meetingId)?.let { DriveNames.baseNameFor(it) }
            ?: payload.strOrNull("baseName")
        pl.teczar.szuflada.rec.RecLog.event(
            "topic.base id=" + meetingId.take(8) + " now=" + (baseNow ?: "-").take(28)
        )
        val missing = ArrayList<String>()
        for (index in 0 until plan.length()) {
            val item = plan.optJSONObject(index) ?: continue
            val fileId = item.strOrNull("fileId") ?: continue
            val role = item.optString("role")
            // Nazwa własna (CUSTOM) zostaje; dziedziczona liczy się z aktualnego tematu.
            val mode = item.optString("nameMode", "INHERIT")
            val targetName = if (mode == "CUSTOM") {
                item.strOrNull("name") ?: continue
            } else {
                val baseForName = baseNow ?: item.strOrNull("baseName") ?: continue
                DriveNames.fileName(baseForName, role)
            }
            val current = try {
                client.getFile(fileId, "id,name,parents,trashed,version,capabilities/canEdit")
            } catch (_: DriveException.NotFound) {
                missing += role
                continue
            } catch (e: DriveException) {
                return outcomeFor(e)
            }
            if (current.trashed) {
                missing += role
                continue
            }
            if (current.name == targetName) continue
            if (current.canEdit == false) {
                return Outcome.Failed("Brak uprawnień do zmiany nazwy pliku \"${current.name}\".")
            }
            val parent = current.parents.firstOrNull()
            if (parent != null) {
                val collision = try {
                    client.listFiles(
                        DriveQuery.build(
                            DriveQuery.inParents(parent),
                            DriveQuery.notTrashed(),
                            DriveQuery.nameEquals(targetName)
                        ),
                        pageSize = 5,
                        fields = "files(id,name)"
                    ).files.firstOrNull { it.id != fileId }
                } catch (e: DriveException) {
                    return outcomeFor(e)
                }
                if (collision != null) {
                    return Outcome.Failed(
                        "W folderze jest już plik o nazwie \"$targetName\". " +
                            "Nie nadpisuję go — zmień nazwę ręcznie."
                    )
                }
            }
            try {
                client.updateFile(fileId, JSONObject().put("name", targetName), fields = "id,name,version")
            } catch (e: DriveException) {
                return outcomeFor(e)
            }
            setStage(operation, OperationStage.VERIFYING)
            val verified = try {
                client.getFile(fileId, "id,name,trashed")
            } catch (e: DriveException) {
                return outcomeFor(e)
            }
            if (verified.trashed || verified.name != targetName) {
                return Outcome.Failed("Nazwa pliku \"$targetName\" nie została potwierdzona na Dysku.")
            }
            val row = db.fileDao().one(meetingId, role)
            if (row != null) {
                db.fileDao().upsert(row.copy(displayName = targetName, verifiedAt = System.currentTimeMillis()))
            }
        }
        // Nazwa musi pojechać na Dysk także w stanie spotkania. Wcześniej `applyTopic` tylko
        // przemianowywał pliki, a dokument stanu pisała dopiero synchronizacja odsłuchu — więc
        // drugie urządzenie widziało nową nazwę pliku, ale nie nowy temat.
        return when (val result = appData.publishSnapshot(meetingId)) {
            is AppDataResult.Published -> Outcome.Done
            is AppDataResult.Conflict -> {
                pl.teczar.szuflada.rec.RecLog.event("topic.pub.conflict id=" + meetingId.take(8))
                Outcome.Done
            }
            is AppDataResult.Failed -> Outcome.Retry(result.message, 30_000)
        }
    }

    // ------------------------------------------------------------- postęp odsłuchu

    private suspend fun syncPlayback(operation: OperationEntity, payload: JSONObject): Outcome {
        val meetingId = operation.meetingId
            ?: return Outcome.Failed("Operacja nie jest powiązana ze spotkaniem.")
        setStage(operation, OperationStage.UPLOADING)
        return when (val result = appData.publishSnapshot(meetingId)) {
            is AppDataResult.Published -> Outcome.Done
            is AppDataResult.Conflict -> {
                // Konflikt zapisany w PlaybackEntity; czeka na wybór użytkownika.
                Outcome.Done
            }

            is AppDataResult.Failed -> Outcome.Retry(result.message, 30_000)
        }
    }

    // ------------------------------------------------------------- stan operacji

    private suspend fun setStage(operation: OperationEntity, stage: String) {
        val now = System.currentTimeMillis()
        db.operationDao().setStage(operation.operationId, stage, operation.attempts, operation.nextAttemptAtMs, operation.lastError, now)
    }

    private suspend fun markDone(operation: OperationEntity) {
        val now = System.currentTimeMillis()
        db.operationDao().setStage(operation.operationId, OperationStage.DONE, operation.attempts, 0L, null, now)
    }

    private suspend fun markFailed(operation: OperationEntity, message: String) {
        val now = System.currentTimeMillis()
        val attempts = operation.attempts + 1
        // Twardy błąd też dostaje backoff: wcześniej `nextAttemptAtMs=0` wracał w każdej partii
        // co ~10 s (`queue.run due=…` w kółko) i głodził kolejkę, np. APPLY_TOPIC.
        val next = now + backoffMs(attempts, null)
        db.operationDao().setStage(operation.operationId, OperationStage.FAILED, attempts, next, message, now)
    }

    /** „Ponów wysyłkę” z karty: ręczna decyzja człowieka — nie czekamy na backoff. */
    suspend fun retryPendingNow(meetingId: String) {
        val now = System.currentTimeMillis()
        db.operationDao().pending()
            .filter { it.meetingId == meetingId }
            .forEach { op ->
                db.operationDao().setStage(op.operationId, OperationStage.PENDING, 0, now, null, now)
            }
    }

    private suspend fun markRetry(operation: OperationEntity, outcome: Outcome.Retry) {
        val attempts = operation.attempts + 1
        val next = System.currentTimeMillis() + backoffMs(attempts, outcome.retryAfterMs)
        db.operationDao().setStage(
            operation.operationId,
            OperationStage.PENDING,
            attempts,
            next,
            outcome.message,
            System.currentTimeMillis()
        )
    }

    private suspend fun markWaitingForAccount(operation: OperationEntity) {
        val now = System.currentTimeMillis()
        db.operationDao().setStage(
            operation.operationId,
            OperationStage.PENDING,
            operation.attempts,
            now + ACCOUNT_WAIT_MS,
            "Nagranie czeka na wysyłkę na poprzednie konto Google.",
            now
        )
    }

    /** Rosnące przerwy z poszanowaniem Retry-After; maksymalnie 6 godzin. */
    private fun backoffMs(attempts: Int, retryAfterMs: Long?): Long {
        if (retryAfterMs != null) return retryAfterMs.coerceIn(5_000L, MAX_BACKOFF_MS)
        val exponent = (attempts - 1).coerceIn(0, 10)
        return (BASE_BACKOFF_MS shl exponent).coerceAtMost(MAX_BACKOFF_MS)
    }

    private companion object {
        const val BASE_BACKOFF_MS = 30_000L
        const val MAX_BACKOFF_MS = 6L * 60L * 60L * 1000L
        const val ACCOUNT_WAIT_MS = 60L * 60L * 1000L
    }
}
