package pl.teczar.szuflada.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Demon kończy nagrywanie sam (auto-stop po rozmowie albo po ciszy) i mówi o tym broadcastem.
 *
 * Po co: powiadomienie „Szuflada nagrywa rozmowy" żyje w SystemUI, a aplikacja może w tym momencie
 * nie działać — wtedy nikt go nie zgasi i pasek kłamie do następnego otwarcia Szuflady. Odbiornik
 * jest zadeklarowany w manifeście, więc system budzi nim proces aplikacji.
 *
 * Odbiornik jest `exported`, bo nadawcą jest proces powłoki (inny UID niż aplikacja). Nie zmienia
 * żadnych danych — tylko gasi powiadomienie i czyści znacznik uzbrojenia — więc obcy nadawca może
 * co najwyżej sprawić, że zniknie ikona nagrywania.
 */
class CallEndedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        Log.i("Szuflada", "CALL ended: gaszę powiadomienie i znacznik")
        runCatching { CallStatusNotifier.hide(context) }
        runCatching { CallArmer.forgetArmed(context) }
        // Nagranie leży już na dysku, ale do biblioteki trafia tylko wtedy, gdy ktoś je wciągnie.
        // Wcześniej robił to wyłącznie start procesu, więc po rozmowie trzeba było zabić aplikację
        // albo czekać do następnego uruchomienia — użytkownik widział pustą listę (13.12).
        val pending = goAsync()
        Thread {
            try {
                // Demon po wysłaniu broadcastu jeszcze domyka WAV i audio.json — import w tej
                // samej sekundzie trafiał na niegotowy plik i zgłaszał „M4A pusty lub uszkodzony"
                // (13.12, test właściciela: plik był w porządku, ostrzeżenie fałszywe).
                Thread.sleep(4000)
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
    }
}
