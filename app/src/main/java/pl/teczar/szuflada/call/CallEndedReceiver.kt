package pl.teczar.szuflada.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Demon mówi o zamknięciu nagrania broadcastem:
 * - `CALL_ENDED` — koniec uzbrojenia: powiadomienie „Szuflada nagrywa rozmowy” żyje w SystemUI,
 *   a aplikacja może w tym momencie nie działać — bez odbiornika pasek kłamałby do otwarcia
 *   Szuflady;
 * - `CALL_SEGMENT_DONE` — tryb długożyjący (#22): skończyła się jedna rozmowa, demon żyje dalej
 *   i czeka na następną. Wtedy nie gasimy powiadomienia ani znacznika uzbrojenia — tylko
 *   wciągamy świeżą sesję do biblioteki.
 *
 * Odbiornik jest `exported`, bo nadawcą jest proces powłoki (inny UID niż aplikacja). Nie zmienia
 * danych poza kolejką importu i znacznikiem uzbrojenia, więc obcy nadawca może co najwyżej sprawić,
 * że zniknie ikona nagrywania.
 */
class CallEndedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION && action != ACTION_SEGMENT_DONE) return
        val finalEnd = action == ACTION
        if (finalEnd) {
            Log.i("Szuflada", "CALL ended: gaszę powiadomienie i znacznik")
            runCatching { CallStatusNotifier.hide(context) }
            runCatching { CallArmer.forgetArmed(context) }
        } else {
            Log.i("Szuflada", "CALL segment done: wciągam rozmowę do biblioteki")
        }
        // Nagranie leży już na dysku, ale do biblioteki trafia tylko wtedy, gdy ktoś je wciągnie.
        // Wcześniej robił to wyłącznie start procesu, więc po rozmowie trzeba było zabić aplikację
        // albo czekać do następnego uruchomienia — użytkownik widział pustą listę (13.12).
        val pending = goAsync()
        Thread {
            try {
                if (finalEnd) {
                    // Demon po wysłaniu broadcastu jeszcze domyka WAV i audio.json — import w tej
                    // samej sekundzie trafiał na niegotowy plik i zgłaszał „M4A pusty lub uszkodzony”
                    // (13.12, test właściciela: plik był w porządku, ostrzeżenie fałszywe).
                    Thread.sleep(4000)
                }
                kotlinx.coroutines.runBlocking {
                    CallImporter.importPendingNow(context.applicationContext)
                }
            } catch (t: Throwable) {
                Log.w("Szuflada", "CALL import po rozmowie nie powiódł się: " + t.message)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION = "pl.teczar.szuflada.CALL_ENDED"
        const val ACTION_SEGMENT_DONE = "pl.teczar.szuflada.CALL_SEGMENT_DONE"
    }
}
