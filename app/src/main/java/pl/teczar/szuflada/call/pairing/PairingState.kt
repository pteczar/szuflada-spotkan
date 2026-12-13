package pl.teczar.szuflada.call.pairing

import android.content.Context
import android.util.Log
import pl.teczar.szuflada.call.LocalAdb
import java.io.File

/**
 * Stan parowania: czy telefon zna klucz aplikacji.
 *
 * Sama informacja „powiodło się" nie wystarcza — klucz może zostać później odwołany
 * („Odwołaj autoryzacje", przełączenie debugowania, nowy telefon). Dlatego stan sprawdzamy
 * naprawdę: łączymy się z adbd kluczem aplikacji i uruchamiamy polecenie. Dopiero odpowiedź
 * z powłoki jest dowodem, że klucz jest zaufany.
 */
internal object PairingState {

    private const val TAG = "Szuflada"
    private const val TAG_PREFS = "calls"
    private const val KEY_AT = "pairingPairedAt"
    private const val PROBE = "echo szuflada-paired"

    fun pairedAt(context: Context): Long? =
        context.getSharedPreferences(TAG_PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_AT, 0L)
            .takeIf { it > 0L }

    fun markPaired(context: Context) {
        context.getSharedPreferences(TAG_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_AT, System.currentTimeMillis())
            .apply()
        Log.i(TAG, "PAIR_STATE paired")
    }

    fun forget(context: Context) {
        context.getSharedPreferences(TAG_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AT)
            .apply()
        Log.i(TAG, "PAIR_STATE forgotten")
    }

    /**
     * Sprawdza naprawdę, nie z pamięci. Blokuje — wywoływać z `Dispatchers.IO`.
     * Sukces zapisuje datę, porażka ją czyści (klucz mógł zostać odwołany).
     */
    fun verify(context: Context): Result {
        val keyDir = File(context.filesDir, "adb")
        val adb = LocalAdb(context = context, keyDir = keyDir)
        return try {
            adb.connectWireless()
            val answer = adb.shell(PROBE).trim()
            if (answer.contains("szuflada-paired")) {
                markPaired(context)
                Result(true, "Połączono kluczem aplikacji — telefon zna ten klucz.")
            } else {
                forget(context)
                Result(false, "Telefon odpowiedział, ale nie tą powłoką: ${answer.take(80)}")
            }
        } catch (e: Exception) {
            // Odmowa klucza to fakt trwały; brak Wi-Fi, wyłączone debugowanie albo zajęty port
            // to chwilowa przeszkoda i nie wolno nimi kasować zapisanego sparowania.
            val message = e.message.orEmpty()
            val rejected = listOf("uwierzytelnien", "odrzucił", "AUTH").any { message.contains(it, ignoreCase = true) }
            if (rejected) forget(context)
            Log.w(TAG, "PAIR_CHECK ${e.javaClass.simpleName}: $message rejected=$rejected")
            Result(
                false,
                if (rejected) "Telefon nie zna już klucza aplikacji: $message"
                else "Nie udało się teraz sprawdzić połączenia (sieć, debugowanie bezprzewodowe): $message"
            )
        } finally {
            runCatching { adb.close() }
        }
    }

    data class Result(val paired: Boolean, val message: String)
}
