package pl.teczar.szuflada.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.concurrent.thread

/**
 * Jednorazowy sondaż: czy aplikacja (uid ~10xxx) dostaje dźwięk rozmowy bez powłoki.
 *
 * Cube ACR nagrywa na tym telefonie bez komputera, więc blokada VOICE_CALL dla zwykłych
 * aplikacji może tu nie obowiązywać — wtedy całe adb jest zbędne.
 */
class CallSourceProbe : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        thread(name = "call-source-probe") {
            val source = intent.getIntExtra("source", MediaRecorder.AudioSource.VOICE_CALL)
            val seconds = intent.getIntExtra("seconds", 8)
            val rate = 48_000
            val buffer = 48_000
            var record: AudioRecord? = null
            try {
                record = AudioRecord(
                    source,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    buffer * 2
                )
                Log.i(TAG, "PROBE source=$source state=${record.state} uid=${android.os.Process.myUid()}")
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    Log.i(TAG, "PROBE INIT_FAILED")
                    return@thread
                }
                record.startRecording()
                val data = ShortArray(buffer)
                var total = 0L
                var peak = 0
                val deadline = System.currentTimeMillis() + seconds * 1000L
                while (System.currentTimeMillis() < deadline) {
                    val read = record.read(data, 0, data.size)
                    if (read <= 0) {
                        Log.i(TAG, "PROBE read_error=$read")
                        break
                    }
                    total += read
                    for (i in 0 until read) {
                        val v = kotlin.math.abs(data[i].toInt())
                        if (v > peak) peak = v
                    }
                }
                Log.i(TAG, "PROBE source=$source bytes=${total * 2} peak=$peak recState=${record.recordingState}")
            } catch (e: Throwable) {
                Log.i(TAG, "PROBE exception=${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runCatching { record?.stop() }
                runCatching { record?.release() }
                Log.i(TAG, "PROBE done")
            }
        }
    }

    private companion object {
        const val TAG = "Szuflada"
    }
}

/** Uruchamia sondaż z procesu aplikacji (bez odbiornika, którego system by zablokował). */
fun runCallSourceProbe(context: Context) {
    val intent = Intent()
        .putExtra("source", MediaRecorder.AudioSource.VOICE_CALL)
        .putExtra("seconds", 8)
    CallSourceProbe().onReceive(context, intent)
}
