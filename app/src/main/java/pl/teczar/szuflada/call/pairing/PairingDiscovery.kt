package pl.teczar.szuflada.call.pairing

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Szuka okna „Paruj urządzenie z kodem" w sieci lokalnej (`_adb-tls-pairing._tcp`).
 *
 * Po co: port parowania jest losowy i widoczny tylko w Ustawieniach, a okno zamyka się przy
 * przejściu do innej aplikacji. Zamiast przepisywać pięć cyfr, aplikacja sama znajduje
 * ogłoszenie adbd i podstawia port — zostaje wpisać sześciocyfrowy kod.
 *
 * Ogłoszenie istnieje tylko wtedy, gdy okno parowania jest otwarte, więc brak wyniku nie jest
 * błędem — to normalna sytuacja, gdy nikt nie paruje.
 */
internal object PairingDiscovery {

    private const val TAG = "Szuflada: NSD"
    private const val SERVICE = "_adb-tls-pairing._tcp"

    data class Found(val port: Int, val name: String)

    /** Blokuje wątek wołającego — wywoływać z `Dispatchers.IO`. */
    fun find(context: Context, timeoutMs: Long = 8_000): Found? {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return null
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        val started = CountDownLatch(1)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = started.countDown()
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String?) = started.countDown()
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                queue.offer(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        try {
            manager.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Throwable) {
            Log.w(TAG, "PAIR_NSD start nie udał się: ${e.message}")
            return null
        }

        val seen = HashSet<String>()
        try {
            started.await(3_000, TimeUnit.MILLISECONDS)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val info = queue.poll(250, TimeUnit.MILLISECONDS) ?: continue
                if (!seen.add(info.serviceName)) continue
                Log.i(TAG, "PAIR_NSD znaleziono ${info.serviceName}")
                val port = resolve(manager, info)
                if (port != null && port in 1..65535) {
                    Log.i(TAG, "PAIR_NSD port=$port")
                    return Found(port, info.serviceName)
                }
            }
            Log.i(TAG, "PAIR_NSD brak okna parowania (usług: ${seen.size})")
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        return null
    }

    private fun resolve(manager: NsdManager, info: NsdServiceInfo): Int? {
        var port = 0
        val done = CountDownLatch(1)
        try {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "PAIR_NSD resolve ${info.serviceName} kod=$errorCode")
                    done.countDown()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    port = info.port
                    done.countDown()
                }
            })
        } catch (e: Throwable) {
            return null
        }
        done.await(1_500, TimeUnit.MILLISECONDS)
        return port.takeIf { it > 0 }
    }
}
