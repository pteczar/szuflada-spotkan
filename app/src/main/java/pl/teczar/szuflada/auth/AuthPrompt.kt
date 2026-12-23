package pl.teczar.szuflada.auth

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/**
 * Systemowe okno odblokowania (#33): platformowy `BiometricPrompt` (API 28+; minSdk 30).
 *
 * - [authenticate] — odcisk/twarz z awaryjnym „Use PIN” w środku okna (`BIOMETRIC_WEAK or
 *   DEVICE_CREDENTIAL`); na urządzeniu bez biometrii (BOOX) od razu pokazuje PIN.
 * - [authenticatePin] — wprost kod PIN ekranu blokady (`DEVICE_CREDENTIAL`), gdy odcisk nie
 *   działa (np. spocone palce) — przycisk „Użyj kodu PIN” na bramce.
 *
 * Bez `androidx.biometric` — zero nowych zależności.
 */
object AuthPrompt {

    /**
     * Pokazuje okno (odcisk albo PIN). [onResult] dostaje `true` tylko po poprawnym
     * uwierzytelnieniu; anulowanie i błąd nie łamią aplikacji.
     *
     * @return false, gdy okna nie dało się pokazać (brak fokusa okna, brak blokady ekranu).
     */
    fun authenticate(activity: Activity, onResult: (unlocked: Boolean) -> Unit): Boolean =
        show(activity, AppLock.ALLOWED, onResult)

    /** Okno samego kodu PIN — bez czekania na odcisk. */
    fun authenticatePin(activity: Activity, onResult: (unlocked: Boolean) -> Unit): Boolean =
        show(activity, BiometricManager.Authenticators.DEVICE_CREDENTIAL, onResult)

    private fun show(activity: Activity, authenticators: Int, onResult: (unlocked: Boolean) -> Unit): Boolean {
        if (!AppLock.canAuthenticate(activity)) return false
        val biometrics = authenticators != BiometricManager.Authenticators.DEVICE_CREDENTIAL &&
            AppLock.hasBiometrics(activity)
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle("Odblokuj Szufladę")
            .setSubtitle(if (biometrics) "Użyj odcisku palca lub kodu PIN" else "Wpisz kod PIN")
            .setAllowedAuthenticators(authenticators)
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
