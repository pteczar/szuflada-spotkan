package pl.teczar.szuflada.rec

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import pl.teczar.szuflada.MainActivity

/**
 * Powiadomienia nagrywania. Kanał „Nagrywanie” jest tworzony raz; powiadomienie
 * trwałe ma Stop i Dodaj temat, a po zakończeniu pojawia się osobne powiadomienie
 * z akcją tematu, które prowadzi do właściwego spotkania.
 */
internal object RecordingNotifier {

    const val CHANNEL_ID = "recording"
    const val ONGOING_ID = 4101
    const val FINISHED_ID = 4102
    const val FAILED_ID = 4103

    private const val REQUEST_CONTENT = 5101
    private const val REQUEST_STOP = 5102
    private const val REQUEST_TOPIC = 5103
    private const val REQUEST_PAUSE = 5104
    private const val REQUEST_RESUME = 5105
    private const val REQUEST_CANCEL_AUTO = 5106

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Nagrywanie",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Powiadomienie o trwającym nagrywaniu spotkania"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun ongoing(
        context: Context,
        meetingId: String?,
        elapsedMs: Long,
        starting: Boolean
    ): Notification {
        val text = when {
            starting -> "Przygotowywanie mikrofonu…"
            elapsedMs > 0L -> "Nagranie trwa"
            else -> "Nagranie trwa"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nagrywanie spotkania")
            .setContentText(text)
            // Zablokowany ekran nie pokazuje szczegółów nagrania — tylko neutralną wersję (#35).
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Chronometr systemowy zamiast ręcznego przepisywania tekstu: licznik w pasku
            // tyka sam, a my nie odświeżamy powiadomienia co sekundę (na e-inku to widoczne
            // mruganie, a wcześniej licznik stał na 00:00:00).
            .setShowWhen(true)
            .setWhen(if (elapsedMs > 0L) System.currentTimeMillis() - elapsedMs else System.currentTimeMillis())
            .setUsesChronometer(!starting && elapsedMs > 0L)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(context, meetingId, openTopic = false))
            .addAction(
                android.R.drawable.ic_media_pause,
                "Wstrzymaj",
                broadcastIntent(context, RecordingIntents.ACTION_PAUSE, REQUEST_PAUSE)
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopIntent(context)
            )
            .addAction(
                android.R.drawable.ic_menu_edit,
                "Dodaj temat",
                topicIntent(context, meetingId)
            )
        return builder.build()
    }

    /** Pauza: chronometr nie tyka, czas audio zamrożony w treści; akcje „Wznów” i „Stop”. */
    fun paused(context: Context, meetingId: String?, elapsedMs: Long): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nagranie wstrzymane")
            .setContentText("Pauza · ${formatDuration(elapsedMs)}")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(context, meetingId, openTopic = false))
            .addAction(
                android.R.drawable.ic_media_play,
                "Wznów",
                broadcastIntent(context, RecordingIntents.ACTION_RESUME, REQUEST_RESUME)
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopIntent(context)
            )
        return builder.build()
    }

    fun finished(context: Context, meetingId: String, interrupted: Boolean) {
        if (!canPost(context)) return
        val title = if (interrupted) "Nagranie przerwane" else "Nagranie zapisane"
        val text = if (interrupted) {
            "Zapisano dostępną część. Dodaj temat spotkania."
        } else {
            "Dodaj temat spotkania."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(contentIntent(context, meetingId, openTopic = true))
            .addAction(
                android.R.drawable.ic_menu_edit,
                "Dodaj temat",
                topicIntent(context, meetingId)
            )
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(FINISHED_ID, notification) }
    }

    fun failed(context: Context, message: String) {
        if (!canPost(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nie udało się nagrać")
            .setContentText(message)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(FAILED_ID, notification) }
    }

    /** Neutralna wersja na zablokowany ekran: bez tytułu spotkania i bez szczegółów nagrania (#35). */
    private fun publicVersion(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Szuflada")
            .setContentText("Nagrywanie w toku")
            .setOngoing(true)
            .build()

    fun cancelFinished(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(FINISHED_ID) }
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }.getOrDefault(false)
    }

    private fun contentIntent(context: Context, meetingId: String?, openTopic: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (meetingId != null) putExtra(RecordingIntents.EXTRA_MEETING_ID, meetingId)
            putExtra(RecordingIntents.EXTRA_OPEN_TOPIC_PROMPT, openTopic)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CONTENT,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Połączenie telefoniczne: nagranie wstrzymane w oczekiwaniu na koniec rozmowy.
     * Akcje „Nie wznawiaj” (zostaje pauza ręczna) i „Zakończ”.
     */
    fun pausedCall(context: Context, meetingId: String?, elapsedMs: Long): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Rozmowa telefoniczna — nagranie wstrzymane")
            .setContentText("Wznawiamy automatycznie po zakończeniu rozmowy · ${formatDuration(elapsedMs)}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(context, meetingId, openTopic = false))
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Nie wznawiaj",
                broadcastIntent(context, RecordingIntents.ACTION_CANCEL_AUTO, REQUEST_CANCEL_AUTO)
            )
            .addAction(
                android.R.drawable.ic_media_pause,
                "Zakończ",
                stopIntent(context)
            )
        return builder.build()
    }

    private fun stopIntent(context: Context): PendingIntent {
        val intent = Intent(context, RecordingStopReceiver::class.java).apply {
            action = RecordingIntents.ACTION_STOP
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_STOP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, RecordingStopReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun topicIntent(context: Context, meetingId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (meetingId != null) putExtra(RecordingIntents.EXTRA_MEETING_ID, meetingId)
            putExtra(RecordingIntents.EXTRA_OPEN_TOPIC_PROMPT, true)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_TOPIC,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }
}
