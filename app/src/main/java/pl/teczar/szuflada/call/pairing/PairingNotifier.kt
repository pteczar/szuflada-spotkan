package pl.teczar.szuflada.call.pairing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import pl.teczar.szuflada.R
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Parowanie bez przełączania aplikacji.
 *
 * Okno „Paruj urządzenie z kodem" zamyka się w chwili, gdy wychodzisz z Ustawień, a razem z nim
 * gaśnie kod. Dlatego zamiast ekranu w aplikacji wystawiamy powiadomienie z polem na kod:
 * rozwijasz belkę nad otwartym oknem, wpisujesz sześć cyfr i dotykasz „Sparuj" — Ustawienia
 * zostają na wierzchu przez cały czas, więc kod jest ważny.
 */
internal object PairingNotifier {

    const val CHANNEL_ID = "pairing"
    const val ACTION_CODE = "pl.teczar.szuflada.PAIR_CODE"
    const val EXTRA_CODE = "code"

    private const val NOTIFICATION_ID = 7311

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Parowanie z telefonem",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Pole na kod parowania i wynik parowania"
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    /** Powiadomienie z polem na kod — ma wisieć, dopóki użytkownik nie sparuje. */
    fun prompt(context: Context) {
        ensureChannel(context)
        val reply = RemoteInput.Builder(EXTRA_CODE)
            .setLabel("Kod parowania (6 cyfr)")
            .build()
        val intent = Intent(context, PairingCodeReceiver::class.java).setAction(ACTION_CODE)
        val pending = PendingIntent.getBroadcast(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val action = NotificationCompat.Action.Builder(
            R.drawable.ic_call,
            "Paruj",
            pending
        ).addRemoteInput(reply).setAllowGeneratedReplies(true).build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Wpisz kod parowania")
            .setContentText("Rozwiń belkę nad Ustawieniami, wpisz kod i dotknij „Paruj”.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Otwórz w Ustawieniach okno „Paruj urządzenie z kodem”, rozwiń belkę " +
                        "powiadomień (okno zostanie otwarte), wpisz sześciocyfrowy kod i dotknij „Paruj”."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(action)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    /** Stan pośredni: kod przyjęty, trwa łączenie z telefonem. */
    fun progress(context: Context, text: String) {
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Paruję…")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    fun result(context: Context, ok: Boolean, text: String) {
        ensureChannel(context)
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(if (ok) "Sparowano" else "Parowanie nie udało się")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}

/** Adres IPv4 telefonu w sieci lokalnej — po nim adbd wystawia usługę parowania. */
internal fun localPairingAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces()
        .toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }
        ?.hostAddress
}.getOrNull()
