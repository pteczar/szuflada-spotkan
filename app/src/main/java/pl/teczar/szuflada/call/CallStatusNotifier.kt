package pl.teczar.szuflada.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import pl.teczar.szuflada.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Trwałe powiadomienie „nagrywam od HH:MM” z akcją Stop.
 *
 * Do czego to jest: uzbrojenie otwiera mikrofon i strumień rozmowy na cały dzień, a jedynym
 * potwierdzeniem był jednorazowy komunikat, który znikał po kilku sekundach. Bez tego właściciel
 * nie odróżnia „uzbrojone”, „demon padł” i „nagrywa”.
 *
 * Powiadomienie zostaje po śmierci procesu aplikacji (żyje w SystemUI), a akcja Stop działa, bo
 * odbiornik budzi proces i tylko zakłada plik znacznika — nie potrzebuje żywego demona.
 */
object CallStatusNotifier {

    private const val CHANNEL_ID = "call-status-2"
    private const val NOTIFICATION_ID = 4402

    fun show(context: Context, directory: String) {
        val manager = manager(context) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Trwające nagrywanie rozmów",
                // DEFAULT, nie LOW: przy włączonym „Nie przeszkadzaj” Android ukrywa powiadomienia
                // ciche, a wtedy nie widać ani stanu nagrywania, ani akcji Stop (zmierzone 12 grudnia).
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Widać tu, od kiedy Szuflada nasłuchuje rozmów" }
        )
        manager.notify(NOTIFICATION_ID, build(context, directory))
    }

    fun hide(context: Context) {
        runCatching { manager(context)?.cancel(NOTIFICATION_ID) }
    }

    private fun build(context: Context, directory: String) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_call)
        .setContentTitle("Szuflada nagrywa rozmowy")
        .setContentText("Nasłuchuje od ${since(directory)}. Dotknij Stop, aby zakończyć i zapisać.")
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                "Szuflada nasłuchuje od ${since(directory)} i zapisze każdą rozmowę w bibliotece. " +
                    "Zatrzymanie zamyka nagranie i od razu wciąga je do biblioteki."
            )
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApp(context))
        .addAction(0, "Stop", stopAction(context))
        .build()

    private fun since(directory: String): String {
        val name = directory.substringAfterLast('/')
        val stamp = runCatching {
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(name)
        }.getOrNull() ?: Date()
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(stamp)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopAction(context: Context): PendingIntent {
        val intent = Intent(context, CallStopReceiver::class.java).setAction(CallStopReceiver.ACTION_STOP)
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun manager(context: Context) =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
}

/** Akcja Stop z powiadomienia: zakłada znacznik, resztę robi demon. */
class CallStopReceiver : android.content.BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        val directory = CallArmer.armedSession(context)?.absolutePath
        if (directory != null) CallArmer.stop(directory)
        CallStatusNotifier.hide(context)
    }

    companion object {
        const val ACTION_STOP = "pl.teczar.szuflada.call.STOP"
    }
}
