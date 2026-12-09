package pl.teczar.szuflada.drive

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import pl.teczar.szuflada.BuildConfig
import pl.teczar.szuflada.data.Settings
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Stan połączenia z Dyskiem widoczny w interfejsie. */
sealed interface AuthState {
    /** Brak clientId albo schematu przekierowania — aplikacja nie może łączyć Dysku. */
    data object NotConfigured : AuthState

    /** Skonfigurowane, ale konto nie jest połączone (albo użytkownik je odłączył). */
    data object Disconnected : AuthState

    /** Trwa przeglądarka zgody albo wymiana kodu na token. */
    data object Connecting : AuthState

    /** Połączone; [email] może być puste, dopóki nie odczytamy profilu. */
    data class Connected(val email: String) : AuthState

    /** Wymagane ponowne połączenie; [reason] jest gotowym komunikatem po polsku. */
    data class NeedsReconnect(val reason: String) : AuthState
}

/**
 * OAuth 2.0 Authorization Code + PKCE bez Google Play Services.
 *
 * Przepływ: [connect] otwiera przeglądarkę (Custom Tabs, a gdy go brak — zwykły
 * ACTION_VIEW), przekierowanie wraca schematem `com.googleusercontent.apps.<id>:/oauth2redirect`.
 * Kod wymieniamy na tokeny przez `https://oauth2.googleapis.com/token`; token
 * odświeżamy 60 s przed wygaśnięciem. Sekret klienta nie istnieje w APK —
 * klient typu „installed app” używa wyłącznie PKCE.
 *
 * Podłączenie przekierowania do aplikacji (jedna z dwóch dróg, po stronie integratora):
 * 1) `MainActivity.onActivityResult` → `ServiceLocator.drive.handleOAuthResult(...)`,
 * 2) lub intent-filter na MainActivity dla schematu z BuildConfig i wywołanie
 *    `ServiceLocator.drive.handleOAuthRedirect(intent.data)` w `onNewIntent`.
 */
class DriveAuth(
    context: Context,
    private val settings: Settings,
    private val http: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis
) : DriveTokenSource {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val pendingFile = File(appContext.filesDir, "drive/oauth-pending.json")

    /**
     * Diagnostyka łączenia z Google. Zapisuje wyłącznie metadane żądania
     * (bez kodów, tokenów i weryfikatora) do katalogu dostępnego przez adb,
     * bo wydanie nie ma logów w logcat.
     */
    private fun diag(message: String) {
        runCatching {
            val dir = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "diag")
            dir.mkdirs()
            File(dir, "oauth.log").appendText("${clock()} $message\n")
        }
    }

    private val _state = MutableStateFlow(initialState())

    init {
        diag(
            "DriveAuth init: pendingExists=${pendingFile.isFile} " +
                "path=${pendingFile.absolutePath} " +
                "dir=" + (File(appContext.filesDir, "drive").list()?.joinToString(",") ?: "brak")
        )
    }
    val state: StateFlow<AuthState> = _state.asStateFlow()

    val clientId: String get() = BuildConfig.GOOGLE_CLIENT_ID

    val redirectScheme: String get() = BuildConfig.OAUTH_REDIRECT_SCHEME

    val redirectUri: String get() = "$redirectScheme:/oauth2redirect"

    val isConfigured: Boolean
        get() = clientId.isNotBlank() && redirectScheme.isNotBlank()

    private fun initialState(): AuthState = when {
        !isConfigured -> AuthState.NotConfigured
        settings.refreshToken.isNullOrBlank() && settings.accessToken.isNullOrBlank() -> AuthState.Disconnected
        else -> AuthState.Connected(settings.accountEmail.orEmpty())
    }

    // ------------------------------------------------------------ rozpocznięcie

    /**
     * Otwiera zgodę Google. Wynik wraca do [handleOAuthResult] albo
     * [handleOAuthRedirect]; o powodzeniu informuje [state].
     */
    fun connect(activity: Activity) {
        if (!isConfigured) {
            _state.value = AuthState.NotConfigured
            return
        }
        val request = beginAuthorization()
        _state.value = AuthState.Connecting
        val intent = authorizationIntent(activity, request.url)
        try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, OAUTH_REQUEST_CODE)
        } catch (_: ActivityNotFoundException) {
            _state.value = AuthState.NeedsReconnect(
                "Nie znaleziono przeglądarki, która obsłuży logowanie Google. Zainstaluj przeglądarkę i spróbuj ponownie."
            )
            return
        }
        scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (_state.value == AuthState.Connecting) {
                _state.value = AuthState.Disconnected
                clearPending()
            }
        }
    }

    private data class AuthRequest(val url: String, val state: String, val verifier: String)

    private fun beginAuthorization(): AuthRequest {
        val verifier = randomToken(VERIFIER_BYTES)
        val state = randomToken(STATE_BYTES)
        val url = AUTH_ENDPOINT.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", SCOPES.joinToString(" "))
            .addQueryParameter("code_challenge", challenge(verifier))
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("prompt", "consent")
            .addQueryParameter("include_granted_scopes", "true")
            .addQueryParameter("state", state)
            .build()
            .toString()
        savePending(state, verifier)
        return AuthRequest(url, state, verifier)
    }

    /**
     * Buduje intencję przeglądarki. Bez biblioteki androidx.browser dodajemy
     * dodatki Custom Tabs ręcznie; jeśli przeglądarka ich nie zna, otworzy
     * zwykłą kartę, a wynik i tak wróci przez startActivityForResult.
     */
    private fun authorizationIntent(activity: Activity, url: String): Intent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val preferred = listOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.brave.browser",
            "com.microsoft.emmx",
            "org.mozilla.firefox"
        )
        val packageManager = activity.packageManager
        val browser = preferred.firstOrNull { pkg ->
            runCatching { packageManager.getPackageInfo(pkg, 0) }.isSuccess
        }
        if (browser != null) intent.setPackage(browser)
        intent.putExtra("android.support.customtabs.extra.EXTRA_ENABLE_INSTANT_APPS", true)
        intent.putExtra("androidx.browser.customtabs.extra.SHARE_STATE", 0)
        return intent
    }

    // ------------------------------------------------------------ powrót z Google

    /** Obsługuje wynik `startActivityForResult` z [connect]. */
    fun handleOAuthResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != OAUTH_REQUEST_CODE) return false
        val uri = data?.data
        if (uri != null && handleOAuthRedirect(uri)) return true
        if (resultCode == Activity.RESULT_CANCELED) {
            // Przeglądarka kończy się „pustym wynikiem", a właściwe przekierowanie
            // schematem potrafi dotrzeć kilka milisekund później. Kasowanie zapisu
            // od razu gubiło kod zgody, więc czekamy okres karencji.
            diag("onActivityResult: CANCELED, czekam na przekierowanie")
            val expected = loadPending()?.state
            scope.launch {
                delay(CANCEL_GRACE_MS)
                if (expected != null && loadPending()?.state == expected) {
                    clearPending()
                    if (_state.value == AuthState.Connecting) _state.value = AuthState.Disconnected
                }
            }
            return true
        }
        return false
    }

    /** Obsługuje przekierowanie oauth2redirect (intent-filter na MainActivity). */
    fun handleOAuthRedirect(uri: Uri?): Boolean {
        if (uri == null || !isConfigured) return false
        if (!uri.toString().startsWith("$redirectScheme:", ignoreCase = true)) return false
        diag(
            "redirect: host=${uri.host} path=${uri.path} " +
                "code=${uri.getQueryParameter("code") != null} " +
                "error=${uri.getQueryParameter("error")} " +
                "stateLen=${uri.getQueryParameter("state")?.length}"
        )
        val pending = loadPending()
        if (pending == null) {
            diag("redirect: brak zapisanego żądania")
            _state.value = AuthState.NeedsReconnect(
                "Sesja łączenia z Google wygasła. Połącz Dysk ponownie."
            )
            return false
        }
        val returnedState = uri.getQueryParameter("state")
        if (returnedState != pending.state) {
            diag("redirect: state nie pasuje (${returnedState?.length} vs ${pending.state.length})")
            clearPending()
            _state.value = AuthState.NeedsReconnect(
                "Odpowiedź Google nie pasuje do rozpoczętego łączenia. Połącz Dysk ponownie."
            )
            return false
        }
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            diag("redirect: error=$error")
            clearPending()
            _state.value = when (error) {
                "access_denied" -> AuthState.Disconnected
                else -> AuthState.NeedsReconnect(
                    "Google odrzucił zgodę ($error). Spróbuj połączyć konto ponownie."
                )
            }
            return true
        }
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            diag("redirect: brak kodu")
            clearPending()
            _state.value = AuthState.NeedsReconnect("Google nie zwrócił kodu zgody. Połącz Dysk ponownie.")
            return false
        }
        clearPending()
        _state.value = AuthState.Connecting
        diag("wymiana kodu: start")
        scope.launch {
            try {
                completeAuthorization(code, pending.verifier)
            } catch (t: Throwable) {
                diag("wymiana kodu: wyjątek ${t::class.simpleName}: ${t.message}")
                if (_state.value == AuthState.Connecting) {
                    _state.value = AuthState.NeedsReconnect(
                        "Nie udało się połączyć z Google (${t::class.simpleName}). Spróbuj ponownie."
                    )
                }
            }
        }
        return true
    }

    fun cancelAuthorization() {
        if (_state.value == AuthState.Connecting) {
            _state.value = if (settings.refreshToken.isNullOrBlank()) AuthState.Disconnected else _state.value
        }
        clearPending()
    }

    fun disconnect() {
        val token = settings.refreshToken ?: settings.accessToken
        settings.clearAuth()
        clearPending()
        _state.value = if (isConfigured) AuthState.Disconnected else AuthState.NotConfigured
        if (!token.isNullOrBlank()) {
            scope.launch { runCatching { revoke(token) } }
        }
    }

    fun markNeedsReconnect(reason: String) {
        _state.value = AuthState.NeedsReconnect(reason)
    }

    fun markConnected(email: String?) {
        if (!isConfigured) return
        _state.value = AuthState.Connected(email ?: settings.accountEmail.orEmpty())
    }

    // ------------------------------------------------------------ tokeny

    /**
     * Zwraca ważny token. Gdy do wygaśnięcia zostało mniej niż 60 s (albo
     * [forceRefresh] po odpowiedzi 401), odświeża go i zapisuje w Settings.
     */
    override suspend fun token(forceRefresh: Boolean): String {
        val access = settings.accessToken
        if (!forceRefresh && !access.isNullOrBlank() && settings.tokenExpiresAtMs - clock() > EXPIRY_MARGIN_MS) {
            return access
        }
        return refreshMutex.withLock {
            val current = settings.accessToken
            if (!forceRefresh && !current.isNullOrBlank() &&
                settings.tokenExpiresAtMs - clock() > EXPIRY_MARGIN_MS
            ) {
                return@withLock current
            }
            val refresh = settings.refreshToken
            if (refresh.isNullOrBlank()) {
                _state.value = if (isConfigured) AuthState.Disconnected else AuthState.NotConfigured
                throw DriveException.Auth("Dysk nie jest połączony. Połącz konto Google w Ustawieniach.")
            }
            val response = requestToken(
                FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refresh)
                    .add("client_id", clientId)
                    .build(),
                isRefresh = true
            ) ?: throw DriveException.Auth(
                "Nie udało się odświeżyć dostępu do Dysku. Połącz konto ponownie."
            )
            saveTokens(response)
            _state.value = AuthState.Connected(settings.accountEmail.orEmpty())
            response.accessToken
        }
    }

    private suspend fun completeAuthorization(code: String, verifier: String) {
        val response = requestToken(
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", clientId)
                .add("code_verifier", verifier)
                .add("redirect_uri", redirectUri)
                .build(),
            isRefresh = false
        )
        if (response == null) {
            if (_state.value == AuthState.Connecting) _state.value = AuthState.Disconnected
            return
        }
        diag("wymiana kodu: ok, refresh=${!response.refreshToken.isNullOrBlank()}, ttl=${response.expiresInSec}s")
        saveTokens(response)
        _state.value = AuthState.Connected(settings.accountEmail.orEmpty())
        loadAccount()
    }

    private data class TokenResponse(
        val accessToken: String,
        val refreshToken: String?,
        val expiresInSec: Long
    )

    /**
     * Wymienia kod albo odświeża token. Zwraca null, gdy trzeba ponownie
     * połączyć konto; błędy sieci i 5xx lecą jako [DriveException.Transient].
     */
    private suspend fun requestToken(form: FormBody, isRefresh: Boolean): TokenResponse? {
        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .header("Accept", "application/json")
            .post(form)
            .build()
        val response = try {
            withContext(Dispatchers.IO) { http.newCall(request).execute() }
        } catch (io: IOException) {
            throw DriveErrors.network(io)
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val error = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                diag("token: http=${it.code} error=$error opis=${runCatching { JSONObject(text).optString("error_description") }.getOrDefault("").take(160)}")
                when {
                    error == "invalid_grant" -> {
                        settings.clearAuth()
                        _state.value = AuthState.NeedsReconnect(
                            "Zgoda Google wygasła lub została cofnięta. Połącz Dysk ponownie."
                        )
                        return null
                    }

                    error == "invalid_client" || error == "unauthorized_client" -> {
                        _state.value = AuthState.NeedsReconnect(
                            "Konfiguracja OAuth jest nieprawidłowa (client ID albo schemat przekierowania). " +
                                "Zgłoś to osobie budującej aplikację."
                        )
                        return null
                    }

                    isRefresh && (it.code == 429 || it.code >= 500) -> throw DriveErrors.fromHttp(
                        it.code,
                        text,
                        it.header("Retry-After")
                    )

                    else -> {
                        _state.value = AuthState.NeedsReconnect(
                            "Nie udało się uzyskać dostępu do Dysku. Połącz konto ponownie."
                        )
                        return null
                    }
                }
            }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw DriveErrors.malformed(it.code, e)
            }
            val access = json.strOrNull("access_token")
            if (access.isNullOrBlank()) {
                _state.value = AuthState.NeedsReconnect(
                    "Google nie zwrócił tokenu dostępu. Połącz konto ponownie."
                )
                return null
            }
            return TokenResponse(
                accessToken = access,
                refreshToken = json.strOrNull("refresh_token"),
                expiresInSec = json.optString("expires_in").toLongOrNull() ?: 3600L
            )
        }
    }

    private fun saveTokens(response: TokenResponse) {
        settings.accessToken = response.accessToken
        settings.tokenExpiresAtMs = clock() + response.expiresInSec * 1000L
        response.refreshToken?.takeIf { it.isNotBlank() }?.let { settings.refreshToken = it }
    }

    /** Odczyt profilu: identyfikator konta i adres do pokazania w Ustawieniach. */
    suspend fun loadAccount(): DriveAccount? {
        val token = try {
            token(false)
        } catch (_: DriveException) {
            return null
        }
        val url = "$DRIVE_API/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(emailAddress,displayName,permissionId)")
            .build()
        val request = Request.Builder().url(url.toString()).header("Authorization", "Bearer $token").get().build()
        val response = try {
            withContext(Dispatchers.IO) { http.newCall(request).execute() }
        } catch (io: IOException) {
            return null
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) return null
            val account = runCatching { DriveJson.account(JSONObject(text)) }.getOrNull() ?: return null
            account.email?.let { email -> settings.accountEmail = email }
            account.permissionId?.let { id -> settings.accountId = id }
            _state.value = AuthState.Connected(account.email.orEmpty())
            return account
        }
    }

    private suspend fun revoke(token: String) {
        val body = FormBody.Builder().add("token", token).build()
        val request = Request.Builder().url("https://oauth2.googleapis.com/revoke").post(body).build()
        runCatching { withContext(Dispatchers.IO) { http.newCall(request).execute().close() } }
    }

    // ------------------------------------------------------------ PKCE i plik stanu

    private fun randomToken(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer)
    }

    private fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private data class PendingAuth(val state: String, val verifier: String, val createdAtMs: Long)

    private fun savePending(state: String, verifier: String) {
        runCatching {
            pendingFile.parentFile?.mkdirs()
            pendingFile.writeText(
                JSONObject()
                    .put("schema", 1)
                    .put("state", state)
                    .put("verifier", verifier)
                    .put("createdAtMs", clock())
                    .toString()
            )
            diag("pending: zapis ok=${pendingFile.isFile} len=${pendingFile.length()}")
        }.onFailure { diag("pending: zapis BŁĄD ${it::class.simpleName}: ${it.message}") }
    }

    private fun loadPending(): PendingAuth? = runCatching {
        diag("pending: odczyt exists=${pendingFile.isFile} len=${if (pendingFile.isFile) pendingFile.length() else -1}")
        if (!pendingFile.isFile) return null
        val json = JSONObject(pendingFile.readText())
        if (json.optInt("schema", 0) != 1) return null
        val state = json.strOrNull("state") ?: return null
        val verifier = json.strOrNull("verifier") ?: return null
        val createdAt = json.optLong("createdAtMs", 0L)
        if (clock() - createdAt > PENDING_TTL_MS) {
            diag("pending: wygasł wiek=${(clock() - createdAt) / 1000}s")
            return null
        }
        PendingAuth(state, verifier, createdAt)
    }.getOrNull()

    private fun clearPending() {
        diag(
            "clearPending: " + Throwable().stackTrace
                .drop(1).take(4)
                .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        )
        runCatching { pendingFile.delete() }
    }

    companion object {
        /** Kod żądania dla `MainActivity.onActivityResult`. */
        const val OAUTH_REQUEST_CODE: Int = 0x5D21

        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val DRIVE_API = "https://www.googleapis.com/drive/v3"

        /**
         * `drive` — pełny dostęp potrzebny do ostatnich plików, wykrywania TXT
         * z komputera i przenoszenia wskazanego pliku; `drive.appdata` — ukryta
         * przestrzeń aplikacji na stan spotkań. Obie są pokazywane w zgodzie.
         */
        private val SCOPES = arrayOf(
            "https://www.googleapis.com/auth/drive",
            "https://www.googleapis.com/auth/drive.appdata"
        )

        private const val VERIFIER_BYTES = 32
        private const val STATE_BYTES = 24
        private const val EXPIRY_MARGIN_MS = 60_000L
        private const val CONNECT_TIMEOUT_MS = 5L * 60L * 1000L
        private const val PENDING_TTL_MS = 30L * 60L * 1000L
        /** Karencja na przekierowanie po powrocie z przeglądarki z pustym wynikiem. */
        private const val CANCEL_GRACE_MS = 60_000L
    }
}
