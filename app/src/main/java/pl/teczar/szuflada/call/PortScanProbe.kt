package pl.teczar.szuflada.call

import android.content.Context
import android.net.nsd.NsdManager
import android.os.SystemClock
import android.util.Log
import java.io.DataInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Sondaż: mDNS na tej Motoroli przestaje ogłaszać `_adb-tls-connect._tcp`, choć `adbd` nadal
 * słucha. Ten plik mierzy zapasową metodę szukania portu bez żadnych uprawnień: skan lokalnych
 * portów przez próbę zajęcia ich (`bind` kończy się `EADDRINUSE`, gdy ktoś słucha), a potem
 * filtr po powitaniu `STLS`.
 *
 * Uruchamiane znacznikiem `tls_scan`; do usunięcia po pomiarze.
 */
object PortScanProbe {

    private const val TAG = "Szuflada: SCAN"
    private const val A_CNXN = 0x4e584e43
    private const val A_STLS = 0x534c5453
    private const val VERSION = 0x01000001

    fun run(context: Context) {
        val output = File(context.getExternalFilesDir(null) ?: context.filesDir, "tls_scan.txt")
        val lines = StringBuilder()
        fun note(line: String) {
            Log.i(TAG, line)
            lines.appendLine(line)
            runCatching { output.writeText(lines.toString()) }
        }

        thread(name = "port-scan") {
            val started = SystemClock.elapsedRealtime()
            val busy = ArrayList<Int>()
            for (port in 1024..65535) {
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
            note("skan ${SystemClock.elapsedRealtime() - started} ms, zajętych portów: ${busy.size}")

            val found = ArrayList<Int>()
            for (port in busy) {
                if (speaksStls(port)) found.add(port)
            }
            note("porty adbd: $found")
            note(busy.joinToString(","))
        }
    }

    private fun speaksStls(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 250)
            socket.soTimeout = 400
            socket.getOutputStream().write(packet(A_CNXN, VERSION, 256 * 1024, ByteArray(0)))
            socket.getOutputStream().flush()
            val header = ByteArray(24)
            DataInputStream(socket.getInputStream()).readFully(header)
            val command = (header[0].toInt() and 0xFF) or
                ((header[1].toInt() and 0xFF) shl 8) or
                ((header[2].toInt() and 0xFF) shl 16) or
                ((header[3].toInt() and 0xFF) shl 24)
            command == A_STLS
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
}
