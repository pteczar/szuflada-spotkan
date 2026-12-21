package pl.teczar.szuflada.drive

import androidx.room.withTransaction
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import pl.teczar.szuflada.rec.RecLog
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.LibraryEntity
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.TombstoneEntity
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.Settings
import pl.teczar.szuflada.data.SzufladaDatabase
import pl.teczar.szuflada.data.TxtAssignOutcome
import pl.teczar.szuflada.data.TxtAssignProblem
import pl.teczar.szuflada.data.TxtAssignRules
import pl.teczar.szuflada.data.TxtAssignment
import pl.teczar.szuflada.data.TxtCandidate
import pl.teczar.szuflada.data.TxtFileInfo
import pl.teczar.szuflada.data.TxtNameMode
import pl.teczar.szuflada.data.TxtNameResult
import pl.teczar.szuflada.data.TxtPrepareResult
import pl.teczar.szuflada.text.NameBuilder
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Fasada Dysku używana przez interfejs: połączenie konta, wybór biblioteki,
 * wysyłka, skanowanie, przypinanie offline, odczyt strumienia i stan spotkania.
 *
 * Decyzje przyjęte w module:
 * - OAuth: Authorization Code + PKCE, zakresy `drive` i `drive.appdata`,
 *   przekierowanie `com.googleusercontent.apps.<id>:/oauth2redirect`;
 * - stan spotkania: jeden mały JSON na spotkanie w `appDataFolder`
 *   (`szuflada-meeting-<uuid>.json`), wersjonowany polem `schema`;
 * - identyfikatory plików przydziela `files.generateIds` **przed** wysyłką,
 *   więc ponowienie nigdy nie tworzy drugiej kopii;
 * - kopie offline leżą w `filesDir/pins/<fileId>.m4a`, a robocza kopia audio
 *   jest usuwana dopiero po weryfikacji SHA-256 na Dysku.
 */
class DriveRepository(
    private val context: Context,
    private val db: SzufladaDatabase,
    private val settings: Settings
) : LocalCopyGuard {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(5, TimeUnit.MINUTES)
        .retryOnConnectionFailure(true)
        .build()

    val auth: DriveAuth = DriveAuth(appContext, settings, http)
    private val client: DriveClient = DriveClient(http, auth)
    private val scanner: LibraryScanner = LibraryScanner(client, db, settings)
    private val appData: AppDataStore = AppDataStore(appContext, client, db, settings)

    /** Pobiera stan z Dysku przed wysyłką — kolejka musi scalać na świeżych danych. */
    suspend fun pullState(): AppDataStore.ApplyReport = appData.applyToLocal()

    /**
     * Przenosi wskazaną kopię nagrania do kosza. Wywoływane wyłącznie z decyzji użytkownika
     * („Do kosza” przy duplikacie) — nigdy automatycznie.
     */
    suspend fun trashAudioCopy(meetingId: String, fileId: String) {
        client.trashFile(fileId)
        pl.teczar.szuflada.data.AudioCopies.forget(meetingId, fileId)
        pl.teczar.szuflada.rec.RecLog.event("copy.trash id=" + meetingId.take(8) + " fid=" + fileId.take(8))
    }

    /**
     * Podmienia plik roli (TXT/PDF) na kandydata z folderu dnia — wyłącznie po kliknięciu
     * „Podmień” na karcie. Stary plik na Dysku zostaje nietknięty.
     */
    suspend fun replaceRoleWithFile(meetingId: String, role: String, fileId: String): Boolean {
        val meeting = db.meetingDao().byId(meetingId) ?: return false
        val result = scanner.replaceRole(meeting, role, fileId)
        result.message?.let { _lastMessage.value = it }
        return result.linked
    }

    /** „Użyj tego pliku” z historii ról (#23 etap 2) — wskaźnik wraca do wcześniejszego pliku. */
    suspend fun useHistoryFile(meetingId: String, historyId: Long): Boolean {
        val result = scanner.useHistoryFile(meetingId, historyId)
        result.message?.let { _lastMessage.value = it }
        return result.linked
    }

    /** Rozstrzyga zapisany konflikt stanu (temat/PDF): `useLocal=false` bierze wersję z Dysku. */
    suspend fun resolveStateConflict(meetingId: String, useLocal: Boolean): Boolean =
        appData.resolveConflict(meetingId, useLocal)

    val queue: UploadQueue by lazy {
        UploadQueue(appContext, db, settings, client, scanner, appData, this)
    }

    private val _authState: StateFlow<AuthState> = auth.state
    val authState: StateFlow<AuthState> get() = _authState

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage.asStateFlow()

    /** Aktywne odczyty lokalnego audio — blokują sprzątanie roboczej kopii. */
    private val readers = HashMap<String, Int>()

    // ------------------------------------------------------------- stan

    val isConfigured: Boolean get() = auth.isConfigured

    val hasToken: Boolean
        get() = !settings.refreshToken.isNullOrBlank() || !settings.accessToken.isNullOrBlank()

    val accountEmail: String?
        get() = settings.accountEmail

    val rootFolderId: String?
        get() = settings.rootFolderId

    // ------------------------------------------------------------- konto

    /** Otwiera zgodę Google. Wynik wraca przez [handleOAuthResult]/[handleOAuthRedirect]. */
    fun connect(activity: Activity) {
        if (!isConfigured) {
            _lastMessage.value =
                "Brak konfiguracji OAuth (clientId albo schemat przekierowania). " +
                    "Zgłoś to osobie budującej aplikację."
            return
        }
        auth.connect(activity)
    }

    fun handleOAuthResult(requestCode: Int, resultCode: Int, data: android.content.Intent?): Boolean =
        auth.handleOAuthResult(requestCode, resultCode, data)

    fun handleOAuthRedirect(uri: Uri?): Boolean = auth.handleOAuthRedirect(uri)

    /** Odłącza konto. Lokalne nagrania i kolejka zostają przypisane do konta. */
    fun disconnect() {
        auth.disconnect()
        _lastMessage.value = "Konto Dysku odłączone. Nagrania czekające na wysyłkę pozostają w aplikacji."
    }

    /**
     * Wybór folderu biblioteki. Bez Google Play Services nie ma systemowego
     * wybieraka Dysku, więc pokazujemy minimalny wybór folderów z Drive:
     * bieżący poziom, jego podfoldery i akcję „Wybierz ten folder”.
     */
    fun pickFolder(activity: Activity, onPicked: (String, String) -> Unit) {
        if (!hasToken) {
            _lastMessage.value = "Najpierw połącz konto Google."
            return
        }
        scope.launch { showFolderDialog(activity, "root", "Mój Dysk", onPicked) }
    }

    private suspend fun showFolderDialog(
        activity: Activity,
        parentId: String,
        parentName: String,
        onPicked: (String, String) -> Unit
    ) {
        val children = try {
            listFolders(parentId)
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            emptyList()
        }
        withContext(Dispatchers.Main) {
            val labels = ArrayList<String>()
            labels += "Wybierz ten folder: $parentName"
            children.forEach { labels += it.name }
            if (children.isEmpty()) labels += "Brak podfolderów"
            AlertDialog.Builder(activity)
                .setTitle("Folder biblioteki na Dysku")
                .setItems(labels.toTypedArray()) { _, index ->
                    if (index == 0) {
                        scope.launch {
                            val ok = confirmFolder(activity, parentId, parentName)
                            if (ok) onPicked(parentId, parentName)
                        }
                    } else {
                        val child = children.getOrNull(index - 1) ?: return@setItems
                        scope.launch { showFolderDialog(activity, child.id, child.name, onPicked) }
                    }
                }
                .setNegativeButton("Anuluj", null)
                .show()
        }
    }

    /** Zapisuje bibliotekę po sprawdzeniu, że folder istnieje i pozwala dodawać pliki. */
    suspend fun confirmFolder(activity: Activity, folderId: String, folderName: String): Boolean {
        val folder = try {
            client.getFile(folderId, "id,name,mimeType,trashed,capabilities/canAddChildren")
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            return false
        }
        if (folder.trashed || !folder.isFolder) {
            _lastMessage.value = "Wybrany folder nie istnieje albo nie jest folderem."
            return false
        }
        if (folder.canAddChildren == false) {
            _lastMessage.value = "Wybrany folder jest tylko do odczytu. Wskaż folder, w którym można tworzyć pliki."
            return false
        }
        val accountId = settings.accountId ?: "konto-google"
        val email = settings.accountEmail ?: ""
        db.libraryDao().upsert(
            LibraryEntity(
                accountId = accountId,
                email = email,
                rootFolderId = folder.id,
                rootFolderName = folder.name,
                createdAt = System.currentTimeMillis()
            )
        )
        settings.rootFolderId = folder.id
        settings.rootFolderName = folder.name
        _lastMessage.value = "Biblioteka ustawiona na „${folder.name}”."
        DriveSyncScheduler.syncNow(appContext)
        return true
    }

    suspend fun listFolders(parentId: String): List<DriveFile> = withContext(Dispatchers.IO) {
        val page = client.listAll(
            DriveQuery.build(
                DriveQuery.inParents(parentId),
                DriveQuery.folderOnly(),
                DriveQuery.notTrashed()
            ),
            pageSize = 200,
            orderBy = "name"
        )
        page.files.sortedBy { it.name.lowercase() }
    }

    // ---------------------------------------------------------- przeglądarka folderów

    private val folderBrowser: FolderBrowser by lazy { FolderBrowser(client, db, settings) }

    /** Jedna strona podfolderów; null oznacza błąd (komunikat w [lastMessage]). */
    suspend fun browseFolders(parentId: String, pageToken: String? = null): FolderPage? =
        withContext(Dispatchers.IO) {
            try {
                folderBrowser.page(parentId, pageToken)
            } catch (e: DriveException) {
                _lastMessage.value = e.message ?: "Nie udało się odczytać folderów."
                null
            }
        }

    /** Tworzy folder; kolizja nazw wraca jako [CreateResult.Conflict], nie jako duplikat. */
    suspend fun createFolderInDrive(parentId: String, rawName: String): CreateResult? =
        withContext(Dispatchers.IO) {
            try {
                folderBrowser.create(parentId, rawName)
            } catch (e: IllegalArgumentException) {
                _lastMessage.value = e.message ?: "Nieprawidłowa nazwa folderu."
                null
            } catch (e: DriveException) {
                _lastMessage.value = e.message ?: "Nie udało się utworzyć folderu."
                null
            }
        }

    suspend fun libraryVerdict(folderId: String): RootVerdict =
        withContext(Dispatchers.IO) { folderBrowser.verdict(folderId) }

    /**
     * Ustawia folder biblioteki. Odmawia, gdy trwa wysyłka — zmiana w jej trakcie
     * rozjechałaby pliki między dwa foldery.
     */
    suspend fun applyLibraryRoot(entry: FolderEntry): Boolean = withContext(Dispatchers.IO) {
        val verdict = folderBrowser.verdict(entry.id)
        if (verdict is RootVerdict.Reject) {
            _lastMessage.value = verdict.message
            return@withContext false
        }
        val pending = runCatching { db.operationDao().pending() }.getOrDefault(emptyList())
        if (pending.isNotEmpty()) {
            _lastMessage.value = "Trwa wysyłka (${pending.size} w kolejce). Poczekaj z zmianą folderu."
            return@withContext false
        }
        // Spotkania bez zapisanego folderu korzystają z ustawienia globalnego, więc
        // po zmianie po cichu przeszłyby do nowego folderu. Przypinamy je do starego,
        // żeby zostały tam, gdzie były.
        val previousRoot = settings.rootFolderId
        if (!previousRoot.isNullOrBlank()) {
            db.meetingDao().all()
                .filter { it.rootFolderId.isNullOrBlank() }
                .forEach { db.meetingDao().update(it.copy(rootFolderId = previousRoot)) }
        }
        settings.rootFolderId = entry.id
        settings.rootFolderName = entry.name
        _lastMessage.value = "Biblioteka ustawiona na „${entry.name}”."
        DriveSyncScheduler.syncNow(appContext)
        true
    }

    /**
     * Odłącza folder roboczy: tylko lokalne ustawienie, zero operacji na Dysku.
     * Przed odłączeniem spotkania bez własnego folderu dostają dotychczasowy,
     * inaczej ich wysyłki nie miałyby celu.
     */
    suspend fun detachLibraryRoot(): Int = withContext(Dispatchers.IO) {
        val previousRoot = settings.rootFolderId
        var pinned = 0
        if (!previousRoot.isNullOrBlank()) {
            db.meetingDao().all()
                .filter { it.rootFolderId.isNullOrBlank() }
                .forEach {
                    db.meetingDao().update(it.copy(rootFolderId = previousRoot))
                    pinned++
                }
        }
        settings.rootFolderId = null
        settings.rootFolderName = null
        _lastMessage.value = if (pinned > 0) {
            "Folder odłączony. Pliki na Dysku nietknięte; $pinned spotkań zachowało dotychczasowy folder wysyłki."
        } else {
            "Folder biblioteki odłączony. Pliki na Dysku zostały nietknięte."
        }
        pinned
    }

    /** Usuwa folder z Dysku, jeśli jest pusty i nie wskazuje na niego żadne spotkanie. */
    /**
     * Ponowne wgranie nagrania, które zniknęło z Dysku, ale kopia jest na urządzeniu.
     *
     * Właściciel: „jak jest nagranie w urządzeniu a jest usunięte z dysku, to powinna być opcja
     * przywrócenia go na dysk”. Wpis wraca do stanu lokalnego, a kolejka wysyła ten sam plik
     * pod to samo `mid` — bez tworzenia drugiego nagrania.
     */
    suspend fun reuploadMissingAudio(meetingId: String): String = withContext(Dispatchers.IO) {
        val row = db.fileDao().one(meetingId, FileRole.AUDIO.name)
            ?: return@withContext "Brak wpisu nagrania przy tym spotkaniu."
        val candidates = listOfNotNull(
            row.localPath,
            File(filesDir(), "$meetingId.m4a").absolutePath,
            row.driveFileId?.let { File(File(filesDir(), "pins"), "$it.m4a").absolutePath }
        )
        val path = candidates.firstOrNull { File(it).exists() }
            ?: return@withContext "Nie ma lokalnej kopii nagrania — nie ma czego wysłać na Dysk."
        db.fileDao().upsert(
            row.copy(
                localPath = path,
                origin = "LOCAL",
                absent = false
            )
        )
        queue.enqueueAudioUpload(meetingId, path)
        DriveSyncScheduler.syncNow(appContext)
        RecLog.event("reupload.begin", "mid=$meetingId path=${File(path).name}")
        "Wysyłam nagranie na Dysk — plik wróci pod to samo spotkanie."
    }

    /** Usunięcie dowolnego folderu z przeglądarki (walidacja: słowo `delete` + checkbox w UI). */
suspend fun trashFolderOnRequest(entry: FolderEntry, typedWord: String): TrashResult =
    withContext(Dispatchers.IO) { folderBrowser.trashOnRequest(entry.id, entry.name, typedWord) }

suspend fun countFolderChildren(entry: FolderEntry): Int? =
    withContext(Dispatchers.IO) { folderBrowser.countChildren(entry.id) }

suspend fun trashLibraryFolder(entry: FolderEntry, typedName: String): String? =
        withContext(Dispatchers.IO) { folderBrowser.trashIfEmpty(entry.id, entry.name, typedName) }

    suspend fun accountInfo(): DriveAccount? = withContext(Dispatchers.IO) {
        try {
            client.about()
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            null
        }
    }

    // ------------------------------------------------------------- synchronizacja

    /**
     * Odświeżenie biblioteki: stan spotkań z `appDataFolder`, potem foldery dni
     * (nowe TXT/PDF z komputera, zmiany nazw, kosz). Pusty albo niepełny wynik
     * nigdy nie usuwa wpisów.
     */
    suspend fun refreshLibrary(): Boolean {
        if (!isConfigured || !hasToken) return false
        val rootId = settings.rootFolderId ?: return false
        _busy.value = true
        return withContext(Dispatchers.IO) {
            try {
                auth.token()
                // Po restarcie z zapisanym tokenem uzupełniamy tożsamość konta,
                // żeby biblioteki dwóch kont się nie mieszały.
                if (settings.accountId.isNullOrBlank()) auth.loadAccount()
                val accountId = settings.accountId
                val meetings = if (!accountId.isNullOrBlank()) {
                    db.meetingDao().forAccount(accountId)
                } else {
                    db.meetingDao().observeAll().first()
                }
                var linked = 0
                for (meeting in meetings.take(MAX_MEETINGS_PER_REFRESH)) {
                    if (meeting.dayFolderId == null && meeting.baseName == null) continue
                    val result = scanner.refreshMeeting(meeting)
                    if (result.linked) linked++
                }
                val mergedMap = runCatching { scanner.mergeDayDuplicates(rootId) }
                    .getOrDefault(emptyMap())
                if (mergedMap.isNotEmpty()) {
                    // Spotkania wskazujące na scalony duplikat muszą przejść na folder
                    // kanoniczny, inaczej szukanie TXT/PDF trafia do folderu w koszu.
                    db.meetingDao().all().forEach { meeting ->
                        val fixed = mergedMap[meeting.dayFolderId] ?: return@forEach
                        db.meetingDao().update(meeting.copy(dayFolderId = fixed))
                    }
                }
                val mergedDays = mergedMap.size
                val imported = importFromDrive()
                val remote = appData.applyToLocal()
                _lastMessage.value = when {
                    mergedDays > 0 -> "Scalono $mergedDays zduplikowanych folderów dnia."
                    imported.imported > 0 -> "Pobrano ${imported.imported} spotkań z Dysku."
                    remote.conflicts > 0 -> "Odświeżono. ${remote.conflicts} spotkań ma konflikt do rozstrzygnięcia."
                    linked > 0 -> "Odświeżono bibliotekę. Nowe pliki: $linked."
                    else -> "Biblioteka aktualna."
                }
                true
            } catch (e: DriveException.Auth) {
                auth.markNeedsReconnect(
                    "Dostęp do Dysku wygasł. Połącz konto ponownie, żeby wznowić synchronizację."
                )
                _lastMessage.value = e.message
                false
            } catch (e: DriveException) {
                _lastMessage.value = e.message
                false
            } catch (t: Throwable) {
                _lastMessage.value = "Nie udało się odświeżyć biblioteki: ${t.message}"
                false
            } finally {
                _busy.value = false
            }
        }
    }

    /** Wysyła wszystko, co czeka w kolejce. */
    suspend fun uploadPending(): Boolean {
        if (!isConfigured || !hasToken) return false
        _busy.value = true
        return withContext(Dispatchers.IO) {
            try {
                auth.token()
                val report = queue.processDue()
                if (report.needsReconnect) {
                    auth.markNeedsReconnect(
                        "Dostęp do Dysku wygasł. Połącz konto ponownie, żeby dokończyć wysyłkę."
                    )
                }
                report.message?.let { _lastMessage.value = it }
                report.failed == 0
            } catch (e: DriveException.Auth) {
                auth.markNeedsReconnect(
                    "Dostęp do Dysku wygasł. Połącz konto ponownie, żeby dokończyć wysyłkę."
                )
                false
            } catch (e: DriveException) {
                _lastMessage.value = e.message
                false
            } finally {
                _busy.value = false
            }
        }
    }

    // ------------------------------------------------------------- skan i łączenie

    suspend fun scanDayFolder(date: String): LibraryScanner.DayScan = withContext(Dispatchers.IO) {
        val rootId = settings.rootFolderId
            ?: return@withContext LibraryScanner.DayScan(
                date,
                null,
                emptyList(),
                false,
                "Nie wybrano folderu biblioteki."
            )
        scanner.scanDay(date, rootId, createIfMissing = false)
    }

    /**
     * Wciąga spotkania z Dysku: foldery dni → pliki → brakujące wpisy w bazie.
     *
     * Bez tego drugie urządzenie ma pustą szufladę: [refreshLibrary] odświeża
     * wyłącznie wpisy już istniejące lokalnie, a scalanie stanów z `appDataFolder`
     * kończy się natychmiast, gdy lokalna baza jest pusta.
     */
    /**
     * Usuwa spotkanie. `alsoDrive` przenosi pliki na Dysku do kosza; bez tego zostają,
     * ale wpis dostaje tombstone `LOCAL`, żeby import nie wskrzesił go z powrotem.
     * Zwraca komunikat dla użytkownika.
     */
    suspend fun deleteMeeting(meetingId: String, alsoDrive: Boolean): String = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId)
            ?: return@withContext "Nie ma takiego spotkania."
        val files = db.fileDao().forMeeting(meetingId)
        val remoteIds = files.mapNotNull { it.driveFileId }
        var trashed = 0
        var trashFailed = 0
        if (alsoDrive) {
            for (fileId in remoteIds) {
                try {
                    client.trashFile(fileId)
                    trashed++
                } catch (e: DriveException.NotFound) {
                    // już go nie ma — to nie błąd
                } catch (e: DriveException) {
                    trashFailed++
                    RecLog.event("delete.trashFailed", "mid=$meetingId file=$fileId err=${e.message}")
                }
            }
            if (trashFailed > 0 && trashed == 0) {
                return@withContext "Nie udało się usunąć plików z Dysku. Spotkanie zostało na urządzeniu."
            }
        }
        // Pliki lokalne: audio w spots/, pinezki offline.
        val spots = File(filesDir(), "$meetingId.m4a")
        runCatching { if (spots.exists()) spots.delete() }
        val pins = File(filesDir(), "pins")
        files.forEach { file ->
            val id = file.driveFileId ?: return@forEach
            runCatching { File(pins, "$id.m4a").delete() }
        }
        db.withTransaction {
            db.segmentDao().clear(meetingId)
            db.playbackDao().delete(meetingId)
            db.operationDao().deleteForMeeting(meetingId)
            db.fileDao().deleteForMeeting(meetingId)
            db.meetingDao().delete(meetingId)
            db.tombstoneDao().upsert(
                TombstoneEntity(
                    mid = meetingId,
                    driveFileId = files.firstOrNull { it.role == FileRole.AUDIO.name }?.driveFileId,
                    scope = if (alsoDrive) "REMOTE" else "LOCAL",
                    baseName = meeting.baseName
                        ?: files.firstOrNull { it.role == FileRole.AUDIO.name }
                            ?.displayName?.let { scanner.normalizeBase(it) },
                    deletedAt = System.currentTimeMillis()
                )
            )
        }
        RecLog.event("delete.done", "mid=$meetingId alsoDrive=$alsoDrive trashed=$trashed")
        when {
            alsoDrive && trashFailed > 0 ->
                "Usunięto spotkanie; część plików na Dysku nie została przeniesiona do kosza."
            alsoDrive -> "Usunięto spotkanie i przeniesiono pliki na Dysku do kosza."
            else -> "Usunięto spotkanie z tego urządzenia. Pliki na Dysku zostały."
        }
    }

    private fun filesDir(): File = File(appContext.filesDir, "spots")

    /**
     * Spotkania usunięte z tego urządzenia, których pliki **nadal są na Dysku**
     * (`tombstone.scope = LOCAL`).
     *
     * Decyzja właściciela: „usunąłeś wszędzie, to go nie ma” — wpisy `REMOTE`
     * i takie, których plików już nie ma na Dysku, nie trafiają na listę.
     */
    suspend fun deletedOnDevice(): List<DeletedOnDevice> = withContext(Dispatchers.IO) {
        if (!isConfigured || !hasToken) return@withContext emptyList()
        val rootId = settings.rootFolderId ?: return@withContext emptyList()
        val tombstones = db.tombstoneDao().all().filter { it.scope == "LOCAL" }
        if (tombstones.isEmpty()) return@withContext emptyList()
        val byDay = tombstones.groupBy { t ->
            t.baseName?.substringBefore('_')?.takeIf { it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
        }
        val result = mutableListOf<DeletedOnDevice>()
        for ((day, entries) in byDay) {
            val files = try {
                val folderId = if (day == null) null else {
                    client.listAll(
                        DriveQuery.build(
                            DriveQuery.inParents(rootId),
                            DriveQuery.notTrashed(),
                            DriveQuery.folderOnly(),
                            DriveQuery.nameEquals(day)
                        ),
                        pageSize = 5,
                        maxPages = 1
                    ).files.firstOrNull()?.id
                }
                if (folderId == null) emptyList() else client.listAll(
                    DriveQuery.build(DriveQuery.inParents(folderId), DriveQuery.notTrashed()),
                    pageSize = 200,
                    maxPages = 1
                ).files
            } catch (e: DriveException) {
                emptyList()
            }
            for (entry in entries) {
                val mid8 = entry.mid.take(8)
                val match = files.firstOrNull { f ->
                    f.appProperties?.get("mid") == entry.mid ||
                        (entry.baseName != null && f.name.substringBeforeLast('.').trim() == entry.baseName) ||
                        (entry.driveFileId != null && f.id == entry.driveFileId)
                }
                // Tombstone zapisany przy usuwaniu mógł nie mieć nazwy (spotkanie jeszcze się
                // wgrywało) — wtedy nazwę i rozmiar bierzemy z samego pliku na Dysku.
                if (match == null && entry.driveFileId == null) continue
                val audio = files.firstOrNull { f ->
                    (f.appProperties?.get("mid") == entry.mid ||
                        (entry.baseName != null && f.name.startsWith(entry.baseName))) &&
                        f.name.endsWith(".m4a")
                } ?: match?.takeIf { it.name.endsWith(".m4a") }
                // Nazwa z Dysku jest świeższa niż wpis w tombstone: przy zmianie tematu plik
                // został przemianowany już po usunięciu spotkania, więc stary `baseName`
                // nie zawierał tematu („Bez tematu” w liście usuniętych).
                val resolvedName = audio?.name?.let { it.substringBeforeLast('.') }
                    ?: match?.name?.let { it.substringBeforeLast('.') }
                    ?: entry.baseName
                val exists = match != null || audio != null
                if (!exists) continue // plików nie ma już na Dysku — nie pokazujemy
                RecLog.event(
                    "trash.list",
                    "mid=$mid8 base=${entry.baseName} resolved=$resolvedName audio=${audio?.name}"
                )
                result += DeletedOnDevice(
                    mid = entry.mid,
                    title = pl.teczar.szuflada.text.NameBuilder.displayTitle(
                        resolvedName?.let { pl.teczar.szuflada.text.NameBuilder.topicFromBase(it) },
                        resolvedName
                    ),
                    baseName = resolvedName,
                    day = day,
                    sizeBytes = audio?.sizeBytes ?: match?.sizeBytes,
                    deletedAtMs = entry.deletedAt
                )
            }
        }
        result.sortedByDescending { it.deletedAtMs }
    }

    /** Przywraca spotkanie usunięte z urządzenia: kasuje tombstone i importuje pliki z Dysku. */
    suspend fun restoreDeletedOnDevice(mid: String): String = withContext(Dispatchers.IO) {
        val tomb = db.tombstoneDao().byMid(mid)
            ?: return@withContext "Nie znaleziono wpisu usunięcia."
        db.tombstoneDao().delete(mid)
        tomb.baseName?.let { base ->
            db.tombstoneDao().all()
                .filter { it.baseName == base }
                .forEach { db.tombstoneDao().delete(it.mid) }
        }
        RecLog.event("restore.begin", "mid=$mid base=${tomb.baseName}")
        val report = importFromDrive()
        RecLog.event("restore.done", "mid=$mid imported=${report.imported} skipped=${report.skipped}")
        when {
            report.imported > 0 -> "Spotkanie wróciło do szuflady."
            report.skipped > 0 -> "Spotkanie jest już w szufladzie."
            else -> report.message ?: "Nie udało się przywrócić spotkania."
        }
    }

    suspend fun importFromDrive(maxDays: Int = 60): ImportReport = withContext(Dispatchers.IO) {
        if (!isConfigured || !hasToken) {
            return@withContext ImportReport(message = "Brak połączenia z Dyskiem.")
        }
        val rootId = settings.rootFolderId
            ?: return@withContext ImportReport(message = "Nie wybrano folderu biblioteki.")
        var days = 0
        var imported = 0
        var skipped = 0
        var failed = 0
        try {
            auth.token()
            val dayRegex = Regex("""\d{4}-\d{2}-\d{2}""")
            val folders = client.listAll(
                DriveQuery.build(
                    DriveQuery.inParents(rootId),
                    DriveQuery.notTrashed(),
                    DriveQuery.folderOnly()
                ),
                pageSize = 200,
                maxPages = 3
            ).files
                .filter { dayRegex.matches(it.name) }
                .sortedByDescending { it.name }
                .take(maxDays)
            days = folders.size
            if (folders.isEmpty()) {
                return@withContext ImportReport(0, 0, 0, 0, "Brak folderów dni w bibliotece.")
            }
            val tombstones = db.tombstoneDao().all()
            val tombstonedMids = tombstones.map { it.mid }.toSet()
            val tombstonedBases = tombstones.mapNotNull { it.baseName }.toSet()
            val tombstonedFiles = tombstones.mapNotNull { it.driveFileId }.toSet()
            val seenAudioIds = mutableSetOf<String>()
            // Tylko dni wylistowane bez błędu mogą być podstawą do ukrywania wpisów —
            // inaczej chwilowy błąd sieci wyglądałby jak „pliku nie ma na Dysku”.
            val scannedDayIds = mutableSetOf<String>()
            // Nazwa dnia jest trwalsza niż identyfikator folderu: po ponownym wskazaniu
            // biblioteki stare wpisy mają nieaktualne `dayFolderId` i nigdy nie trafiały
            // do sprzątania (zostawały jako „Nagranie usunięte z Dysku”).
            val scannedDayNames = mutableSetOf<String>()
            val localMeetings = db.meetingDao().all()
            val knownBaseNames = localMeetings.mapNotNull { it.baseName }.toMutableSet()
            val byBaseName = localMeetings.mapNotNull { m -> m.baseName?.let { it to m } }.toMap().toMutableMap()
            val knownAudioIds = db.fileDao().allByRole(FileRole.AUDIO.name)
                .mapNotNull { it.driveFileId }.toMutableSet()
            val zoneId = ZoneId.systemDefault().id
            for (day in folders) {
                val listing = scanner.listFolder(day.id)
                // Dzień policzony jako sprawdzony tylko wtedy, gdy listowanie się udało
                // (także puste — wtedy wszystkie pliki z niego zniknęły).
                if (listing.message == null) {
                    scannedDayIds += day.id
                    scannedDayNames += day.name
                }
                if (listing.files.isEmpty()) {
                    if (listing.message != null) failed++
                    continue
                }
                for (pair in scanner.pair(listing.files)) {
                    val base = scanner.normalizeBase(pair.audio.name)
                    // Tożsamość z metadanych pliku. `mid` jest ten sam na każdym urządzeniu,
                    // więc import nie tworzy drugiego spotkania dla tego samego nagrania.
                    // Pliki bez metadanych (starsze) dostają identyfikator lokalny.
                    val remoteMid = pair.audio.appProperties["mid"]?.takeIf { it.isNotBlank() }
                    RecLog.event("import.file", "base=$base mid=${remoteMid ?: "-"}")
                    val knownByMid = remoteMid?.let { db.meetingDao().byId(it) } 
                    if (knownByMid != null) {
                        // Spotkanie znane, ale nazwa mogła się zmienić na innym urządzeniu.
                        // Tożsamość trzyma `mid`, więc tu tylko dosynchronizowujemy nazwę.
                        val remoteTopic = pl.teczar.szuflada.text.NameBuilder.topicFromBase(base)
                        // Zmiana nazwy wisi w kolejce → nazwa na Dysku jest jeszcze stara.
                        // Nadpisanie tematu z pliku cofnęłoby ją, a plan APPLY_TOPIC policzyłby
                        // nazwę z cofniętego tematu i nic by nie przemianował.
                        val pendingRename = runCatching {
                            db.operationDao().pendingTopicRenames(knownByMid.id) > 0
                        }.getOrDefault(false)
                        when (ImportRenameRule.decide(
                            pendingRename = pendingRename,
                            knownBase = knownByMid.baseName,
                            knownDayFolderId = knownByMid.dayFolderId,
                            knownTopic = knownByMid.topic,
                            remoteBase = base,
                            remoteDayFolderId = day.id,
                            remoteTopic = remoteTopic
                        )) {
                            ImportRenameRule.Decision.APPLY -> {
                                db.meetingDao().update(
                                    knownByMid.copy(
                                        baseName = base,
                                        dayFolderId = day.id,
                                        topic = remoteTopic ?: knownByMid.topic,
                                        topicMode = if (remoteTopic != null)
                                            pl.teczar.szuflada.data.TopicMode.USER.name
                                        else knownByMid.topicMode,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                RecLog.event("import.renamed", "mid=$remoteMid base=$base")
                            }
                            ImportRenameRule.Decision.DAY_FOLDER_ONLY ->
                                db.meetingDao().update(knownByMid.copy(dayFolderId = day.id))
                            ImportRenameRule.Decision.NONE -> Unit
                        }
                    }
                    // Pliki bez `mid` (starsze) rozpoznajemy po identyfikatorze na Dysku.
                    seenAudioIds += pair.audio.id
                    val tombstoned = (remoteMid != null && remoteMid in tombstonedMids) ||
                        pair.audio.id in tombstonedFiles || base in tombstonedBases
                    if (tombstoned) {
                        // Usunięte lokalnie — plik na Dysku nie może wskrzesić wpisu.
                        skipped++
                        continue
                    }
                    if (knownByMid != null || pair.audio.id in knownAudioIds || base in knownBaseNames) {
                        // Wcześniej zaimportowane wpisy mają czas z nazwy (0 lub pełna
                        // minuta). Rozmiar audio daje dokładniejszą wartość — poprawiamy.
                        val current = byBaseName[base]
                        val sizeMs = pair.audio.sizeBytes?.let { it / 8 } ?: 0L
                        if (current != null && sizeMs > 0 && current.durationMs != sizeMs) {
                            db.meetingDao().update(
                                current.copy(
                                    durationMs = sizeMs,
                                    endUtcMs = current.startUtcMs + sizeMs,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            byBaseName[base] = current.copy(durationMs = sizeMs)
                        }
                        skipped++
                        continue
                    }
                    val window = parseWindow(base, zoneId)
                    if (window == null) {
                        failed++
                        continue
                    }
                    // Nazwa pliku ma dokładność minuty, więc przy krótkich nagraniach
                    // dawała 00:00 albo 01:00. Audio jest stałym 64 kb/s mono,
                    // więc rozmiar pliku przelicza się wprost na czas.
                    val sizeMs = pair.audio.sizeBytes?.let { it / 8 } ?: 0L
                    val durationMs = if (sizeMs > 0) sizeMs else window.second - window.first
                    val id = remoteMid ?: UUID.randomUUID().toString()
                    val now = System.currentTimeMillis()
                    db.meetingDao().upsert(
                        MeetingEntity(
                            id = id,
                            accountId = settings.accountId,
                            rootFolderId = rootId,
                            startUtcMs = window.first,
                            endUtcMs = window.first + durationMs,
                            zoneId = zoneId,
                            localStartDate = day.name,
                            durationMs = durationMs.coerceAtLeast(0L),
                            topic = pl.teczar.szuflada.text.NameBuilder.topicFromBase(base),
                            topicMode = if (pl.teczar.szuflada.text.NameBuilder.topicFromBase(base) != null)
                                pl.teczar.szuflada.data.TopicMode.USER.name else "NONE",
                            interrupted = false,
                            createdAt = now,
                            updatedAt = now,
                            baseName = base,
                            dayFolderId = day.id,
                            summaryFileId = null,
                            // Rodzaj jedzie w `appProperties` pliku: brak wartości = spotkanie,
                            // żeby nagrania sprzed tej wersji nie stały się rozmowami.
                            kind = pair.audio.appProperties["kind"]
                                ?.takeIf { it == pl.teczar.szuflada.data.MeetingKind.CALL.name }
                                ?: pl.teczar.szuflada.data.MeetingKind.MEETING.name,
                            voip = pair.audio.appProperties["voip"] == "1"
                        )
                    )
                    linkImported(id, pair.audio, FileRole.AUDIO, day.id, now)
                    pair.txt?.let { linkImported(id, it, FileRole.TXT, day.id, now) }
                    pair.pdf?.let { linkImported(id, it, FileRole.PDF, day.id, now) }
                    knownBaseNames += base
                    knownAudioIds += pair.audio.id
                    imported++
                }
            }
            // Plik zniknął z Dysku (usunięty tu albo na innym urządzeniu) — oznacz wpis.
            // Tylko w zakresie skanowanych dni; brak potwierdzenia nie kasuje danych.
            val sweepNow = System.currentTimeMillis()
            var hiddenNow = 0
            val cutoff = sweepNow - maxDays * 24L * 3600_000L
            // Foldery dni widziane na Dysku w tym przebiegu. Gdy listowanie się udało i nie
            // ucięło listy do maxDays, brak nazwy dnia znaczy, że folder zniknął z Dysku —
            // wtedy wpis z niego jest „sprawdzony” (nie ma czego szukać). Bez tego wpisy bez
            // kopii lokalnej wisiały w bibliotece na zawsze jako „Nagranie usunięte z Dysku”
            // (sweep.keep … checked=false … hidden=null).
            val dayNamesOnDrive = folders.map { it.name }.toSet()
            val folderListComplete = folders.size < maxDays
            var missingNow = 0
            runCatching {
                val allRows = db.meetingDao().all()
                RecLog.event("sweep.start", "rows=${allRows.size} scannedDays=${scannedDayNames.size} seen=${seenAudioIds.size}")
                allRows
                    .filter { it.startUtcMs >= cutoff }
                    .forEach { m ->
                        val audio = db.fileDao().one(m.id, FileRole.AUDIO.name) ?: return@forEach
                        val remote = audio.driveFileId ?: return@forEach
                        val missing = remote !in seenAudioIds
                        // Ukrywamy tylko wpisy bez ŻADNEJ kopii: nie ma pliku na Dysku i nie ma
                        // kopii lokalnej. Rekordu nie kasujemy, żeby plik przywrócony z kosza
                        // Dysku wrócił razem z tytułem i pozycją odsłuchu. Sprawdzamy to PRZED
                        // wyjściem „brak zmiany w pliku”, bo wpis bywa już oznaczony jako absent.
                        val localCopy = audio.localPath?.let { java.io.File(it) }?.takeIf { it.isFile }
                        val dayGone = folderListComplete && m.localStartDate.isNotBlank() &&
                            m.localStartDate !in dayNamesOnDrive
                        val dayChecked = (m.dayFolderId != null && m.dayFolderId in scannedDayIds) ||
                            m.localStartDate in scannedDayNames || dayGone
                        val hide = missing && localCopy == null && dayChecked
                        if (missing && !hide) {
                            // Diagnostyka: dlaczego wpis został, mimo że pliku nie ma na Dysku.
                            RecLog.event(
                                "sweep.keep",
                                "mid=${m.id} day=${m.dayFolderId} checked=$dayChecked " +
                                    "local=${audio.localPath} exists=${localCopy != null} hidden=${m.hiddenAt}"
                            )
                        }
                        if (hide && m.hiddenAt == null) {
                            db.meetingDao().update(m.copy(hiddenAt = sweepNow))
                            hiddenNow++
                            RecLog.event("import.hide", "mid=${m.id} file=$remote")
                        } else if (!missing && m.hiddenAt != null) {
                            db.meetingDao().update(m.copy(hiddenAt = null))
                            hiddenNow++
                            RecLog.event("import.unhide", "mid=${m.id} file=$remote")
                        }
                        if (missing != audio.absent) {
                            db.fileDao().upsert(
                                audio.copy(absent = missing, verifiedAt = if (missing) null else audio.verifiedAt)
                            )
                        }
                        if (missing) {
                            missingNow++
                            RecLog.event("import.missingAudio", "mid=${m.id} file=$remote")
                        }
                    }
            }
            ImportReport(days, imported, skipped, failed, missing = missingNow, hidden = hiddenNow)
        } catch (e: DriveException) {
            ImportReport(days, imported, skipped, failed, e.message)
        } catch (t: Throwable) {
            ImportReport(days, imported, skipped, failed, t.message)
        }
    }

    /** Wpis pliku dla spotkania zaimportowanego z Dysku (audio, TXT, PDF). */
    private suspend fun linkImported(
        meetingId: String,
        file: DriveFile,
        role: FileRole,
        parentId: String,
        now: Long
    ) {
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meetingId,
                role = role.name,
                driveFileId = file.id,
                parentId = parentId,
                version = file.version,
                sizeBytes = file.sizeBytes ?: 0L,
                sha256 = null,
                localPath = null,
                nameMode = NameMode.INHERIT.name,
                displayName = null,
                linkedAt = now,
                verifiedAt = now,
                origin = "DRIVE",
                absent = false
            )
        )
    }

    /** `2026-11-29_21-42_21-43` → (start, end) w milisekundach; null gdy nazwa nie pasuje. */
    private fun parseWindow(baseName: String, zoneId: String): Pair<Long, Long>? {
        val prefix = baseName.substringBefore(NameBuilder.TOPIC_SEPARATOR).trim()
        val parts = prefix.split('_')
        if (parts.size < 3) return null
        val zone = runCatching { ZoneId.of(zoneId) }.getOrNull() ?: return null
        val timeFormat = DateTimeFormatter.ofPattern("HH-mm", Locale.ROOT)
        val day = runCatching { LocalDate.parse(parts[0], DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
            ?: return null
        val startTime = runCatching { LocalTime.parse(parts[1], timeFormat) }.getOrNull() ?: return null
        val endTime = runCatching { LocalTime.parse(parts.last(), timeFormat) }.getOrNull() ?: return null
        val startMs = LocalDateTime.of(day, startTime).atZone(zone).toInstant().toEpochMilli()
        var endMs = LocalDateTime.of(day, endTime).atZone(zone).toInstant().toEpochMilli()
        if (endMs < startMs) endMs = startMs
        return startMs to endMs
    }

    /** Wynik wciągania spotkań z Dysku. */
    data class ImportReport(
        val days: Int = 0,
        val imported: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val message: String? = null,
        val missing: Int = 0,
        /** Ile wpisów ukryto lub odkryto w tym skanie (brak kopii / plik wrócił). */
        val hidden: Int = 0
    )

    /** Automatyczne dołączenie TXT o pełnej nazwie bazowej nagrania (F08). */
    suspend fun autoLinkTxt(meetingId: String): Boolean = autoLinkTxtResult(meetingId).linked

    /** To samo, ale z powodem — ekran spotkania pokazuje go, zanim otworzy ręczny wybór pliku. */
    suspend fun autoLinkTxtResult(meetingId: String): LibraryScanner.LinkResult =
        withContext(Dispatchers.IO) {
            val result = try {
                scanner.autoLink(meetingId, FileRole.TXT.name)
            } catch (e: DriveException) {
                _lastMessage.value = e.message
                return@withContext LibraryScanner.LinkResult(false, null, e.message)
            }
            result.message?.let { _lastMessage.value = it }
            if (result.linked) {
                enqueuePlaybackSync(meetingId)
            }
            result
        }

    suspend fun autoLinkPdf(meetingId: String): Boolean = withContext(Dispatchers.IO) {
        val result = try {
            scanner.autoLink(meetingId, FileRole.PDF.name)
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            return@withContext false
        }
        result.message?.let { _lastMessage.value = it }
        result.linked
    }

    /**
     * Ręczne dołączenie istniejącego pliku (F09): ten sam ID, jeden nowy
     * rodzic, uzgodniona nazwa. Przed zapisem sprawdzamy uprawnienia i kolizję.
     */
    suspend fun moveIntoMeeting(
        fileId: String,
        meetingId: String,
        nameMode: NameMode,
        displayName: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId)
        if (meeting == null) {
            _lastMessage.value = "Nie znaleziono spotkania."
            return@withContext false
        }
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
        if (rootId == null) {
            _lastMessage.value = "Nie wybrano folderu biblioteki."
            return@withContext false
        }
        val remote = try {
            client.getFile(fileId, DriveClient.FILE_FIELDS)
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            return@withContext false
        }
        val role = when (DriveEntryKind.of(remote)) {
            DriveEntryKind.TXT -> FileRole.TXT.name
            DriveEntryKind.PDF -> FileRole.PDF.name
            else -> {
                _lastMessage.value = "Do spotkania można dołączyć tylko plik TXT albo PDF."
                return@withContext false
            }
        }
        val targetFolder = try {
            scanner.ensureDayFolder(rootId, meeting.localStartDate, meeting.dayFolderId)
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            return@withContext false
        }
        val base = DriveNames.baseNameFor(meeting)
        val inherited = DriveNames.fileName(base, role)
        val targetName = when (nameMode) {
            NameMode.INHERIT -> inherited
            NameMode.CUSTOM -> displayName?.let { customName(it, role) } ?: inherited
            NameMode.CURRENT -> remote.name
        }
        if (remote.canEdit == false) {
            _lastMessage.value = "Brak uprawnień do zmiany tego pliku na Dysku."
            return@withContext false
        }
        if (targetName != remote.name) {
            val collision = try {
                client.listFiles(
                    DriveQuery.build(
                        DriveQuery.inParents(targetFolder),
                        DriveQuery.notTrashed(),
                        DriveQuery.nameEquals(targetName)
                    ),
                    pageSize = 5,
                    fields = "files(id,name)"
                ).files.firstOrNull { it.id != fileId }
            } catch (e: DriveException) {
                _lastMessage.value = e.message
                return@withContext false
            }
            if (collision != null) {
                _lastMessage.value = "W folderze dnia jest już plik o nazwie „$targetName”. Wybierz inną nazwę."
                return@withContext false
            }
        }
        val opId = if (targetFolder in remote.parents && targetName == remote.name) {
            queue.enqueueLinkTxt(meetingId, fileId, targetName)
        } else {
            queue.enqueueMove(meetingId, role, fileId, targetFolder, targetName, nameMode.name)
        }
        if (opId.isNotBlank()) queue.processDue()
        enqueuePlaybackSync(meetingId)
        true
    }

    // ------------------------------------------------------------- przypisanie TXT (A10)

    /** Sprawdzenie pliku TXT przed wyborem spotkania: typ, kosz i prawo edycji. */
    suspend fun inspectTxt(candidate: TxtCandidate.Drive): TxtPrepareResult = withContext(Dispatchers.IO) {
        val remote = try {
            client.getFile(candidate.fileId, DriveClient.FILE_FIELDS)
        } catch (_: DriveException.NotFound) {
            return@withContext TxtPrepareResult.Failed(TxtAssignProblem.GONE)
        } catch (e: DriveException) {
            return@withContext TxtPrepareResult.Failed(txtProblem(e), e.message)
        }
        when {
            remote.trashed -> TxtPrepareResult.Failed(TxtAssignProblem.GONE)

            DriveEntryKind.of(remote) != DriveEntryKind.TXT ->
                TxtPrepareResult.Failed(TxtAssignProblem.NOT_TXT, remote.name)

            // Brak prawa edycji musi być widoczny od razu, a nie po nieudanym przeniesieniu.
            remote.canEdit == false ->
                TxtPrepareResult.Failed(TxtAssignProblem.NO_PERMISSION, remote.name)

            else -> TxtPrepareResult.Ready(
                TxtFileInfo(
                    displayName = remote.name.ifBlank { candidate.name },
                    sizeBytes = remote.sizeBytes ?: candidate.sizeBytes ?: 0L,
                    onDrive = true,
                    fileId = remote.id
                )
            )
        }
    }

    /**
     * A10: przypisanie TXT-a z innego folderu Dysku.
     *
     * Plik zachowuje to samo ID, dostaje jednego nowego rodzica (folder dnia spotkania)
     * i uzgodnioną nazwę. Praca idzie przez `MOVE_FILE`, więc powtórzenie po przerwaniu
     * jest bezpieczne: kolejka najpierw sprawdza, czy plik już leży w folderze z właściwą
     * nazwą, i wtedy tylko weryfikuje i zapisuje wpis — bez drugiego rodzica i duplikatu.
     */
    suspend fun assignTxtFromDrive(
        meetingId: String,
        fileId: String,
        mode: TxtNameMode,
        customName: String,
        replaceConfirmed: Boolean
    ): TxtAssignOutcome = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId)
            ?: return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_MEETING)
        val remote = try {
            client.getFile(fileId, DriveClient.FILE_FIELDS)
        } catch (_: DriveException.NotFound) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.GONE)
        } catch (e: DriveException) {
            return@withContext TxtAssignOutcome.Failed(txtProblem(e), e.message)
        }
        if (remote.trashed) return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.GONE)
        if (DriveEntryKind.of(remote) != DriveEntryKind.TXT) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NOT_TXT, remote.name)
        }
        if (remote.canEdit == false) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_PERMISSION, remote.name)
        }

        val existing = db.fileDao().one(meetingId, FileRole.TXT.name)
        if (existing?.driveFileId != null && existing.driveFileId != fileId && !replaceConfirmed) {
            return@withContext TxtAssignOutcome.NeedsReplace(existing.displayName)
        }
        // Jeden TXT ma najwyżej jedno aktywne przypisanie — także między spotkaniami.
        TxtAssignRules.assignmentElsewhere(fileId, meetingId, txtAssignments(fileId))?.let { other ->
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.ALREADY_ASSIGNED, other.title)
        }

        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_LIBRARY)
        val targetFolder = try {
            scanner.ensureDayFolder(rootId, meeting.localStartDate, meeting.dayFolderId)
        } catch (e: DriveException.Forbidden) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_FOLDER_PERMISSION, e.message)
        } catch (e: DriveException) {
            return@withContext TxtAssignOutcome.Failed(txtProblem(e), e.message)
        }
        if (meeting.dayFolderId != targetFolder) {
            db.meetingDao().upsert(meeting.copy(dayFolderId = targetFolder))
        }

        val desired = when (
            val resolved = TxtAssignRules.resolveName(
                mode,
                TxtAssignRules.targetFor(meeting),
                remote.name,
                customName
            )
        ) {
            is TxtNameResult.Ok -> resolved.fileName
            else -> return@withContext TxtAssignOutcome.Failed(
                TxtAssignProblem.NAME_INVALID,
                TxtAssignRules.nameMessage(resolved)
            )
        }
        // Przy potwierdzonej zamianie kolizja z plikiem, który zastępujemy, jest fałszywa:
        // to ten sam transkrypt spotkania, tylko po drugiej stronie przeniesienia.
        val replacedId = existing?.driveFileId?.takeIf { it != fileId && replaceConfirmed }
        collisionName(targetFolder, desired, fileId, replacedId)?.let { taken ->
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NAME_IN_USE, taken)
        }

        // Zaległe przeniesienie przechwyciłoby nowe zlecenie: `enqueue` deduplikuje po typie
        // i nie podmienia opisu dla MOVE_FILE. Usuwamy zlecenia, nie pliki.
        pendingRoleOperations(meetingId, OperationType.MOVE_FILE, FileRole.TXT.name)
            .forEach { db.operationDao().delete(it.operationId) }

        if (replacedId != null) {
            // Zamiana potwierdzona przez człowieka: stara kopia idzie do kosza Dysku PRZED
            // przeniesieniem nowej, bo kolejka i tak odmówiłaby kolizji nazw. Kosz jest
            // odwracalny, a bez tego zamiana tego samego transkryptu była nie do zrobienia.
            runCatching { client.trashFile(replacedId) }
            RecLog.event("txt.replace.trash fid=" + replacedId.take(8))
        }
        val operationId = try {
            queue.enqueueMove(
                meetingId = meetingId,
                role = FileRole.TXT.name,
                driveFileId = fileId,
                targetFolderId = targetFolder,
                newName = desired,
                nameMode = mode.name
            )
        } catch (t: Throwable) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.QUEUE_FAILED, t.message)
        }
        queue.processDue()
        finishTxtOperation(meetingId, operationId, desired, expectedFileId = fileId)
    }

    /**
     * A10: TXT udostępniony z innej aplikacji. Taki plik nie ma ID na Dysku, więc trafia
     * do folderu dnia jako nowy obiekt — ekran mówi o tym wprost przed potwierdzeniem.
     */
    suspend fun uploadSharedTxt(
        meetingId: String,
        localFile: File,
        mode: TxtNameMode,
        customName: String,
        replaceConfirmed: Boolean
    ): TxtAssignOutcome = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId)
            ?: return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_MEETING)
        if (!localFile.isFile || localFile.length() == 0L) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.COPY_FAILED)
        }
        val existing = db.fileDao().one(meetingId, FileRole.TXT.name)
        val replacing = existing?.driveFileId != null
        if (replacing && !replaceConfirmed) {
            return@withContext TxtAssignOutcome.NeedsReplace(existing?.displayName)
        }
        val rootId = meeting.rootFolderId ?: settings.rootFolderId
            ?: return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_LIBRARY)
        val targetFolder = try {
            scanner.ensureDayFolder(rootId, meeting.localStartDate, meeting.dayFolderId)
        } catch (e: DriveException.Forbidden) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NO_FOLDER_PERMISSION, e.message)
        } catch (e: DriveException) {
            return@withContext TxtAssignOutcome.Failed(txtProblem(e), e.message)
        }
        if (meeting.dayFolderId != targetFolder) {
            db.meetingDao().upsert(meeting.copy(dayFolderId = targetFolder))
        }
        val desired = when (
            val resolved = TxtAssignRules.resolveName(
                mode,
                TxtAssignRules.targetFor(meeting),
                localFile.name,
                customName
            )
        ) {
            is TxtNameResult.Ok -> resolved.fileName
            else -> return@withContext TxtAssignOutcome.Failed(
                TxtAssignProblem.NAME_INVALID,
                TxtAssignRules.nameMessage(resolved)
            )
        }
        collisionName(targetFolder, desired, exceptId = null)?.let { taken ->
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.NAME_IN_USE, taken)
        }
        pendingRoleOperations(meetingId, OperationType.UPLOAD_TXT, FileRole.TXT.name)
            .forEach { db.operationDao().delete(it.operationId) }

        val operationId = try {
            queue.enqueueTxtUpload(
                meetingId = meetingId,
                localPath = localFile.absolutePath,
                displayName = desired,
                nameMode = mode.name,
                newFileId = true
            )
        } catch (t: Throwable) {
            return@withContext TxtAssignOutcome.Failed(TxtAssignProblem.QUEUE_FAILED, t.message)
        }
        queue.processDue()
        val outcome = finishTxtOperation(meetingId, operationId, desired, expectedFileId = null)
        if (outcome is TxtAssignOutcome.Done) releaseSharedTxt(meetingId, localFile)
        outcome
    }

    /** Stan operacji po wykonaniu: sukces tylko po potwierdzonym wpisie, nie po samym zleceniu. */
    private suspend fun finishTxtOperation(
        meetingId: String,
        operationId: String,
        desiredName: String,
        expectedFileId: String?
    ): TxtAssignOutcome {
        val operation = db.operationDao().byId(operationId)
            ?: return TxtAssignOutcome.Queued(
                "Zlecenie przeniesienia zniknęło z kolejki. Sprawdź plik na Dysku."
            )
        return when (operation.stage) {
            OperationStage.DONE -> {
                val row = db.fileDao().one(meetingId, FileRole.TXT.name)
                if (row?.driveFileId == null || (expectedFileId != null && row.driveFileId != expectedFileId)) {
                    TxtAssignOutcome.Failed(
                        TxtAssignProblem.MOVE_FAILED,
                        "Brak potwierdzonego wpisu pliku po operacji na Dysku."
                    )
                } else {
                    RecLog.event(
                        "txt.assign.done id=" + meetingId.take(8) +
                            " fid=" + row.driveFileId.take(8) +
                            " name=" + desiredName
                    )
                    TxtAssignOutcome.Done(desiredName)
                }
            }

            OperationStage.FAILED -> TxtAssignOutcome.Failed(
                if (operation.type == OperationType.UPLOAD_TXT) {
                    TxtAssignProblem.UPLOAD_FAILED
                } else {
                    TxtAssignProblem.MOVE_FAILED
                },
                operation.lastError
            )

            else -> TxtAssignOutcome.Queued(
                "Zlecenie czeka w kolejce (na przykład brak sieci). Plik zmieni się dopiero " +
                    "po wykonaniu operacji — zajrzyj tu ponownie po połączeniu."
            )
        }
    }

    private suspend fun txtAssignments(fileId: String): List<TxtAssignment> =
        db.fileDao().byDriveId(fileId).mapNotNull { row ->
            if (row.role != FileRole.TXT.name || row.absent) return@mapNotNull null
            val meeting = db.meetingDao().byId(row.meetingId) ?: return@mapNotNull null
            TxtAssignment(
                meetingId = row.meetingId,
                title = NameBuilder.displayTitle(meeting.topic, meeting.baseName),
                fileId = fileId
            )
        }

    private suspend fun pendingRoleOperations(
        meetingId: String,
        type: String,
        role: String
    ): List<pl.teczar.szuflada.data.OperationEntity> = db.operationDao().pending().filter {
        it.meetingId == meetingId && it.type == type &&
            runCatching { JSONObject(it.payloadJson).optString("role") }.getOrDefault("") == role
    }

    /** Nazwa pliku, który już zajmuje to miejsce w folderze docelowym. */
    private suspend fun collisionName(
        folderId: String,
        name: String,
        exceptId: String?,
        alsoExceptId: String? = null
    ): String? {
        val files = try {
            client.listFiles(
                DriveQuery.build(
                    DriveQuery.inParents(folderId),
                    DriveQuery.notTrashed(),
                    DriveQuery.nameEquals(name)
                ),
                pageSize = 5,
                fields = "files(id,name)"
            ).files
        } catch (_: DriveException) {
            // Kolizję i tak sprawdzi kolejka przed przeniesieniem — tu tylko podpowiedź.
            return null
        }
        return files.firstOrNull { it.id != exceptId && it.id != alsoExceptId }?.name
    }

    private fun txtProblem(e: DriveException): TxtAssignProblem = when (e) {
        is DriveException.Forbidden -> TxtAssignProblem.NO_PERMISSION
        is DriveException.Auth -> TxtAssignProblem.AUTH
        is DriveException.NotFound -> TxtAssignProblem.GONE
        is DriveException.Conflict -> TxtAssignProblem.NAME_IN_USE
        is DriveException.Transient -> TxtAssignProblem.MOVE_FAILED
        is DriveException.Other -> TxtAssignProblem.MOVE_FAILED
    }

    private suspend fun releaseSharedTxt(meetingId: String, localFile: File) {
        val row = db.fileDao().one(meetingId, FileRole.TXT.name) ?: return
        if (row.localPath != localFile.absolutePath) return
        // Usuwamy wyłącznie kopię roboczą z katalogu `txt` — nigdy pliku użytkownika.
        val insideTxt = runCatching {
            localFile.canonicalPath.startsWith(File(context.filesDir, "txt").canonicalPath)
        }.getOrDefault(false)
        if (!insideTxt) return
        localFile.delete()
        db.fileDao().upsert(row.copy(localPath = null))
    }

    private fun customName(raw: String, role: String): String {
        val trimmed = DriveNames.sanitizeTopic(raw.trim())
        val extension = DriveNames.extensionFor(role)
        return if (extension.isNotEmpty() && trimmed.endsWith(".$extension", ignoreCase = true)) {
            trimmed
        } else {
            "$trimmed.$extension"
        }
    }

    /** Zmiana tematu: nowe nazwy audio, podsumowania i załączników dziedziczonych. */
    suspend fun applyTopic(meetingId: String) = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId) ?: return@withContext
        val base = DriveNames.baseNameFor(meeting)
        val rows = db.fileDao().forMeeting(meetingId)
        val plan = JSONArray()
        for (row in rows) {
            val fileId = row.driveFileId ?: continue
            val target = when (row.nameMode) {
                NameMode.INHERIT.name -> DriveNames.fileName(base, row.role)
                NameMode.CUSTOM.name -> row.displayName ?: continue
                else -> continue
            }
            if (target == row.displayName) continue
            plan.put(
                JSONObject()
                    .put("role", row.role)
                    .put("fileId", fileId)
                    .put("name", target)
                    .put("nameMode", row.nameMode)
            )
        }
        db.meetingDao().setTopic(
            meetingId,
            meeting.topic,
            meeting.topicMode,
            base,
            System.currentTimeMillis()
        )
        pl.teczar.szuflada.rec.RecLog.event(
            "topic.apply id=" + meetingId.take(8) + " base=" + base.take(28) +
                " rows=" + rows.size + " plan=" + plan.length() +
                " modes=" + rows.joinToString(",") { it.role + ":" + it.nameMode }
        )
        if (plan.length() > 0) {
            // Plan zapisany w operacji przed pierwszą zmianą zdalną.
            queue.enqueueApplyTopic(meetingId, base, plan)
        }
        pluginScopeLaunch { queue.processDue() }
        enqueuePlaybackSync(meetingId)
    }

    private fun enqueuePlaybackSync(meetingId: String) {
        scope.launch { runCatching { queue.enqueuePlaybackSync(meetingId) } }
    }

    private fun pluginScopeLaunch(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    // ------------------------------------------------------------- offline

    private fun pinsDir(): File = File(appContext.filesDir, "pins").apply { mkdirs() }

    fun pinFile(driveFileId: String): File = File(pinsDir(), "$driveFileId.m4a")

    override fun isPinned(driveFileId: String): Boolean = pinFile(driveFileId).exists()

    override fun isReading(meetingId: String): Boolean = synchronized(readers) {
        (readers[meetingId] ?: 0) > 0
    }

    /** Pełny zweryfikowany plik audio na tym urządzeniu, jeśli jest przypięty. */
    suspend fun pinnedAudio(meetingId: String): File? {
        val row = db.fileDao().one(meetingId, FileRole.AUDIO.name) ?: return null
        val fileId = row.driveFileId ?: return null
        val pin = pinFile(fileId)
        return if (pin.isFile && pin.length() > 0) pin else null
    }

    /**
     * Zachowaj offline: pobiera pełny plik, weryfikuje SHA-256 i atomowo
     * podmienia `<fileId>.m4a`. Przypięcie podczas wysyłki korzysta z kopii
     * roboczej, więc nie traci danych, gdy Dysk jeszcze nie ma pliku.
     */
    suspend fun pin(meetingId: String): Boolean = withContext(Dispatchers.IO) {
        val row = db.fileDao().one(meetingId, FileRole.AUDIO.name) ?: return@withContext false
        val fileId = row.driveFileId
        if (fileId.isNullOrBlank()) {
            _lastMessage.value = "Nagranie nie ma jeszcze identyfikatora na Dysku. Spróbuj po wysyłce."
            return@withContext false
        }
        val target = pinFile(fileId)
        val expected = row.sha256 ?: row.localPath?.let { path -> File(path).takeIf(File::isFile)?.let { DriveDigest.sha256(it) } }
        if (target.isFile && target.length() > 0) {
            if (expected == null || DriveDigest.sha256(target).equals(expected, ignoreCase = true)) {
                return@withContext true
            }
            target.delete()
        }
        val temp = File(pinsDir(), "$fileId.m4a.part")
        val sha = try {
            client.downloadTo(fileId, temp, row.sizeBytes.takeIf { it > 0 }).second
        } catch (_: DriveException.NotFound) {
            // Plik nie jest jeszcze na Dysku — zachowujemy kopię roboczą jako pin.
            val local = row.localPath?.let(::File)
            if (local == null || !local.isFile) {
                _lastMessage.value = "Nagranie nie jest jeszcze na Dysku i nie ma kopii lokalnej."
                return@withContext false
            }
            local.copyTo(temp, overwrite = true)
            DriveDigest.sha256(temp)
        } catch (e: DriveException) {
            // Komunikat ogólny („zmiany wyślą się później") nie pasuje do pobierania kopii.
            _lastMessage.value = when (e) {
                is DriveException.Transient -> if (e.status == null)
                    "Brak połączenia z internetem — kopię offline pobierzesz dopiero przy sieci."
                else "Dysk chwilowo niedostępny (${e.status}). Spróbuj za chwilę."
                is DriveException.Auth -> "Sesja Google wygasła. Połącz Dysk ponownie w Ustawieniach."
                is DriveException.Forbidden -> "Brak dostępu do nagrania na Dysku."
                else -> "Nie udało się pobrać kopii: " + (e.message ?: "nieznany błąd")
            }
            temp.delete()
            return@withContext false
        }
        val verified = expected?.equals(sha, ignoreCase = true) ?: runCatching {
            client.sha256Of(fileId).equals(sha, ignoreCase = true)
        }.getOrDefault(false)
        if (!verified) {
            _lastMessage.value = "Suma SHA-256 pobranego nagrania jest niezgodna. Kopia nie została zachowana."
            temp.delete()
            return@withContext false
        }
        if (!moveAtomically(temp, target)) {
            _lastMessage.value = "Nie udało się zapisać kopii offline."
            temp.delete()
            return@withContext false
        }
        // Wpis musi to zauważyć: bez zmiany `origin`/`localPath` lista nigdy nie pokaże
        // „Pobrano offline", a karta dalej proponuje odtwarzanie z Dysku.
        runCatching {
            db.fileDao().upsert(
                row.copy(origin = "PIN", localPath = target.absolutePath)
            )
        }
        _lastMessage.value = "Nagranie zachowane offline."
        true
    }

    /** Usuwa kopię offline tylko po potwierdzeniu, że plik jest na Dysku. */
    suspend fun unpin(meetingId: String): Boolean = withContext(Dispatchers.IO) {
        if (isReading(meetingId)) {
            _lastMessage.value = "Nagranie jest teraz odtwarzane. Zatrzymaj odtwarzanie i spróbuj ponownie."
            return@withContext false
        }
        val row = db.fileDao().one(meetingId, FileRole.AUDIO.name) ?: return@withContext false
        val fileId = row.driveFileId
        if (fileId.isNullOrBlank()) return@withContext false
        val remote = try {
            client.getFile(fileId, "id,trashed,size")
        } catch (e: DriveException) {
            _lastMessage.value = "Nie można potwierdzić, że nagranie jest na Dysku. Kopia pozostaje. " +
                (e.message ?: "")
            return@withContext false
        }
        if (remote.trashed) {
            _lastMessage.value = "Nagranie jest w koszu Dysku. Kopia pozostaje, żeby nie utracić jedynej zawartości."
            return@withContext false
        }
        val pin = pinFile(fileId)
        File(pinsDir(), "$fileId.m4a.part").delete()
        val removed = !pin.exists() || pin.delete()
        if (removed) {
            // Wpis wraca do stanu „na Dysku", inaczej lista dalej pokazywałaby kopię offline.
            runCatching {
                db.fileDao().upsert(row.copy(origin = "DRIVE", localPath = null))
            }
        }
        _lastMessage.value = if (removed) "Usunięto kopię offline z tego urządzenia." else "Nie udało się usunąć kopii."
        removed
    }

    /** Plik audio do odtwarzania: najpierw kopia offline, potem robocza. */
    suspend fun acquireLocalAudio(meetingId: String): File? {
        val pin = pinnedAudio(meetingId)
        val row = db.fileDao().one(meetingId, FileRole.AUDIO.name)
        val working = row?.localPath?.let(::File)?.takeIf { it.isFile }
        val chosen = pin ?: working ?: return null
        synchronized(readers) { readers[meetingId] = (readers[meetingId] ?: 0) + 1 }
        return chosen
    }

    fun releaseLocalAudio(meetingId: String) {
        synchronized(readers) {
            val current = readers[meetingId] ?: return
            if (current <= 1) readers.remove(meetingId) else readers[meetingId] = current - 1
        }
    }

    /** Strumień z Dysku z nagłówkiem Range — używany przez własne DataSource Media3. */
    suspend fun openStream(fileId: String, rangeStart: Long): InputStream =
        withContext(Dispatchers.IO) { client.openMediaStream(fileId, rangeStart) }

    /** Pobiera PDF spotkania do pamięci podręcznej i zwraca lokalny plik dla PdfRenderer. */
    suspend fun fetchPdfLocal(meetingId: String): File? = withContext(Dispatchers.IO) {
        val row = db.fileDao().one(meetingId, FileRole.PDF.name) ?: return@withContext null
        val fileId = row.driveFileId ?: return@withContext null
        if (row.absent) {
            _lastMessage.value = "Notatka PDF nie jest już dostępna na Dysku. Korzystam z kopii, jeśli istnieje."
        }
        val dir = File(appContext.cacheDir, "pdf").apply { mkdirs() }
        // Wersja w nazwie: podmiana treści w miejscu (to samo id, nowa wersja) nie może
        // dostać starej kopii z cache.
        val target = File(dir, LocalCacheNames.forContent(fileId, row.version, row.sizeBytes, "pdf"))
        if (target.isFile && (row.sizeBytes <= 0L || target.length() == row.sizeBytes)) return@withContext target
        val temp = File(dir, target.name + ".part")
        val result = try {
            client.downloadTo(fileId, temp, row.sizeBytes.takeIf { it > 0 })
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            temp.delete()
            return@withContext null
        }
        if (row.sha256 != null && !row.sha256.equals(result.second, ignoreCase = true)) {
            _lastMessage.value = "Suma SHA-256 notatki PDF jest niezgodna. Plik nie został zapisany."
            temp.delete()
            return@withContext null
        }
        moveAtomically(temp, target)
        target
    }

    /**
     * Treść przypisanego TXT — z pliku lokalnego albo pobrana z Dysku i zapisana
     * w prywatnym katalogu. `null` oznacza brak dostępu; indeks nie jest wtedy kasowany.
     */
    suspend fun readTxt(meetingId: String): String? = withContext(Dispatchers.IO) {
        val row = db.fileDao().one(meetingId, FileRole.TXT.name) ?: return@withContext null
        val local = row.localPath?.let { File(it) }
        if (local != null && local.isFile && local.length() > 0) {
            return@withContext runCatching { local.readText(Charsets.UTF_8) }.getOrNull()
        }
        val fileId = row.driveFileId ?: return@withContext null
        val dir = File(appContext.filesDir, "txt").apply { mkdirs() }
        val target = File(dir, LocalCacheNames.forContent(fileId, row.version, row.sizeBytes, "txt"))
        if (target.isFile && target.length() > 0) {
            return@withContext runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
        }
        val temp = File(dir, target.name + ".part")
        try {
            client.downloadTo(fileId, temp, row.sizeBytes.takeIf { it > 0 })
        } catch (e: DriveException) {
            _lastMessage.value = e.message
            temp.delete()
            return@withContext null
        }
        if (!moveAtomically(temp, target)) {
            temp.delete()
            return@withContext null
        }
        runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
    }

    /**
     * Zapisuje podsumowanie lokalnie i kolejkuje wysyłkę. Podsumowanie powstaje
     * bez sieci; po odzyskaniu połączenia trafia do folderu dnia.
     */
    suspend fun writeLocalSummary(meetingId: String, markdown: String): File? = withContext(Dispatchers.IO) {
        val meeting = db.meetingDao().byId(meetingId) ?: return@withContext null
        val dir = File(appContext.filesDir, "summaries").apply { mkdirs() }
        val target = File(dir, "$meetingId.podsumowanie.md")
        val temp = File(dir, "$meetingId.podsumowanie.md.tmp")
        temp.writeText(markdown, Charsets.UTF_8)
        if (!moveAtomically(temp, target)) {
            _lastMessage.value = "Nie udało się zapisać podsumowania."
            return@withContext null
        }
        val now = System.currentTimeMillis()
        val existing = db.fileDao().one(meetingId, FileRole.SUMMARY.name)
        // Plik podsumowania usunięty z Dysku (absent) ma martwe id — nie może być celem
        // wysyłki. Zdejmujemy wskazanie, a kolejka zarezerwuje nowy identyfikator.
        val dead = existing?.absent == true
        if (dead) db.meetingDao().setSummaryFileId(meetingId, null)
        db.fileDao().upsert(
            MeetingFileEntity(
                meetingId = meetingId,
                role = FileRole.SUMMARY.name,
                driveFileId = if (dead) null else existing?.driveFileId ?: meeting.summaryFileId,
                parentId = existing?.parentId ?: meeting.dayFolderId,
                version = existing?.version,
                sizeBytes = target.length(),
                sha256 = DriveDigest.sha256(target),
                localPath = target.path,
                nameMode = existing?.nameMode ?: NameMode.INHERIT.name,
                displayName = existing?.displayName
                    ?: DriveNames.fileName(DriveNames.baseNameFor(meeting), FileRole.SUMMARY.name),
                linkedAt = existing?.linkedAt ?: now,
                verifiedAt = existing?.verifiedAt,
                origin = existing?.origin ?: "APP",
                absent = false
            )
        )
        queue.enqueueSummaryUpload(meetingId, target.path)
        enqueuePlaybackSync(meetingId)
        target
    }

    /** Ostatnio otwierane pliki danego rodzaju (F08), sortowane przez Dysk. */
    suspend fun recentFiles(kind: DriveEntryKind, limit: Int = 20): List<DriveFile> =
        withContext(Dispatchers.IO) {
            try {
                scanner.recentFiles(kind, limit)
            } catch (e: DriveException) {
                _lastMessage.value = e.message
                emptyList()
            }
        }

    // ------------------------------------------------------------- narzędzia

    private fun moveAtomically(source: File, target: File): Boolean {
        return try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (_: Exception) {
            try {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private companion object {
        const val MAX_MEETINGS_PER_REFRESH = 60
    }
}

/** Wpis „usunięte z urządzenia, ale jest na Dysku”. */
data class DeletedOnDevice(
    val mid: String,
    val title: String,
    val baseName: String?,
    val day: String?,
    val sizeBytes: Long?,
    val deletedAtMs: Long
)
