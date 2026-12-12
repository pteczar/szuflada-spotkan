package pl.teczar.szuflada.call

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Uzbraja nagrywanie rozmowy bez komputera: zakłada katalog sesji, łączy się z własnym adbd
 * telefonu i uruchamia demona.
 *
 * Demon musi chodzić jako `shell` (tylko ten uid ma prawo do źródła VOICE_CALL), a aplikacja
 * sama tego nie zrobi — dlatego idziemy przez adbd, który już na telefonie działa.
 */
object CallArmer {

    /** Wynik uzbrojenia: albo gotowe, albo powód, który można pokazać w interfejsie. */
    sealed class Result {
        data class Armed(val sessionId: String, val directory: String) : Result()
        data class Failed(val message: String) : Result()
    }

    fun arm(context: Context, onApprovalNeeded: () -> Unit = {}): Result {
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "calls")
        root.mkdirs()
        val sessionId = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val directory = File(root, sessionId).apply { mkdirs() }
        val apkPath = context.applicationInfo.sourceDir
        val logFile = File(directory, "daemon.log").absolutePath

        val adb = LocalAdb(
            context = context,
            keyDir = appKeyDir(context),
            onApprovalNeeded = onApprovalNeeded
        )
        return try {
            connect(adb, context)
            Log.i("Szuflada", "CALL arm: transport=${adb.transport}")
            // Poprzedni demon trzymałby źródło nagrywania i `ps` pokazywałby jego, nie nowego —
            // dlatego najpierw kończymy stary proces, potem startujemy własny.
            adb.shell("kill \$(pidof $DAEMON_NAME) 2>/dev/null; true")
            Thread.sleep(900)
            // `setsid` odcina demona od sesji adb: bez tego ginie razem z połączeniem
            // i zostaje sam plik PCM bez nagłówka WAV. Nazwa `szuflada-call` jest potrzebna,
            // żeby sprawdzić, że proces naprawdę wstał — `ps` pokazuje binarkę, nie klasę.
            val start = buildString {
                append("CLASSPATH=").append(apkPath)
                append(" setsid /system/bin/app_process /system/bin")
                append(" --nice-name=").append(DAEMON_NAME)
                append(" ").append(CallDaemon::class.java.name)
                append(" ").append(directory.absolutePath)
                // Log zostaje w katalogu sesji: bez niego „demon nie wystartował" nie mówi dlaczego.
                append(" >").append(logFile).append(" 2>&1 &")
            }
            // Sesja adb zamyka się zaraz po wyjściu powłoki i zabiera procesy ze swojej grupy:
            // dlatego czekamy w tej samej powłoce, aż demon zdąży się odciąć i zacznie pisać.
            val wait = buildString {
                append(" for i in 1 2 3 4 5 6 7 8 9 10; do sleep 0.3;")
                append(" [ -s ").append(directory.absolutePath).append("/audio.pcm ] && break; done;")
                append(" pidof ").append(DAEMON_NAME)
            }
            val answer = adb.shell(start + wait).trim()
            val pid = answer.lineSequence().lastOrNull()?.trim()?.toIntOrNull()
            if (pid != null) {
                rememberArmed(context, directory)
                Log.i("Szuflada", "CALL arm: demon wystartował, sesja $sessionId")
                Result.Armed(sessionId, directory.absolutePath)
            } else {
                Result.Failed("Demon nie wystartował — telefon nie dał uprawnień powłoki.")
            }
        } catch (e: LocalAdb.Failure) {
            Result.Failed(e.message ?: "Nie udało się połączyć z debugowaniem telefonu.")
        } catch (e: Throwable) {
            Log.e("Szuflada", "CALL arm: nie udało się uzbroić", e)
            Result.Failed(e.message ?: "Nieznany błąd uzbrajania.")
        } finally {
            runCatching { adb.close() }
        }
    }

    /**
     * Najpierw próbuje portu bezprzewodowego (TLS, bez komputera), a gdy się nie uda — starej
     * ścieżki `127.0.0.1:5555`. Kolejność jest istotna: 5555 po restarcie telefonu nie istnieje,
     * a port bezprzewodowy żyje, gdy tylko debugowanie bezprzewodowe jest włączone.
     */
    private fun connect(adb: LocalAdb, context: Context) {
        if (wifiConnected(context)) {
            val failure = runCatching { adb.connectWireless() }.exceptionOrNull()
            if (failure == null) return
            Log.w("Szuflada", "CALL arm: bezprzewodowo się nie udało (${failure.message}), próbuję 5555")
        }
        adb.connect()
    }

    private fun wifiConnected(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Zatrzymuje nagrywanie: demon kończy plik i sam się wyłącza. */
    fun stop(directory: String): Boolean {
        val marker = File(directory, "audio.stop")
        return runCatching { marker.createNewFile() }.getOrDefault(false)
    }

    /** Czy trwa nagranie: sam wpis w preferencjach nie wystarczy, plik musi istnieć. */
    fun isArmed(context: Context): Boolean {
        val dir = armedSession(context) ?: return false
        return File(dir, "audio.pcm").exists() && !File(dir, "audio.stop").exists()
    }

    /** Sesja uzbrojona w tej chwili — po niej poznajemy, czy przycisk ma uzbrajać, czy kończyć. */
    fun armedSession(context: Context): File? {
        val path = prefs(context).getString(KEY_ARMED, null) ?: return null
        val dir = File(path)
        return if (dir.isDirectory) dir else null
    }

    private fun rememberArmed(context: Context, directory: File) {
        prefs(context).edit().putString(KEY_ARMED, directory.absolutePath).apply()
    }

    fun forgetArmed(context: Context) {
        prefs(context).edit().remove(KEY_ARMED).apply()
    }

    /**
     * Kończy nagranie i od razu wprowadza je do biblioteki.
     *
     * Plik zamyka sam demon, gdy zobaczy znacznik — dlatego najpierw czekamy, aż proces zniknie:
     * import czytający plik w trakcie zapisu zrobiłby wpis z uciętym nagraniem.
     */
    suspend fun stopAndImport(context: Context): String = withContext(Dispatchers.IO) {
        val dir = armedSession(context) ?: return@withContext "Nic nie jest nagrywane."
        stop(dir.absolutePath)
        var waited = 0
        // Demon składa na końcu `audio.wav` — jego obecność znaczy „plik zamknięty".
        while (waited < STOP_TIMEOUT_MS && !File(dir, "audio.wav").exists()) {
            delay(300)
            waited += 300
        }
        forgetArmed(context)
        val outcome = CallImporter.importPendingNow(context)
        if (outcome.imported > 0) {
            "Rozmowa zapisana w bibliotece."
        } else {
            "Nagranie zatrzymane, ale nie powstał wpis — sprawdź bibliotekę."
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("calls", Context.MODE_PRIVATE)

    private fun appKeyDir(context: Context): File {
        val dir = File(context.filesDir, "adb")
        dir.mkdirs()
        return dir
    }

    /** Nazwa procesu demona widoczna w `ps` — po niej sprawdzamy, czy naprawdę wstał. */
    private const val DAEMON_NAME = "szuflada-call"
    private const val KEY_ARMED = "armed_session"
    private const val STOP_TIMEOUT_MS = 15_000L
}
