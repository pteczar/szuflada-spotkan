package pl.teczar.szuflada.auth

import android.content.Context
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager
import androidx.core.content.edit

/**
 * Stan przełącznika blokady aplikacji (#32): prefs + pytanie systemu, czy jest czym
 * uwierzytelnić się (odcisk/twarz albo kod PIN ekranu blokady).
 */
object AppLock {

    private const val PREFS = "szuflada.applock"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TIMEOUT = "timeoutMs"

    /**
     * Odcisk/twarz (`BIOMETRIC_WEAK`) albo kod PIN/wzór ekranu blokady (`DEVICE_CREDENTIAL`).
     * Na BOOX-ie bez czytnika odcisku zostaje samo okno PIN — systemowe, bez własnej klawiatury.
     */
    const val ALLOWED = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit(commit = true) { putBoolean(KEY_ENABLED, enabled) }

    fun timeoutMs(context: Context): Long =
        AuthLockPolicy.normalizeTimeout(
            prefs(context).getLong(KEY_TIMEOUT, AuthLockPolicy.DEFAULT_TIMEOUT_MS)
        )

    fun setTimeoutMs(context: Context, timeoutMs: Long) =
        prefs(context).edit(commit = true) {
            putLong(KEY_TIMEOUT, AuthLockPolicy.normalizeTimeout(timeoutMs))
        }

    /**
     * Czy system może potwierdzić tożsamość: odcisk/twarz, a gdy ich brak — kod PIN ekranu
     * blokady. Na urządzeniu bez biometrii (BOOX) to właśnie PIN.
     */
    fun canAuthenticate(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(BiometricManager::class.java)
        val code = manager?.canAuthenticate(ALLOWED) ?: -999
        if (code != BiometricManager.BIOMETRIC_SUCCESS) {
            // Diagnostyka: kod z BiometricManager (np. 11 = brak biometrii i blokady ekranu).
            pl.teczar.szuflada.rec.RecLog.event("applock.can code=$code")
        }
        code == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrElse { e ->
        // Brak USE_BIOMETRIC w manifeście dawał tu SecurityException i przełącznik był martwy
        // (Moto 1.9.24 — złapane na urządzeniu).
        pl.teczar.szuflada.rec.RecLog.event("applock.can.err ${e.javaClass.simpleName} ${e.message}")
        false
    }

    /** Czy na urządzeniu jest włączony odcisk/twarz (BOOX: nie — zostaje sam kod PIN). */
    fun hasBiometrics(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(BiometricManager::class.java)
        manager != null &&
            manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)
}
