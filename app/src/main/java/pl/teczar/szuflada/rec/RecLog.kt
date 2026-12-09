package pl.teczar.szuflada.rec

import android.content.Context
import android.util.Log
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Dziennik cyklu życia nagrania. Wyłącznie diagnostyka: zdarzenia i liczby,
 * żadnych treści ani danych osobowych. Plik leży w katalogu zewnętrznym
 * aplikacji, więc da się go pobrać przez adb bez roota.
 */
internal object RecLog {

    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private const val MAX_BYTES = 512L * 1024L

    private val lock = Any()

    @Volatile
    private var dir: File? = null

    fun init(context: Context) {
        if (dir != null) return
        synchronized(lock) {
            if (dir != null) return
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            dir = File(base, "diag").apply { mkdirs() }
        }
    }

    fun event(name: String, detail: String = "") {
        val line = (LocalTime.now().format(timeFormat) + " " + name + " " + detail).trim()
        Log.i("Szuflada", "REC $line")
        val target = dir ?: return
        runCatching {
            synchronized(lock) {
                val file = File(target, "rec.log")
                if (file.length() > MAX_BYTES) {
                    val old = File(target, "rec.log.1")
                    if (old.exists()) old.delete()
                    file.renameTo(old)
                }
                file.appendText(line + "\n")
            }
        }
    }
}
