package pl.teczar.szuflada.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import pl.teczar.szuflada.R

/**
 * Po restarcie telefon zapomina włączyć debugowanie bezprzewodowe (`adb_wifi_enabled=0` — zmierzone),
 * a bez niego aplikacja nie ma powłoki, czyli nie może nagrywać. Ten odbiornik sprząta po restarcie
 * i mówi właścicielowi jednym powiadomieniem, co jest do zrobienia — z przejściem prosto do opcji
 * programisty.
 *
 * Demon nie przeżywa restartu (proces z uid shell), więc znacznik uzbrojenia trzeba wyczyścić:
 * inaczej biblioteka pokazywałaby „nagrywa”, a plik z poprzedniej sesji nigdy by się nie zamknął.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val stale = CallArmer.armedSession(context)
        if (stale != null) {
            CallArmer.forgetArmed(context)
            Log.i("Szuflada", "BOOT: porzucona sesja ${stale.name} zostanie zaimportowana")
        }
        if (CallArmer.wirelessDebuggingOn(context)) return
        notifyToEnableDebugging(context)
    }

    private fun notifyToEnableDebugging(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Nagrywanie rozmów",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Stan uzbrajania nagrywania rozmów" }
        manager.createNotificationChannel(channel)

        val open = PendingIntent.getActivity(
            context,
            0,
            CallKeys.developerSettingsIntent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val longLived = CallArmer.isLongLived(context)
        val lock = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Nagrywanie rozmów jest wyłączone")
            .setContentText("Po restarcie włącz Wi-Fi i debugowanie bezprzewodowe — potem nagrywanie działa cały dzień, także bez Wi-Fi.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Telefon po restarcie wyłącza debugowanie bezprzewodowe i zamyka bramę " +
                        "nagrywania. Wejdź w opcje programisty, włącz „Debugowanie bezprzewodowe” " +
                        "(z Wi-Fi), a potem uzbrój nagrywanie w Szufladzie — od tej chwili " +
                        "nagrywanie rozmów działa już bez Wi-Fi, aż do następnego restartu." +
                        (if (longLived) {
                            " Tryb długożyjący jest włączony w ustawieniach — po restarcie trzeba " +
                                "uzbroić go jeszcze raz, bo demon nie przeżywa restartu telefonu."
                        } else "")
                )
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, lock) }
    }

    private companion object {
        const val CHANNEL_ID = "call-arming"
        const val NOTIFICATION_ID = 4401
    }
}
