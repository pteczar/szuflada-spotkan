package pl.teczar.szuflada.call

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Kto dzwonił — jedyna informacja, której brakowało, by wpis nie nazywał się „Rozmowa · 01:00”.
 *
 * Numer przychodzącego połączenia jest w zdarzeniu PHONE_STATE, ale połączenia wychodzące go nie
 * podają; rejestr połączeń ma oba. Dlatego zamiast łapać zdarzenie w locie, po zakończeniu
 * nagrania szukamy wpisu pokrywającego się z nagraniem. Zaleta: działa też wtedy, gdy aplikacja
 * nie żyła w chwili połączenia i sesję znalazł dopiero import.
 *
 * Kontakty sprawdzamy osobno, bo `CACHED_NAME` w rejestrze bywa puste (numer spoza książki,
 * połączenie z innego konta). Brak uprawnień nie jest błędem: wpis zostaje bez tematu,
 * a użytkownik może go nazwać ręcznie jak dotąd.
 */
object CallerLookup {

    data class Caller(val label: String, val number: String?)

    private const val WINDOW_MS = 180_000L
    private const val MAX_ROWS = 12

    fun find(context: Context, startUtcMs: Long, endUtcMs: Long): Caller? {
        if (!hasCallLog(context)) return null
        return runCatching { query(context, startUtcMs, endUtcMs) }
            .onFailure { Log.w("Szuflada", "CALLER: rejestr połączeń nie odpowiedział (${it.message})") }
            .getOrNull()
    }

    fun hasCallLog(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    private fun query(context: Context, startUtcMs: Long, endUtcMs: Long): Caller? {
        val resolver: ContentResolver = context.contentResolver
        val selection = "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} <= ?"
        val args = arrayOf(
            (startUtcMs - WINDOW_MS).toString(),
            (endUtcMs + WINDOW_MS).toString()
        )
        val projection = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        var best: Triple<String?, String, Long>? = null
        resolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            selection,
            args,
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            var seen = 0
            while (cursor.moveToNext() && seen < MAX_ROWS) {
                seen++
                val number = cursor.getString(0)
                val cachedName = cursor.getString(1)
                val date = cursor.getLong(2)
                // Najbliższy początek rozmowy wygrywa: w oknie mogą leżeć dwie krótkie rozmowy.
                val distance = kotlin.math.abs(date - startUtcMs)
                val current = best
                if (current == null || distance < kotlin.math.abs(current.third - startUtcMs)) {
                    best = Triple(cachedName, number ?: "", distance)
                }
            }
        }
        val row = best ?: return null
        val name = row.first?.takeIf { it.isNotBlank() }
        val number = row.second.takeIf { it.isNotBlank() }
        val label = name ?: number ?: "Numer prywatny"
        val resolvedName = if (name == null && number != null) contactName(context, number) else null
        return Caller(resolvedName ?: label, number)
    }

    /** Nazwa z książki telefonicznej, gdy rejestr jej nie zapisał. */
    private fun contactName(context: Context, number: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        return runCatching {
            val uri = android.net.Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(number)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
