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
        data class Armed(val sessionId: String, val directory: String, val longLived: Boolean = false) : Result()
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
        val longLived = isLongLived(context)
        // Kontrolny katalog trybu długożyjącego nie ma audio — bez tego znacznika importer
        // liczyłby go jako sesję bez nagrania (#22).
        if (longLived) runCatching { File(directory, LIVE_CONTROL).createNewFile() }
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
            // Tryb długożyjący (#22) to argument `live`: demon czeka wtedy na kolejne rozmowy
            // i po każdej zamyka osobny katalog sesji, zamiast kończyć proces.
            // Katalogi po poprzednich uzbrojeniach długożyjących nie mają audio — sam log.
            cleanupControlDirs(root, directory)
            if (longLived) recoverStaleLiveSessions(root)
            val start = buildString {
                // Log czyścimy, żeby `READY` w środku nie pochodziło z poprzedniego uruchomienia.
                append(": > ").append(logFile).append(";")
                append(" CLASSPATH=").append(apkPath)
                append(" setsid /system/bin/app_process /system/bin")
                append(" --nice-name=").append(DAEMON_NAME)
                append(" ").append(CallDaemon::class.java.name)
                append(" ").append(directory.absolutePath)
                if (longLived) append(" live")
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
                rememberArmed(context, directory, longLived)
                // Bez tego jedynym dowodem uzbrojenia był komunikat, który znikał po kilku sekundach.
                CallStatusNotifier.show(context, directory.absolutePath, longLived)
                Log.i("Szuflada", "CALL arm: demon wystartował, sesja $sessionId pid=$pid live=$longLived")
                Result.Armed(sessionId, directory.absolutePath, longLived)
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
     * Kolejność dróg do adbd:
     * 1. „Druga brama" ([LoopbackDoor]) — port z `adb tcpip:<port>`, jeśli jest już otwarty
     *    w tym boocie telefonu: działa bez Wi-Fi i bez sieci.
     * 2. Gdy brama jest zamknięta i jest Wi-Fi: wireless debugging (TLS) → prośba `tcpip:<port>`
     *    → adbd restartuje się z portem bramy, łączymy się przez pętlę zwrotną.
     * 3. W buildzie debugowalnym stara ścieżka `127.0.0.1:5555` (odzyskiwanie telefonu).
     *
     * Brama ginie po restarcie telefonu (`service.adb.tcp.port` nie jest trwałe), więc po każdym
     * starcie otwiera ją pierwsze połączenie z Wi-Fi — potem nagrywanie działa już bez sieci.
     */
    private fun connect(adb: LocalAdb, context: Context) {
        val door = LoopbackDoor.port(context)
        if (tryLoopbackDoor(adb, door)) return

        if (!wifiConnected(context)) {
            if (!pl.teczar.szuflada.BuildConfig.DEBUG) {
                throw LocalAdb.Failure(
                    "Brak Wi-Fi, a brama bezprzewodowa jest zamknięta — po restarcie telefonu " +
                        "otwiera ją pierwsze połączenie z Wi-Fi. Włącz Wi-Fi choćby na chwilę " +
                        "i uzbrój ponownie; potem nagrywanie działa już bez Wi-Fi."
                )
            }
            adb.connect()
            return
        }

        val failure = runCatching { adb.connectWireless() }.exceptionOrNull()
        if (failure != null) {
            Log.w("Szuflada", "CALL arm: bezprzewodowo się nie udało (${failure.message})")
            // Ścieżka 5555 to zwykły tekst na wszystkich interfejsach: w wydaniu jej nie ma.
            // Zostaje w buildzie debugowalnym, żeby dało się odzyskać telefon po odwołaniu klucza.
            if (!pl.teczar.szuflada.BuildConfig.DEBUG) throw failure
            adb.connect()
            return
        }
        openDoorOverWireless(adb, door)
    }

    /** Brama otwarta (port z `tcpip`): łączy się przez pętlę zwrotną, bez Wi-Fi. */
    private fun tryLoopbackDoor(adb: LocalAdb, door: Int): Boolean = try {
        adb.connect(port = door)
        true
    } catch (e: Throwable) {
        adb.close()
        false
    }

    /**
     * Połączeni przez TLS: prosimy adbd o port bramy i czekamy, aż wstanie na nowo.
     * Adbd restartuje się z `service.adb.tcp.port`, a nasze połączenie TLS pada razem z tym
     * restartem — dlatego po prośbie zamykamy je i łączymy się od nowa przez pętlę.
     */
    private fun openDoorOverWireless(adb: LocalAdb, door: Int) {
        val reply = adb.requestTcpip(door)
        Log.i("Szuflada", "CALL arm: tcpip:$door -> ${reply.trim().ifEmpty { "brak odpowiedzi" }}")
        adb.close()
        var last: Throwable? = null
        for (attempt in 1..24) {
            Thread.sleep(250)
            try {
                adb.connect(port = door)
                Log.i("Szuflada", "CALL arm: brama otwarta na 127.0.0.1:$door")
                return
            } catch (e: Throwable) {
                last = e
            }
        }
        throw LocalAdb.Failure(
            "Debugowanie bezprzewodowe działa, ale adbd nie otworzył portu bramy ($door): " +
                "${last?.message ?: "brak połączenia"}. Włącz i wyłącz „Debugowanie " +
                "bezprzewodowe” w opcjach programisty i spróbuj ponownie."
        )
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

    private fun rememberArmed(context: Context, directory: File, longLived: Boolean) {
        prefs(context).edit()
            .putString(KEY_ARMED, directory.absolutePath)
            .putBoolean(KEY_ARMED_LIVE, longLived)
            .apply()
    }

    fun forgetArmed(context: Context) {
        prefs(context).edit().remove(KEY_ARMED).remove(KEY_ARMED_LIVE).apply()
    }

    /** Czy uzbrojenie jest w trybie długożyjącym (#22): demon czeka na kolejne rozmowy. */
    fun armedLive(context: Context): Boolean = prefs(context).getBoolean(KEY_ARMED_LIVE, false)

    /**
     * Tryb długożyjący był uzbrojony, a demona nie ma (ktoś go ubił albo padł) — aplikacja musi
     * to powiedzieć wprost, bo cisza wygląda tak samo jak „wszystko działa” (#22).
     */
    fun armedLongLiveDead(context: Context): Boolean =
        armedLive(context) && armedSession(context) != null && !isArmed(context)

    /** Czy następne uzbrojenie ma być długożyjące (przełącznik w ustawieniach). */
    fun isLongLived(context: Context): Boolean = prefs(context).getBoolean(KEY_LONG_LIVE, false)

    fun setLongLived(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LONG_LIVE, enabled).apply()
    }

    /**
     * Sesje trybu długożyjącego, po których demon zginął bez domknięcia (#22): została po nim
     * flaga `audio.active`. Przy kolejnym uzbrojeniu nikt już w nich nie pisze, więc dajemy
     * importerowi `audio.done`, żeby rozmowa nie przepadła — nawet bez WAV-a i sidecara,
     * z samego PCM.
     */
    internal fun recoverStaleLiveSessions(root: File) {
        val dirs = root.listFiles()
            ?.filter { it.isDirectory && File(it, "audio.active").isFile }
            .orEmpty()
        for (dir in dirs) {
            runCatching {
                File(dir, "audio.active").delete()
                File(dir, "audio.done").createNewFile()
                Log.i("Szuflada", "CALL live: domykam porzuconą sesję ${dir.name}")
            }
        }
    }

    /** Katalogi sterujące po dawniejszych uzbrojeniach długożyjących (#22) nie mają audio. */
    internal fun cleanupControlDirs(root: File, keep: File?) {
        root.listFiles()
            ?.filter { it.isDirectory && File(it, LIVE_CONTROL).isFile && it != keep }
            ?.forEach { runCatching { it.deleteRecursively() } }
    }

    /**
     * Kończy nagranie i od razu wprowadza je do biblioteki.
     *
     * Plik zamyka sam demon, gdy zobaczy znacznik — dlatego najpierw czekamy, aż proces zniknie:
     * import czytający plik w trakcie zapisu zrobiłby wpis z uciętym nagraniem.
     */
    suspend fun stopAndImport(context: Context): String = withContext(Dispatchers.IO) {
        val dir = armedSession(context) ?: return@withContext "Nic nie jest nagrywane."
        val longLived = armedLive(context)
        stop(dir.absolutePath)
        var waited = 0
        // Demon składa na końcu `audio.wav` — jego obecność znaczy „plik zamknięty”.
        // Przy wielogodzinnym nagraniu zapis WAV trwa dziesiątki sekund, więc limit jest długi,
        // a dodatkowo koniec poznajemy po wpisie `DONE` w logu.
        val log = File(dir, "daemon.log")
        while (waited < STOP_TIMEOUT_MS &&
            !File(dir, "audio.wav").exists() &&
            !daemonDone(runCatching { log.readText() }.getOrDefault(""))
        ) {
            delay(300)
            waited += 300
        }
        forgetArmed(context)
        CallStatusNotifier.hide(context)
        // Kontrolny katalog trybu długożyjącego nie ma audio — po demonie zostaje sam log.
        if (longLived) runCatching { dir.deleteRecursively() }
        val outcome = CallImporter.importPendingNow(context)
        if (outcome.imported > 0) {
            "Rozmowa zapisana w bibliotece."
        } else if (longLived) {
            "Nagrywanie do wyłączenia zatrzymane — nowych rozmów nie było."
        } else {
            "Nagranie zatrzymane, ale nie powstał wpis — sprawdź bibliotekę."
        }
    }

    /**
     * Czy demon skończył pracę — po wpisie w logu kontrolnym.
     *
     * Samo `DONE ` nie wystarcza: w trybie długożyjącym po pierwszej rozmowie log ma linię
     * `BROADCAST pl.teczar.szuflada.CALL_SEGMENT_DONE at=…`, która zawiera `DONE ` (spacja po
     * `DONE`). Pętla w `stopAndImport` kończyła się wtedy od razu, katalog kontrolny z
     * `audio.stop` znikał, zanim demon go zobaczył, i demon żył dalej po „Zatrzymaj” (2026-12-22).
     */
    internal fun daemonDone(logText: String): Boolean =
        logText.contains("DONE live at=") || logText.contains("DONE bytes=")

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
    private const val KEY_ARMED_LIVE = "armed_long_lived"
    private const val KEY_LONG_LIVE = "long_lived_mode"
    /** Znacznik kontrolnego katalogu trybu długożyjącego — importer go nie rusza (#22). */
    const val LIVE_CONTROL = "live.control"
    private const val STOP_TIMEOUT_MS = 120_000L
    // Demon pisze `TICK` co 5 s; 15 s daje dwa spóźnione znaki życia, zanim uznamy go za martwego.
    private const val HEARTBEAT_TIMEOUT_MS = 15_000L
}
