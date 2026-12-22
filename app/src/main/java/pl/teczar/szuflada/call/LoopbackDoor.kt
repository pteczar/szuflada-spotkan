package pl.teczar.szuflada.call

import android.content.Context
import android.util.Log
import java.util.Random

/**
 * „Druga brama" adbd: port z `adb tcpip:<port>`, który żyje bez Wi-Fi aż do restartu telefonu.
 *
 * Wireless debugging jest dostępne tylko z włączonym Wi-Fi (AOSP wyłącza je przy rozłączeniu
 * sieci: `AdbDebuggingManager` ustawia wtedy `ADB_WIFI_ENABLED=0` i serwer TLS gaśnie). Adbd ma
 * jednak drugie wejście — serwis `tcpip:<port>` (ten sam, którego używa `adb tcpip` z komputera):
 * ustawia `service.adb.tcp.port` i restartuje adbd, a wtedy słucha on na tym porcie na wszystkich
 * interfejsach, także na pętli zwrotnej `127.0.0.1`. Z włączonym „USB debugging" adbd przeżywa
 * zniknięcie Wi-Fi (`AdbService.stopAdbd()` zatrzymuje go tylko, gdy OBA debugowania są wyłączone),
 * więc port działa cały dzień bez sieci. Port ginie po restarcie telefonu (`service.*` nie jest
 * trwałe) — po każdym starcie otwiera go pierwsze połączenie z Wi-Fi (prośba `tcpip:<port>` idzie
 * przez sesję TLS wireless-debugging).
 *
 * Numer portu jest losowy z zakresu dynamicznego (61000–65535), stały dla instalacji. Losowy,
 * żeby nie trafiać w domyślne 5555 (skanowane przez skrypty) ani w porty zarejestrowane, których
 * telefon mógłby już używać.
 */
object LoopbackDoor {

    const val MIN_PORT = 61000
    const val MAX_PORT = 65535

    private const val PREFS = "calls"
    private const val KEY_PORT = "loopback_port"
    private const val TAG = "Szuflada"

    /** Port tej instalacji; przy pierwszym użyciu losowany i zapamiętany. */
    fun port(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getInt(KEY_PORT, 0)
        if (isOurs(stored)) return stored
        val picked = randomPort(Random())
        prefs.edit().putInt(KEY_PORT, picked).apply()
        Log.i(TAG, "CALL door: wylosowano port bramy $picked")
        return picked
    }

    /** Losuje numer portu z zakresu dynamicznego; [random] podstawialny w testach. */
    fun randomPort(random: Random = Random()): Int =
        MIN_PORT + random.nextInt(MAX_PORT - MIN_PORT + 1)

    /** Czy zapisana liczba to port bramy — stare/śmieciowe wpisy z preferencji nie mogą nim zostać. */
    fun isOurs(value: Int): Boolean = value in MIN_PORT..MAX_PORT
}
