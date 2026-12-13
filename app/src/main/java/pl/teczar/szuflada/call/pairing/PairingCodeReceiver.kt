package pl.teczar.szuflada.call.pairing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import pl.teczar.szuflada.call.CallKeys
import pl.teczar.szuflada.call.LocalAdb

/**
 * Odbiera kod wpisany w powiadomieniu i od razu paruje.
 *
 * Tu nie ma interfejsu: użytkownik ma otwarte Ustawienia z kodem na ekranie, więc cała praca
 * dzieje się w tle, a wynik wraca powiadomieniem. Port znajdujemy przez mDNS, bo okno parowania
 * jest w tej chwili otwarte i się ogłasza.
 */
class PairingCodeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(PairingNotifier.EXTRA_CODE)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (code.isEmpty()) return

        val results = goAsync()
        val appContext = context.applicationContext
        Thread({
            try {
                PairingNotifier.progress(appContext, "Szukam okna parowania w sieci…")
                val found = PairingDiscovery.find(appContext, timeoutMs = 6_000)
                if (found == null) {
                    PairingNotifier.result(
                        appContext,
                        false,
                        "Nie widzę okna parowania. Otwórz je w Ustawieniach i spróbuj ponownie — " +
                            "kod jest ważny tylko przy otwartym oknie."
                    )
                    return@Thread
                }
                val host = localPairingAddress()
                if (host == null) {
                    PairingNotifier.result(appContext, false, "Brak adresu Wi-Fi — włącz Wi-Fi.")
                    return@Thread
                }
                Log.i(TAG, "PAIR_NOTIF port=${found.port} host=$host")
                PairingNotifier.progress(appContext, "Łączę się z telefonem, port ${found.port}…")
                val key = LocalAdb(appContext, keyDir = CallKeys.keyDir(appContext)).applicationKey()
                val outcome = PairingClient.pair(host, found.port, code, key)
                if (!outcome.ok) {
                    PairingNotifier.result(appContext, false, outcome.message)
                    return@Thread
                }
                // Jak wyżej: sukces protokołu nie jest dowodem — dowodem jest powłoka.
                PairingNotifier.progress(appContext, "Klucz przyjęty, sprawdzam połączenie…")
                val check = PairingState.verify(appContext)
                PairingNotifier.result(appContext, check.paired, check.message)
            } catch (e: Exception) {
                Log.w(TAG, "PAIR_NOTIF ${e.javaClass.simpleName}: ${e.message}")
                PairingNotifier.result(appContext, false, e.message ?: e.javaClass.simpleName)
            } finally {
                results.finish()
            }
        }, "pairing-notification").start()
    }

    private companion object {
        const val TAG = "Szuflada"
    }
}
