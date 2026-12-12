package pl.teczar.szuflada.call

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec

/**
 * Klucz, który daje tej aplikacji powłokę na telefonie — i jedyny sposób, żeby go odebrać.
 *
 * Wpis w `/data/misc/adb/adb_keys` jest poza zasięgiem aplikacji (katalog systemowy), więc
 * „odwołanie” skasowanie klucza u siebie kończy dopiero w połowie: telefon nadal pamięta odcisk.
 * Dlatego komunikat mówi wprost, co trzeba zrobić w opcjach programisty.
 */
object CallKeys {

    fun keyDir(context: Context): File = File(context.filesDir, "adb")

    fun keyFile(context: Context): File = File(keyDir(context), "id_rsa.pk8")

    /** Odcisk w formacie okna „Zezwól na debugowanie USB” (SHA-256, dwukropki). */
    fun fingerprint(context: Context): String? = runCatching {
        val file = keyFile(context)
        if (!file.isFile || file.length() == 0L) return null
        val key = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(file.readBytes())) as RSAPrivateCrtKey
        digest(AdbPubkey.encode(key))
    }.getOrNull()

    private fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

    /**
     * Zatrzymuje demona (jeśli da się połączyć), kasuje klucze i znacznik uzbrojenia.
     * Zwraca zdanie do pokazania w interfejsie.
     */
    fun revoke(context: Context): String {
        val stopped = runCatching {
            val adb = LocalAdb(context = context, keyDir = keyDir(context))
            try {
                adb.connectWireless()
                adb.shell("kill \$(pidof ${CallArmer.daemonName()}) 2>/dev/null; true")
                true
            } finally {
                adb.close()
            }
        }.getOrElse {
            Log.w("Szuflada", "Odwołanie: nie udało się zatrzymać demona (${it.message})")
            false
        }
        runCatching { CallArmer.forgetArmed(context) }
        val removed = listOf("id_rsa.pk8", "id_rsa.pub").count { name ->
            val file = File(keyDir(context), name)
            file.isFile && file.delete()
        }
        return buildString {
            append("Klucz aplikacji usunięty (pliki: $removed). ")
            append(
                if (stopped) "Demon nagrywania zatrzymany. "
                else "Demona nie udało się zatrzymać — sprawdź, czy debugowanie bezprzewodowe jest włączone. "
            )
            append(
                "Telefon nadal pamięta stary odcisk: żeby odebrać dostęp na dobre, wejdź w Opcje " +
                    "programisty i wybierz „Odwołaj autoryzacje debugowania USB”. " +
                    "Uwaga: nowy klucz trzeba zatwierdzić w oknie „Zezwól na debugowanie USB” — " +
                    "bez komputera zrobisz to tylko przez debugowanie bezprzewodowe, więc odwołanie " +
                    "przygotuj na moment, gdy masz pod ręką kabel i laptopa."
            )
        }
    }

    /** Ekran, na którym włącza się debugowanie bezprzewodowe i odwołuje autoryzacje. */
    fun developerSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
