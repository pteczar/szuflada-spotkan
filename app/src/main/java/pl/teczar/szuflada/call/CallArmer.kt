package pl.teczar.szuflada.call

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

        val adb = LocalAdb(keyDir = appKeyDir(context), onApprovalNeeded = onApprovalNeeded)
        return try {
            adb.connect()
            // `setsid` odcina demona od sesji adb: bez tego ginie razem z połączeniem
            // i zostaje sam plik PCM bez nagłówka WAV. Nazwa `szuflada-call` jest potrzebna,
            // żeby sprawdzić, że proces naprawdę wstał — `ps` pokazuje binarkę, nie klasę.
            val start = buildString {
                append("CLASSPATH=").append(apkPath)
                append(" setsid /system/bin/app_process /system/bin")
                append(" --nice-name=").append(DAEMON_NAME)
                append(" ").append(CallDaemon::class.java.name)
                append(" ").append(directory.absolutePath)
                append(" >/dev/null 2>&1 &")
            }
            adb.shell(start)
            Thread.sleep(1_500)
            val running = adb.shell("ps -A | grep -c $DAEMON_NAME")
                .trim().toIntOrNull() ?: 0
            if (running > 0) {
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

    /** Zatrzymuje nagrywanie: demon kończy plik i sam się wyłącza. */
    fun stop(directory: String): Boolean {
        val marker = File(directory, "audio.stop")
        return runCatching { marker.createNewFile() }.getOrDefault(false)
    }

    private fun appKeyDir(context: Context): File {
        val dir = File(context.filesDir, "adb")
        dir.mkdirs()
        return dir
    }

    /** Nazwa procesu demona widoczna w `ps` — po niej sprawdzamy, czy naprawdę wstał. */
    private const val DAEMON_NAME = "szuflada-call"
}
