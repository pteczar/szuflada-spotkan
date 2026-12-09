package pl.teczar.szuflada.rec

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import pl.teczar.szuflada.MainActivity

/**
 * „Dodaj temat” z powiadomienia: zapamiętuje spotkanie i otwiera aplikację
 * z extra meetingId, żeby UI pokazało pytanie o temat właśnie dla niego.
 */
class TopicFromNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val meetingId = intent.getStringExtra(RecordingIntents.EXTRA_MEETING_ID)

        RecordingRuntime.init(app)
        if (!meetingId.isNullOrBlank()) {
            RecordingRuntime.setPendingTopic(app, meetingId)
        }

        val launch = Intent(app, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (!meetingId.isNullOrBlank()) {
                putExtra(RecordingIntents.EXTRA_MEETING_ID, meetingId)
            }
            putExtra(RecordingIntents.EXTRA_OPEN_TOPIC_PROMPT, true)
        }
        runCatching { app.startActivity(launch) }
            .onFailure { Log.w("Szuflada", "Nie udało się otworzyć ekranu tematu", it) }
    }
}
