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
        // Debugowalny build trzyma klucz powłoki za drzwiami, które otwiera JDWP: kto podłączy
        // się debugerem do procesu, ten może go wyjąć. Dlatego nagrywanie rozmów jest tylko w wydaniu.
        if (pl.teczar.szuflada.BuildConfig.DEBUG) {
            return Result.Failed(
                "Build debugowalny nie nagrywa rozmów — w debugowalnej wersji da się przejąć " +
                    "klucz powłoki przez debuger. Użyj wersji wydania."
            )
        }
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
            // Stary demon musi naprawdę zniknąć, zanim wstanie nowy: przy wielogodzinnym nagraniu
            // domknięcie WAV trwa dziesiątki sekund i `pidof` zwracałby stary pid, czyli fałszywe
            // „uzbrojone". Najpierw łagodnie, potem twardo.
            adb.shell("kill \$(pidof $DAEMON_NAME) 2>/dev/null; true")
            for (attempt in 1..20) {
                val alive = adb.shell("pidof $DAEMON_NAME").trim()
                if (alive.isEmpty()) break
                if (attempt == 20) adb.shell("kill -9 \$(pidof $DAEMON_NAME) 2>/dev/null; true")
                Thread.sleep(300)
            }
            // `setsid` odcina demona od sesji adb: bez tego ginie razem z połączeniem
            // i zostaje sam plik PCM bez nagłówka WAV. Nazwa `szuflada-call` jest potrzebna,
            // żeby sprawdzić, że proces naprawdę wstał — `ps` pokazuje binarkę, nie klasę.
            val start = buildString {
                // Log czyścimy, żeby `READY` w środku nie pochodziło z poprzedniego uruchomienia.
                append(": > ").append(logFile).append(";")
                append(" CLASSPATH=").append(apkPath)
                append(" setsid /system/bin/app_process /system/bin")
                append(" --nice-name=").append(DAEMON_NAME)
                append(" ").append(CallDaemon::class.java.name)
                append(" ").append(directory.absolutePath)
                append(" >").append(logFile).append(" 2>&1 &")
            }
            // Sesja adb zamyka się zaraz po wyjściu powłoki i zabiera procesy ze swojej grupy:
            // dlatego czekamy w tej samej powłoce, aż demon napisze `READY` (czyli ma źródło audio).
            val wait = buildString {
                append(" for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20")
                append(" 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40; do")
                append(" sleep 0.3; grep -q '^READY ' ").append(logFile).append(" && break; done;")
                append(" if grep -q '^READY ' ").append(logFile).append("; then")
                append(" echo ARMED \$(pidof ").append(DAEMON_NAME).append(");")
                append(" else echo FAILED; grep -E 'ERROR|SOURCE_FAIL|Exception' ").append(logFile)
                append(" | head -3; fi")
            }
            val answer = adb.shell(start + wait).trim()
            val first = answer.lineSequence().firstOrNull().orEmpty().trim()
            if (first.startsWith("ARMED")) {
                val pid = first.removePrefix("ARMED").trim()
                rememberArmed(context, directory)
                // Bez tego jedynym dowodem uzbrojenia był komunikat, który znikał po kilku sekundach.
                CallStatusNotifier.show(context, directory.absolutePath)
                Log.i("Szuflada", "CALL arm: demon wystartował, sesja $sessionId pid=$pid")
                Result.Armed(sessionId, directory.absolutePath)
            } else {
                val reason = answer.lineSequence().drop(1).joinToString(" ").take(200)
                Result.Failed(
                    if (reason.isBlank()) "Demon nie wystartował — brak wpisu READY w logu sesji."
                    else "Demon nie wystartował: $reason"
                )
            }
        } catch (e: LocalAdb.Failure) {
            Result.Failed(e.message ?: "Nie udało się połączyć z debugowaniem telefonu.")
        } catch (e: Throwable) {
            Log.e("Szuflada", "CALL arm: nie udało się uzbroić", e)
            // Błąd TLS potrafi wyskoczyć dopiero na pierwszej komendzie po handshake („Read error:
            // ssl=…”), czyli poza connectWireless — wtedy bez tego mapowania użytkownik widzi
            // „Broken pipe” zamiast informacji, że telefon nie zna klucza aplikacji.
            Result.Failed(adb.describeWirelessFailure(e))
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
            Log.w("Szuflada", "CALL arm: bezprzewodowo się nie udało (${failure.message})")
            // Ścieżka 5555 to zwykły tekst na wszystkich interfejsach: w wydaniu jej nie ma.
            // Zostaje w buildzie debugowalnym, żeby dało się odzyskać telefon po odwołaniu klucza.
            if (!pl.teczar.szuflada.BuildConfig.DEBUG) throw failure
        } else if (!pl.teczar.szuflada.BuildConfig.DEBUG) {
            throw LocalAdb.Failure("Brak Wi-Fi. Debugowanie bezprzewodowe wymaga sieci — włącz Wi-Fi i spróbuj ponownie.")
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

    /** Czy trwa nagranie: wpis w preferencjach nie wystarczy — demon musi dawać znak życia. */
    fun isArmed(context: Context): Boolean {
        val dir = armedSession(context) ?: return false
        if (File(dir, "audio.stop").exists()) return false
        // Plik audio powstaje dopiero przy pierwszym dźwięku (uzbrojenie na cały dzień nie zapisuje
        // ciszy), więc znakiem życia jest log demona, nie PCM. Wcześniej wymóg audio.pcm sprawiał,
        // że świeżo uzbrojona sesja wyglądała na nieuzbrojoną.
        // Demon pisze `TICK` do logu co 5 s, a w trakcie rozmowy rośnie też PCM. Stary plik
        // po zabitym procesie ma świeży wpis w preferencjach, ale zamarłe czasy plików —
        // bez tego warunku interfejs pokazywał „nagrywa", gdy demon już nie żył.
        val last = maxOf(
            File(dir, "daemon.log").lastModified(),
            File(dir, "audio.pcm").lastModified()
        )
        return System.currentTimeMillis() - last < HEARTBEAT_TIMEOUT_MS
    }

    /**
     * Pytamy o rejestr połączeń raz. Po odmowie nie wracamy z tym samym oknem przy każdym
     * uzbrojeniu — użytkownik wie, że może to włączyć w ustawieniach systemowych.
     */
    fun shouldAskForCallerPermission(context: Context): Boolean =
        !prefs(context).getBoolean(KEY_CALLER_ASKED, false)

    fun markCallerPermissionAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_CALLER_ASKED, true).apply()
    }

    /** Godzina uzbrojenia do paska na liście: `01:00` z nazwy katalogu sesji. */
    fun armedSinceLabel(context: Context): String? {
        val name = armedSession(context)?.name ?: return null
        val m = Regex("""\d{8}_(\d{2})(\d{2})""").find(name) ?: return null
        return m.groupValues[1] + ":" + m.groupValues[2]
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
        // Demon składa na końcu `audio.wav` — jego obecność znaczy „plik zamknięty”.
        // Przy wielogodzinnym nagraniu zapis WAV trwa dziesiątki sekund, więc limit jest długi,
        // a dodatkowo koniec poznajemy po wpisie `DONE` w logu.
        val log = File(dir, "daemon.log")
        while (waited < STOP_TIMEOUT_MS &&
            !File(dir, "audio.wav").exists() &&
            !runCatching { log.readText().contains("DONE ") }.getOrDefault(false)
        ) {
            delay(300)
            waited += 300
        }
        forgetArmed(context)
        CallStatusNotifier.hide(context)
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
        // Most ratunkowy: jeśli w katalogu zewnętrznym aplikacji leży klucz (wgrany z komputera
        // przez adb), używamy jego. Telefon na tym telefonie nie pokazuje już okna zgody dla
        // nowego klucza przez Wi-Fi, a klucz komputera jest zatwierdzony. To obejście do czasu
        // parowania kodem — usunąć razem z ekranem parowania.
        // Po sparowaniu telefon zna własny klucz aplikacji, więc mostek z komputerem nie jest
        // już potrzebny — używamy klucza z pamięci aplikacji.
        if (pl.teczar.szuflada.call.pairing.PairingState.pairedAt(context) != null) {
            return File(context.filesDir, "adb").apply { mkdirs() }
        }
        val bridged = File(context.getExternalFilesDir(null), "adb/id_rsa.pk8")
        if (bridged.isFile && bridged.length() > 0L) return bridged.parentFile!!
        val dir = File(context.filesDir, "adb")
        dir.mkdirs()
        return dir
    }

    /** Nazwa procesu demona widoczna w `ps` — po niej sprawdzamy, czy naprawdę wstał. */
    private const val DAEMON_NAME = "szuflada-call"

    /** Ta sama nazwa dla miejsc, które muszą ubić demona przy odwoływaniu dostępu. */
    fun daemonName(): String = DAEMON_NAME

    /**
     * Czy debugowanie bezprzewodowe jest włączone. Po restarcie telefon ustawia tu 0 (zmierzone),
     * a aplikacja nie może tego włączyć sama — wymaga to dotknięcia w ustawieniach.
     */
    fun wirelessDebuggingOn(context: Context): Boolean = runCatching {
        android.provider.Settings.Global.getInt(
            context.contentResolver,
            "adb_wifi_enabled"
        ) == 1
    }.getOrDefault(false)
    private const val KEY_CALLER_ASKED = "caller_asked"
    private const val KEY_ARMED = "armed_session"
    private const val STOP_TIMEOUT_MS = 120_000L
    // Demon pisze `TICK` co 5 s; 15 s daje dwa spóźnione znaki życia, zanim uznamy go za martwego.
    private const val HEARTBEAT_TIMEOUT_MS = 15_000L
}
