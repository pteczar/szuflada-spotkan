package pl.teczar.szuflada.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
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

    fun show(context: Context, directory: String, live: Boolean = false) {
        val manager = manager(context) ?: return
        manager.createNotificationChannel(channel(context))
        manager.notify(NOTIFICATION_ID, build(context, directory, live))
    }

    /**
     * Kanał stanu nagrywania. `IMPORTANCE_DEFAULT`, bo ciche powiadomienia Android ukrywa przy
     * włączonym „Nie przeszkadzaj" (zmierzone: `mIntercept=true`). Dodatkowo, gdy właściciel da
     * dostęp do polityki DND, kanał przechodzi przez ten tryb — wtedy widać stan nagrywania
     * także w nocy.
     */
    private fun channel(context: Context): NotificationChannel =
        NotificationChannel(CHANNEL_ID, "Trwające nagrywanie rozmów", NotificationManager.IMPORTANCE_DEFAULT)
            .apply {
                description = "Widać tu, od kiedy Szuflada nasłuchuje rozmów"
                setBypassDnd(dndAccessGranted(context))
            }

    /** Czy aplikacja ma dostęp do polityki „Nie przeszkadzaj". */
    fun dndAccessGranted(context: Context): Boolean =
        runCatching { manager(context)?.isNotificationPolicyAccessGranted == true }.getOrDefault(false)

    /** Systemowy ekran zgody na dostęp do DND — trzeba go pokazać, bo inaczej bypass się nie włączy. */
    fun requestDndAccess(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Po powrocie ze zgody kanał trzeba odświeżyć, żeby bypass zadziałał od razu. */
    fun refreshChannel(context: Context) {
        runCatching { manager(context)?.createNotificationChannel(channel(context)) }
    }

    fun hide(context: Context) {
        runCatching { manager(context)?.cancel(NOTIFICATION_ID) }
    }

    private fun build(context: Context, directory: String, live: Boolean) =
        NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_call)
        // Zablokowany ekran pokazuje tylko neutralną wersję (#35).
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(publicVersion(context))
        .setContentTitle(
            if (live) "Nagrywam każdą rozmowę do wyłączenia" else "Szuflada nagrywa rozmowy"
        )
        .setContentText(
            if (live) "Nasłuchuje od ${since(directory)}. Każda rozmowa trafi do biblioteki, dopóki nie dotkniesz Stop."
            else "Nasłuchuje od ${since(directory)}. Dotknij Stop, aby zakończyć i zapisać."
        )
        .setStyle(
            NotificationCompat.BigTextStyle().bigText(
                if (live) {
                    "Tryb długożyjący: Szuflada nasłuchuje od ${since(directory)} i zapisze każdą " +
                        "rozmowę w bibliotece — także bez Wi-Fi — aż do zatrzymania albo restartu telefonu."
                } else {
                    "Szuflada nasłuchuje od ${since(directory)} i zapisze każdą rozmowę w bibliotece. " +
                        "Zatrzymanie zamyka nagranie i od razu wciąga je do biblioteki."
                }
            )
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApp(context))
        .addAction(0, "Stop", stopAction(context))
        .build()

    /** Neutralna wersja na zablokowany ekran (#35). */
    private fun publicVersion(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Szuflada")
            .setContentText("Nagrywanie rozmów w toku")
            .setOngoing(true)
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
