package pl.teczar.szuflada.call

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.io.File
import kotlin.concurrent.thread

/**
 * Sondaż etapu 0: czy aplikacja potrafi sama znaleźć port bezprzewodowego adbd przez mDNS
 * (`_adb-tls-connect._tcp`), czy trzeba go wpisywać ręcznie.
 *
 * Uruchamiane znacznikiem `tls_discover`; wynik w logu `Szuflada: NSDPROBE …` i w pliku
 * `tls_discover_result.txt`. Do usunięcia po pomiarze.
 */
object NsdProbe {

    private const val TAG = "Szuflada: NSDPROBE"
    private const val SERVICE = "_adb-tls-connect._tcp"

    fun run(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val result = File(dir, "tls_discover_result.txt")
        val lines = StringBuilder()
        fun note(line: String) {
            Log.i(TAG, line)
            lines.appendLine(line)
            runCatching { result.writeText(lines.toString()) }
        }

        thread(name = "nsd-probe") {
            val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
            if (manager == null) {
                note("BŁĄD: brak NsdManager")
                return@thread
            }
            note("start, szukam $SERVICE")

            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) =
                    note("StartDiscovery FAILED kod=$errorCode")

                override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) =
                    note("StopDiscovery FAILED kod=$errorCode")

                override fun onDiscoveryStarted(serviceType: String?) = note("discovery wystartowało")

                override fun onDiscoveryStopped(serviceType: String?) = note("discovery zatrzymane")

                override fun onServiceFound(info: NsdServiceInfo) {
                    note("ZNALEZIONO: ${info.serviceName} typ=${info.serviceType}")
                    manager.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) =
                            note("resolve FAILED ${info.serviceName} kod=$errorCode")

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: "?"
                            note("ROZWIĄZANE: ${info.serviceName} -> $host:${info.port}")
                        }
                    })
                }

                override fun onServiceLost(info: NsdServiceInfo) =
                    note("utracono: ${info.serviceName}")
            }

            try {
                manager.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
                Thread.sleep(6_000)
                runCatching { manager.stopServiceDiscovery(listener) }
                Thread.sleep(500)
                note("koniec")
            } catch (t: Throwable) {
                note("WYJĄTEK: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }
}
