package pl.teczar.szuflada.call

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.io.IOException
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Znajduje port bezprzewodowego `adbd` przez mDNS (`_adb-tls-connect._tcp`).
 *
 * Dlaczego tak: port jest losowy i zmienia się przy każdym restarcie `adbd` (zmierzone:
 * 38789 → 39249 → 41651 → 38585) i nie ma go w żadnej property ani w `Settings.Global`.
 *
 * Pułapki zmierzone na urządzeniu:
 * - `resolveService` wywołane równolegle dla tej samej usługi kończy się `FAILURE_ALREADY_ACTIVE`,
 *   więc rozwiązujemy pojedynczo i pamiętamy już widziane nazwy;
 * - w sieci mogą wisieć ogłoszenia innych urządzeń (np. serwera adb na laptopie), dlatego
 *   kandydat liczy się tylko wtedy, gdy odpowiada na `127.0.0.1` — obcy port na loopbacku
 *   telefonu milczy.
 */
object WirelessDiscovery {

    class Failure(message: String, cause: Throwable? = null) : IOException(message, cause)

    private const val TAG = "Szuflada: NSD"
    private const val SERVICE = "_adb-tls-connect._tcp"
    private const val DISCOVERY_TIMEOUT_MS = 4_000L
    private const val PROBE_TIMEOUT_MS = 600
    private const val A_CNXN = 0x4e584e43
    private const val A_STLS = 0x534c5453
    private const val WIRELESS_VERSION = 0x01000001

    fun findPort(context: Context): Int {
        // Port żyje tak długo, jak działa adbd — więc ostatni działający warto sprawdzić pierwszy.
        // To ratuje sytuację, w której mDNS na tej Motoroli przestaje ogłaszać usługę po przełączeniu
        // debugowania (zmierzone: ogłoszenie jest, potem go nie ma, a port nadal odpowiada).
        cachedPort(context)?.let { cached ->
            if (answersOnLoopback(cached)) {
                Log.i(TAG, "port z pamięci $cached odpowiada")
                return cached
            }
            Log.i(TAG, "port z pamięci $cached już nie odpowiada")
        }
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
            ?: throw Failure("Telefon nie udostępnia wyszukiwania usług sieciowych")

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
            throw Failure("Nie udało się wyszukać usługi adb: ${e.message}", e)
        }

        val seen = HashSet<String>()
        try {
            started.await(DISCOVERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            // Dopiero teraz budżet: uruchomienie wyszukiwania samo potrafi zjeść sekundę.
            val deadline = System.currentTimeMillis() + DISCOVERY_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val info = queue.poll(250, TimeUnit.MILLISECONDS) ?: continue
                if (!seen.add(info.serviceName)) continue
                Log.i(TAG, "znaleziono ${info.serviceName}")
                val port = resolve(manager, info) ?: continue
                val answers = answersOnLoopback(port)
                Log.i(TAG, "port $port, odpowiada na loopbacku: $answers")
                if (answers) {
                    rememberPort(context, port)
                    return port
                }
            }
            Log.w(TAG, "budżet minął, usług: ${seen.size}")
        } finally {
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        Log.i(TAG, "mDNS nic nie dał, skanuję porty lokalne")
        scanForPort(context)?.let { return it }
        throw Failure(
            "Nie znaleziono portu debugowania bezprzewodowego. Włącz „Debugowanie bezprzewodowe”" +
                " w opcjach programisty i spróbuj ponownie."
        )
    }

    private fun resolve(manager: NsdManager, info: NsdServiceInfo): Int? {
        var port = 0
        val done = CountDownLatch(1)
        try {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "resolve ${info.serviceName} nie udało się, kod=$errorCode")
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
        return port.takeIf { it in 1..65535 }
    }

    /**
     * Zapasowa droga, gdy mDNS milczy: `adbd` słucha na loopbacku, więc port można znaleźć bez
     * uprawnień, próbując go zająć — `bind` kończy się `EADDRINUSE`, gdy ktoś już słucha.
     * Potem kandydaci są filtrowani po powitaniu `STLS`, żeby nie pomylić adbd z inną usługą.
     *
     * Zmierzone na telefonie: 65 535 portów w 6,7 s, 37 zajętych, adbd rozpoznany jednoznacznie.
     */
    private fun scanForPort(context: Context): Int? {
        val ranges = listOf(32768..65535, 1024..32767)
        for (range in ranges) {
            val busy = ArrayList<Int>()
            for (port in range) {
                val probe = ServerSocket()
                try {
                    probe.reuseAddress = false
                    probe.bind(InetSocketAddress("127.0.0.1", port))
                } catch (e: Exception) {
                    busy.add(port)
                } finally {
                    runCatching { probe.close() }
                }
            }
            val found = filterAdbPorts(busy).firstOrNull() ?: continue
            rememberPort(context, found)
            return found
        }
        return null
    }

    /** Sprawdza kandydatów równolegle: adbd odpowiada `STLS` natychmiast, reszta milczy. */
    private fun filterAdbPorts(ports: List<Int>): List<Int> {
        if (ports.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(8)
        return try {
            val tasks = ports.map { port -> pool.submit<Int?> { if (speaksStls(port)) port else null } }
            tasks.mapNotNull { it.get(2, TimeUnit.SECONDS) }
        } catch (e: Exception) {
            emptyList()
        } finally {
            pool.shutdownNow()
        }
    }

    private fun speaksStls(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 150)
            socket.soTimeout = 300
            val out = socket.getOutputStream()
            out.write(packet(A_CNXN, WIRELESS_VERSION, 256 * 1024, ByteArray(0)))
            out.flush()
            val header = ByteArray(24)
            DataInputStream(socket.getInputStream()).readFully(header)
            readInt(header, 0) == A_STLS
        }
    } catch (e: Exception) {
        false
    }

    private fun packet(command: Int, arg0: Int, arg1: Int, payload: ByteArray): ByteArray {
        val header = ByteArray(24)
        fun put(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            header[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            header[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }
        put(0, command)
        put(4, arg0)
        put(8, arg1)
        put(12, payload.size)
        put(16, 0)
        put(20, command.inv())
        return header + payload
    }

    private fun readInt(buffer: ByteArray, offset: Int): Int =
        (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
            ((buffer[offset + 3].toInt() and 0xFF) shl 24)

    private fun prefs(context: Context) =
        context.getSharedPreferences("adb_wireless", Context.MODE_PRIVATE)

    private fun cachedPort(context: Context): Int? =
        prefs(context).getInt("port", 0).takeIf { it in 1..65535 }

    private fun rememberPort(context: Context, port: Int) {
        prefs(context).edit().putInt("port", port).apply()
    }

    private fun answersOnLoopback(port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), PROBE_TIMEOUT_MS) }
        true
    } catch (e: IOException) {
        false
    }
}
