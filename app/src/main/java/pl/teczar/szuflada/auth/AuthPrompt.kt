package pl.teczar.szuflada.auth

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/**
 * Systemowe okno odblokowania (#33): platformowy `BiometricPrompt` (API 28+; minSdk 30),
 * odcisk/twarz + kod ekranu blokady (`AppLock.ALLOWED`). Na urządzeniu bez biometrii (BOOX)
 * zostaje samo okno PIN. Bez `androidx.biometric` — zero nowych zależności.
 */
object AuthPrompt {

    /**
     * Pokazuje okno. [onResult] dostaje `true` tylko po poprawnym uwierzytelnieniu;
     * anulowanie i błąd nie łamią aplikacji.
     *
     * @return false, gdy okna nie dało się pokazać (brak fokusa okna, brak blokady ekranu).
     */
    fun authenticate(activity: Activity, onResult: (unlocked: Boolean) -> Unit): Boolean {
        if (!AppLock.canAuthenticate(activity)) return false
        val hasBiometrics = runCatching {
            activity.getSystemService(BiometricManager::class.java)
                ?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle("Odblokuj Szufladę")
            .setSubtitle(if (hasBiometrics) "Użyj odcisku palca lub kodu PIN" else "Wpisz kod PIN")
            .setAllowedAuthenticators(AppLock.ALLOWED)
            .build()
        return try {
            prompt.authenticate(
                CancellationSignal(),
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onResult(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onResult(false)
                    }
                }
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}
