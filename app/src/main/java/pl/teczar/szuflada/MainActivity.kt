package pl.teczar.szuflada

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.teczar.szuflada.auth.AppLock
import pl.teczar.szuflada.auth.AuthLockPolicy
import pl.teczar.szuflada.auth.AuthPrompt
import pl.teczar.szuflada.data.PdfShareInbox
import pl.teczar.szuflada.data.PdfShareProblem
import pl.teczar.szuflada.data.PdfShareRules
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.SharedPdf
import pl.teczar.szuflada.data.TxtAssignInbox
import pl.teczar.szuflada.data.TxtAssignRules
import pl.teczar.szuflada.data.TxtCandidate
import pl.teczar.szuflada.rec.RecordingRepository
import pl.teczar.szuflada.ui.library.LibraryScreen
import pl.teczar.szuflada.ui.library.LibraryViewModel
import pl.teczar.szuflada.ui.lock.LockGate
import pl.teczar.szuflada.ui.meeting.MeetingScreen
import pl.teczar.szuflada.ui.meeting.MeetingViewModel
import pl.teczar.szuflada.ui.rec.RecordingScreen
import pl.teczar.szuflada.ui.settings.FolderBrowserScreen
import pl.teczar.szuflada.ui.settings.SettingsScreen
import pl.teczar.szuflada.ui.settings.SettingsViewModel
import pl.teczar.szuflada.ui.share.AssignTxtScreen
import pl.teczar.szuflada.ui.share.AssignTxtViewModel
import pl.teczar.szuflada.ui.share.SharedPdfScreen
import pl.teczar.szuflada.ui.share.SharedPdfViewModel
import pl.teczar.szuflada.ui.theme.SzufladaTheme
import java.util.UUID

sealed interface Screen {
    data object Library : Screen
    data class Meeting(
        val id: String,
        val promptTopic: Boolean = false,
        val focusOrdinal: Int? = null,
        /** Fraza z filtra treści — karta podświetla trafienia i pokazuje licznik (A13). */
        val highlightQuery: String? = null
    ) : Screen
    data object Settings : Screen

    /** Parowanie z telefonem: dodaje klucz aplikacji do zaufanych bez komputera. */
    data object Pairing : Screen
    /** Instrukcja obsługi: uzbrajanie rozmów, transkrypty, Dysk, oznaczenia. */
    data object Help : Screen
    /** Przeglądarka folderów Dysku; `forNotes` wybiera folder eksportu notatek, nie bibliotekę. */
    data class FolderBrowser(val forNotes: Boolean = false) : Screen
    data object Recording : Screen
    /** Spotkania usunięte z urządzenia, których pliki są na Dysku. */
    data object Trash : Screen

    /** Wybór spotkania dla PDF-a udostępnionego z innej aplikacji. */
    data class AttachPdf(val shareId: String) : Screen

    /** Przypisanie TXT-a: z „Udostępnij” albo z Dysku (A10). */
    data class AssignTxt(
        val shareId: String,
        val meetingId: String? = null,
        /** `true` tylko dla wejścia z intencji — bez tego stary plik z „Udostępnij” mógłby wrócić. */
        val fromShare: Boolean = false
    ) : Screen
}

class MainActivity : ComponentActivity() {

    private var screen by mutableStateOf<Screen>(Screen.Library)
    /** Odmowa mikrofonu: pokazujemy powód i skrót do ustawień, zamiast milczeć. */
    private var micDenied by mutableStateOf(false)
    /** Komunikat po przypisaniu PDF-a — biblioteka pokazuje go nad listą. */
    private var libraryMessage by mutableStateOf<String?>(null)

    /** Warstwa uwierzytelnienia (#33): czy aplikacja jest teraz zasłonięta bramką. */
    private var locked by mutableStateOf(false)
    /** Kiedy aplikacja poszła w tło — z tego wynika „blokuj ponownie po X” (AuthLockPolicy). */
    private var lastStopElapsed = 0L
    /** Trwa okno odblokowania — chroni przed podwójnym pokazaniem tego samego okna. */
    private var authenticating = false
    /** Okno odcisku pokazane już w tej blokadzie — po nim bramka pokazuje przyciski (Odblokuj / PIN). */
    private var autoPrompted = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else micDenied = true
    }

    private val notificationsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Uzbrojenie czeka na wynik pytania o rejestr połączeń; odmowa i tak uzbraja. */
    private var pendingArmAfterPermission: (() -> Unit)? = null
    private val callerPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pl.teczar.szuflada.call.CallArmer.markCallerPermissionAsked(this)
        pendingArmAfterPermission?.invoke()
        pendingArmAfterPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // BOOX domyślnie rysuje białe ikony paska statusu na jasnym tle aplikacji — pasek
        // stawał się niewidoczny. Wymuszamy ciemne ikony (ten sam efekt co w motywie XML).
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            // Dolną nawigację Motorola rysowała jasnoszarymi ikonami na białym tle.
            isAppearanceLightNavigationBars = true
        }
        ServiceLocator.init(this)
        locked = AuthLockPolicy.coldStartLocked(AppLock.isEnabled(this))
        applySecureFlag()
        requestNotificationsIfNeeded()
        // Wejście do aplikacji ma pokazać rozmowę, która właśnie się skończyła. Wcześniej import
        // uruchamiał się tylko przy starcie procesu, więc powrót do działającej apki dawał pustą
        // listę mimo nagrania na dysku (13.12).
        pl.teczar.szuflada.call.CallImporter.importPending(this)
        if (!ServiceLocator.drive.handleOAuthRedirect(intent?.data)) {
            handleIntent(intent)
        }
        observeCompletedRecordings()

        setContent {
            var themeMode by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(ServiceLocator.settings.themeMode)
            }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            // Na e-inku (BOOX) tryb „Jak system” znaczy jasny: ciemne tło zostawia smugi
            // przy odświeżaniu panelu, a ROM potrafi raportować noc jako włączoną.
            val eink = android.os.Build.MANUFACTURER.contains("onyx", true) ||
                android.os.Build.MODEL.contains("BOOX", true)
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> systemDark && !eink
            }
            // Paski systemowe muszą zmienić kolor razem z motywem — motyw XML ma na stałe jasne tło.
            androidx.compose.runtime.LaunchedEffect(darkTheme) {
                // BOOX 4.2.1 ignoruje flagę ciemnych ikon i rysuje własne jasne — na jasnym tle
                // pasek był niewidoczny. Na tym ROM-ie dajemy ciemny pasek, na którym jego białe
                // ikony są czytelne; na pozostałych urządzeniach pasek idzie za motywem.
                val onyx = android.os.Build.MANUFACTURER.contains("onyx", true) ||
                    android.os.Build.MODEL.contains("BOOX", true)
                window.statusBarColor = when {
                    onyx -> 0xFF1C201D.toInt()
                    darkTheme -> 0xFF141613.toInt()
                    else -> 0xFFFAFBF7.toInt()
                }
                window.navigationBarColor = window.statusBarColor
                // Bez tego w ciemnym motywie zostawały ciemne ikony na ciemnym tle
                // (flaga ustawiona raz w onCreate), a pasek stawał się nieczytelny.
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme && !onyx
                    isAppearanceLightNavigationBars = !darkTheme
                    // ROM BOOX-a nie honoruje koloru paska ani flagi ikon, więc na tym urządzeniu
                    // chowamy pasek: biały zegar na białym tle był nieczytelny i wyglądał na błąd.
                    if (onyx) {
                        hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                    }
                }
            }
            SzufladaTheme(darkTheme = darkTheme) {
                if (locked) {
                    LockGate(
                        canAuthenticate = AppLock.canAuthenticate(this),
                        hasBiometrics = AppLock.hasBiometrics(this),
                        onShown = { maybePromptUnlock() },
                        onUnlock = {
                            autoPrompted = true
                            runUnlockPrompt()
                        },
                        onPin = {
                            autoPrompted = true
                            runPinPrompt()
                        },
                        // Gdy w Androidzie nie ma już blokady ekranu, nie ma czym odblokować —
                        // zamiast zamykać użytkownika na zawsze, pozwalamy wyłączyć blokadę.
                        onDisableLock = {
                            AppLock.setEnabled(this, false)
                            locked = false
                            applySecureFlag()
                        }
                    )
                } else {
                    AppRoot(
                        activity = this,
                        themeMode = themeMode,
                        onThemeMode = { mode ->
                            themeMode = mode
                            ServiceLocator.settings.themeMode = mode
                        },
                        screen = screen,
                        libraryMessage = libraryMessage,
                        onLibraryMessageShown = { libraryMessage = null },
                        onNavigate = { screen = it },
                        onAttachPdfDone = { message ->
                            consumeShareIntent()
                            libraryMessage = message
                            screen = Screen.Library
                        },
                        onAssignTxtDone = { message ->
                            consumeShareIntent()
                            libraryMessage = message
                            screen = Screen.Library
                        },
                        onOpenAssignTxt = {
                            screen = Screen.AssignTxt(UUID.randomUUID().toString())
                        },
                        onRequestMic = { requestMicAndStart() },
                        onRecordStart = { startRecording() },
                        onArmCall = { armCallRecording() },
                        onRecordStop = {
                            val expected = RecordingRepository.lastCompletedMeetingId.value
                            RecordingRepository.stop(this)
                            screen = Screen.Library
                            openMeetingWhenFinished(expected)
                        },
                        onAppLockChanged = { applySecureFlag() },
                        onLockNow = {
                            locked = true
                            autoPrompted = false
                        }
                    )
                    if (micDenied) {
                        AlertDialog(
                            onDismissRequest = { micDenied = false },
                            title = { Text("Bez mikrofonu nie nagrasz spotkania") },
                            text = { Text("Aplikacja potrzebuje dostępu do mikrofonu. Włącz go w ustawieniach systemowych i wróć tutaj.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    micDenied = false
                                    startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", packageName, null)
                                        )
                                    )
                                }) { Text("Otwórz ustawienia") }
                            },
                            dismissButton = {
                                TextButton(onClick = { micDenied = false }) { Text("Zamknij") }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Powrót do aplikacji po rozmowie: wciągnij sesje, które demon zdążył zamknąć.
        pl.teczar.szuflada.call.CallImporter.importPending(this)
    }

    /** Powrót z tła: blokada ponownie, jeśli minął wybrany czas (AuthLockPolicy). */
    override fun onStart() {
        super.onStart()
        val awayMs = SystemClock.elapsedRealtime() - lastStopElapsed
        if (!locked && AuthLockPolicy.relockOnReturn(
                AppLock.isEnabled(this),
                AppLock.timeoutMs(this),
                awayMs
            )
        ) {
            locked = true
            autoPrompted = false
        }
    }

    override fun onStop() {
        super.onStop()
        lastStopElapsed = SystemClock.elapsedRealtime()
    }

    /** Fokus okna przychodzi po starcie aktywności — dopiero wtedy system przyjmie okno odblokowania. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) maybePromptUnlock()
    }

    /** FLAG_SECURE przy włączonej blokadzie: bez miniatury w ostatnich aplikacjach i bez zrzutów (#35). */
    private fun applySecureFlag() {
        if (AppLock.isEnabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /**
     * Okno odcisku pokazujemy raz na blokadę i tylko przy fokusie okna — po anulowaniu
     * użytkownik zostaje na bramce z przyciskami „Odblokuj” i „Użyj kodu PIN” (inaczej
     * okno wracałoby w kółko).
     */
    private fun maybePromptUnlock() {
        if (!locked || autoPrompted || authenticating) return
        if (!AppLock.isEnabled(this)) {
            locked = false
            return
        }
        if (!hasWindowFocus()) return
        autoPrompted = true
        runUnlockPrompt()
    }

    private fun runUnlockPrompt() {
        if (authenticating) return
        authenticating = true
        val shown = AuthPrompt.authenticate(this) { unlocked ->
            authenticating = false
            if (unlocked) {
                locked = false
                autoPrompted = false
            }
        }
        if (!shown) authenticating = false
    }

    /** „Użyj kodu PIN” na bramce: okno samego PIN-u, bez czekania na odcisk (np. spocone palce). */
    private fun runPinPrompt() {
        if (authenticating) return
        authenticating = true
        val shown = AuthPrompt.authenticatePin(this) { unlocked ->
            authenticating = false
            if (unlocked) {
                locked = false
                autoPrompted = false
            }
        }
        if (!shown) authenticating = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (ServiceLocator.drive.handleOAuthRedirect(intent.data)) return
        handleIntent(intent)
    }

    @Deprecated("Wynik zgody Google z Custom Tabs")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        ServiceLocator.drive.handleOAuthResult(requestCode, resultCode, data)
    }

    /**
     * Po Stop nagranie musi trafić do kolejki wysyłki niezależnie od tego,
     * czy użytkownik nadał temat. Kolejka jest trwała, więc restart nie gubi pliku.
     */
    private fun observeCompletedRecordings() {
        lifecycleScope.launch {
            RecordingRepository.lastCompletedMeetingId
                .filterNotNull()
                .distinctUntilChanged()
                .collect { meetingId -> enqueueAudioUpload(meetingId) }
        }
    }

    private suspend fun enqueueAudioUpload(meetingId: String) {
        val audio = ServiceLocator.db.fileDao().one(meetingId, "AUDIO") ?: return
        val path = audio.localPath ?: return
        runCatching {
            ServiceLocator.drive.queue.enqueueAudioUpload(meetingId, path)
            pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(this@MainActivity)
        }
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    /**
     * Uzbrajanie z pytaniem o numer rozmówcy. Odmowa nie blokuje nagrywania: bez rejestru
     * połączeń wpis po prostu nie dostanie nazwy, a reszta działa jak dotąd.
     */
    private fun armCallRecording() {
        if (pendingArmAfterPermission == null &&
            android.content.pm.PackageManager.PERMISSION_GRANTED !=
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) &&
            pl.teczar.szuflada.call.CallArmer.shouldAskForCallerPermission(this)
        ) {
            pendingArmAfterPermission = { doArmCallRecording() }
            callerPermissions.launch(
                arrayOf(
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.READ_CONTACTS
                )
            )
            return
        }
        doArmCallRecording()
    }

    private fun doArmCallRecording() {
        pendingArmAfterPermission = null
        lifecycleScope.launch {
            val call = pl.teczar.szuflada.call.CallArmer
            if (call.isArmed(applicationContext)) {
                libraryMessage = call.stopAndImport(applicationContext)
            } else {
                val result = withContext(Dispatchers.IO) {
                    call.arm(applicationContext)
                }
                libraryMessage = when (result) {
                    is pl.teczar.szuflada.call.CallArmer.Result.Armed ->
                        if (result.longLived) "Nagrywam każdą rozmowę do wyłączenia — dzwoń, kiedy chcesz."
                        else "Nagrywanie rozmowy gotowe — dzwoń normalnie."
                    is pl.teczar.szuflada.call.CallArmer.Result.Failed ->
                        result.message
                }
            }
        }
    }

    private fun requestMicAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecording()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startRecording() {
        val result = RecordingRepository.start(this)
        if (result.ok) {
            screen = Screen.Recording
        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            micDenied = true
        }
    }

    /**
     * Czeka na identyfikator nowo zakończonego nagrania, a nie „najnowszy rekord w bazie”.
     * Poprzednia wersja przy drugim nagraniu otwierała kartę starszego spotkania,
     * bo zapis do bazy jeszcze się nie wykonał, a stary rekord już istniał.
     */
    private fun openMeetingWhenFinished(previousId: String?) {
        lifecycleScope.launch {
            val meetingId: String? = withTimeoutOrNull(12_000) {
                while (true) {
                    val current = RecordingRepository.lastCompletedMeetingId.value
                    if (current != null && current != previousId) return@withTimeoutOrNull current
                    delay(200)
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }
            if (meetingId != null) {
                screen = Screen.Meeting(meetingId, promptTopic = true)
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // Powiadomienie „Dodaj temat” otwiera pytanie o temat dla gotowego nagrania.
        val topicMeetingId = intent.getStringExtra(pl.teczar.szuflada.rec.RecordingIntents.EXTRA_MEETING_ID)
        if (topicMeetingId != null &&
            intent.getBooleanExtra(pl.teczar.szuflada.rec.RecordingIntents.EXTRA_OPEN_TOPIC_PROMPT, false)
        ) {
            screen = Screen.Meeting(topicMeetingId, promptTopic = true)
            return
        }
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_VIEW) return
        // PDF z BOOX Notes albo TXT z innej aplikacji: najpierw pytamy, do którego spotkania
        // należy. Plik jest tylko zapamiętany — przypisanie i kopia w magazynie
        // aplikacji dzieją się po wyborze i potwierdzeniu.
        val uri = sharedUri(intent)
        if (uri == null) {
            PdfShareInbox.reject(PdfShareProblem.NO_FILE)
            screen = Screen.AttachPdf(UUID.randomUUID().toString())
            return
        }
        val name = queryDisplayName(uri).orEmpty()
        val mime = intent.type ?: runCatching { contentResolver.getType(uri) }.getOrNull()
        when {
            PdfShareRules.isPdf(name, mime) -> {
                PdfShareInbox.offer(
                    SharedPdf(
                        uri = uri,
                        displayName = name,
                        mimeType = mime,
                        declaredSizeBytes = querySize(uri)
                    )
                )
                // Unikalny klucz tworzy świeży ekran wyboru przy każdym udostępnieniu.
                screen = Screen.AttachPdf(UUID.randomUUID().toString())
            }

            TxtAssignRules.isTxt(name, mime) -> {
                TxtAssignInbox.offer(
                    TxtCandidate.Shared(
                        uri = uri,
                        displayName = name,
                        mimeType = mime,
                        declaredSizeBytes = querySize(uri)
                    )
                )
                screen = Screen.AssignTxt(UUID.randomUUID().toString(), fromShare = true)
            }

            else -> {
                // Nieobsługiwany format nie może udawać przypisania — mówimy wprost.
                libraryMessage = "Szuflada przyjmuje notatki PDF i transkrypty TXT. " +
                    "„${name.ifBlank { "Ten plik" }}” ma inny format."
                consumeShareIntent()
            }
        }
    }

    /**
     * Po opuszczeniu ekranu wyboru ten sam intent nie może otworzyć go ponownie
     * przy obrocie ani odtworzeniu aktywności — inaczej ten sam PDF dałoby się
     * przypisać dwa razy. Intent zostaje nietknięty, dopóki wybór trwa, więc
     * obrót ekranu nie gubi udostępnionego pliku.
     */
    fun consumeShareIntent() {
        val current = intent ?: return
        if (current.action == Intent.ACTION_SEND || current.action == Intent.ACTION_VIEW) {
            current.action = null
        }
    }

    @Suppress("DEPRECATION")
    private fun sharedUri(intent: Intent): Uri? {
        val direct = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        // Część dostawców wkłada URI tylko do ClipData.
        return direct ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun querySize(uri: Uri): Long? {
        return runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()
    }
}

@Composable
private fun AppRoot(
    activity: MainActivity,
    themeMode: String,
    onThemeMode: (String) -> Unit,
    screen: Screen,
    libraryMessage: String?,
    onLibraryMessageShown: () -> Unit,
    onNavigate: (Screen) -> Unit,
    onAttachPdfDone: (String) -> Unit,
    onAssignTxtDone: (String) -> Unit,
    onOpenAssignTxt: () -> Unit,
    onRequestMic: () -> Unit,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onArmCall: () -> Unit = {},
    onAppLockChanged: () -> Unit = {},
    onLockNow: () -> Unit = {}
) {
    val recording by RecordingRepository.state.collectAsStateWithLifecycle()
    // Stan uzbrojenia zmienia się poza interfejsem (demon, restarty) — odświeżamy go co 3 s,
    // bo statystyka pliku jest tania, a ikona nie może kłamać.
    var callArmed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var callArmedSince by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    // Tryb długożyjący (#22): czy trwa nasłuch „do wyłączenia” i czy demon padł w trakcie.
    var callArmedLive by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var callDeadLive by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        var cleared = false
        while (true) {
            val armed = pl.teczar.szuflada.call.CallArmer.isArmed(activity)
            if (!armed && !cleared) {
                // Demon zakończył się sam (auto-stop po rozmowie) albo zginął — powiadomienie nie
                // może dalej twierdzić, że nagrywanie trwa. Proces aplikacji mógł w tym czasie żyć,
                // więc sprawdzenie tylko przy starcie nie wystarcza; „cleared” chroni przed
                // wołaniem tego w kółko, gdy nikt nie nagrywa.
                pl.teczar.szuflada.call.CallStatusNotifier.hide(activity)
                cleared = true
            }
            if (armed) cleared = false
            callArmedSince = if (armed) pl.teczar.szuflada.call.CallArmer.armedSinceLabel(activity) else null
            callArmed = armed
            callArmedLive = armed && pl.teczar.szuflada.call.CallArmer.armedLive(activity)
            callDeadLive = !armed && pl.teczar.szuflada.call.CallArmer.armedLongLiveDead(activity)
            kotlinx.coroutines.delay(3_000)
        }
    }

    LaunchedEffect(recording.error) {
        // Błąd mikrofonu wraca do szuflady z widocznym komunikatem.
    }

    when (val s = screen) {
        Screen.Library -> {
            val vm: LibraryViewModel = viewModel(factory = appFactory(activity) { LibraryViewModel(it) })
            LibraryScreen(
                vm = vm,
                recording = recording,
                flashMessage = libraryMessage,
                onFlashShown = onLibraryMessageShown,
                onOpenMeeting = { meetingId, query ->
                    onNavigate(Screen.Meeting(meetingId, highlightQuery = query))
                },
                onOpenHit = { meetingId, ordinal, query ->
                    onNavigate(
                        Screen.Meeting(meetingId, focusOrdinal = ordinal, highlightQuery = query)
                    )
                },
                onOpenSettings = { onNavigate(Screen.Settings) },
                onOpenHelp = { onNavigate(Screen.Help) },
                onOpenTrash = { onNavigate(Screen.Trash) },
                onAssignTxt = onOpenAssignTxt,
                onStartRecording = onRequestMic,
                onStopRecording = onRecordStop,
                onOpenRecording = { onNavigate(Screen.Recording) },
                onArmCall = onArmCall,
                callArmed = callArmed,
                callArmedSince = callArmedSince,
                callArmedLive = callArmedLive,
                callDeadLive = callDeadLive
            )
        }
        is Screen.AttachPdf -> {
            val vm: SharedPdfViewModel = viewModel(
                key = "shared-pdf-${s.shareId}",
                factory = appFactory(activity) { SharedPdfViewModel(it) }
            )
            SharedPdfScreen(
                vm = vm,
                onCancel = {
                    activity.consumeShareIntent()
                    onNavigate(Screen.Library)
                },
                onDone = onAttachPdfDone
            )
        }
        is Screen.Meeting -> {
            val vm: MeetingViewModel = viewModel(
                key = "meeting-${s.id}",
                factory = appFactory(activity) { MeetingViewModel(it, s.id) }
            )
            MeetingScreen(
                vm = vm,
                onBack = { onNavigate(Screen.Library) },
                promptTopic = s.promptTopic,
                focusOrdinal = s.focusOrdinal,
                highlightQuery = s.highlightQuery
            )
        }
        is Screen.AssignTxt -> {
            val vm: AssignTxtViewModel = viewModel(
                key = "assign-txt-${s.shareId}",
                factory = appFactory(activity) { AssignTxtViewModel(it, s.meetingId, s.fromShare) }
            )
            AssignTxtScreen(
                vm = vm,
                onCancel = {
                    activity.consumeShareIntent()
                    onNavigate(Screen.Library)
                },
                onDone = onAssignTxtDone
            )
        }
        Screen.Settings -> {
            val vm: SettingsViewModel = viewModel(factory = appFactory(activity) { SettingsViewModel(it) })
            SettingsScreen(
                vm = vm,
                themeMode = themeMode,
                onThemeMode = onThemeMode,
                onBack = { onNavigate(Screen.Library) },
                onOpenFolders = { onNavigate(Screen.FolderBrowser(forNotes = false)) },
                onPickNotesFolder = { onNavigate(Screen.FolderBrowser(forNotes = true)) },
                onOpenHelp = { onNavigate(Screen.Help) },
                onOpenPairing = { onNavigate(Screen.Pairing) },
                onAppLockChanged = onAppLockChanged,
                onLockNow = onLockNow
            )
        }
        Screen.Pairing -> pl.teczar.szuflada.ui.pairing.PairingScreen(
            onBack = { onNavigate(Screen.Settings) }
        )
        Screen.Help -> pl.teczar.szuflada.ui.help.HelpScreen(
            onBack = { onNavigate(Screen.Library) }
        )
        Screen.Trash -> pl.teczar.szuflada.ui.library.TrashScreen(
            onBack = { onNavigate(Screen.Library) },
            onRestored = { onNavigate(Screen.Library) }
        )
        is Screen.FolderBrowser -> FolderBrowserScreen(
            forNotes = s.forNotes,
            onBack = { onNavigate(Screen.Settings) },
            onDone = { onNavigate(Screen.Settings) }
        )
        Screen.Recording -> RecordingScreen(
            state = recording,
            onBack = { onNavigate(Screen.Library) },
            onStop = onRecordStop,
            onPause = { RecordingRepository.pause(activity) },
            onResume = { RecordingRepository.resume(activity) }
        )
    }
}

private fun <T : ViewModel> appFactory(
    activity: ComponentActivity,
    create: (android.app.Application) -> T
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <VM : ViewModel> create(modelClass: Class<VM>): VM =
        create(activity.application) as VM
}
