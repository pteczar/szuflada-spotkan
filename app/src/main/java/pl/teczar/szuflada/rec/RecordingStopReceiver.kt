package pl.teczar.szuflada.rec

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Akcja Stop z powiadomienia. Przekazuje żądanie przez repozytorium, które
 * pilnuje fazy sesji; powtórzone dotknięcia są bezpieczne, bo usługa finalizuje
 * tylko raz.
 */
class RecordingStopReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            RecordingIntents.ACTION_STOP -> RecordingRepository.stop(context)
            RecordingIntents.ACTION_PAUSE -> RecordingRepository.pause(context)
            RecordingIntents.ACTION_RESUME -> RecordingRepository.resume(context)
            RecordingIntents.ACTION_CANCEL_AUTO -> RecordingRepository.cancelAutoResume(context)
        }
    }
}
