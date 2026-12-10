package pl.teczar.szuflada.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.rec.RecLog
import java.io.File

/**
 * Jeden odtwarzacz na całą kartę spotkania. Źródło wybierane jest w kolejności:
 * zweryfikowana kopia lokalna / przypięta, potem strumień z Dysku z nagłówkiem Bearer.
 */
object PlaybackController {

    private var exo: ExoPlayer? = null
    private var currentMeetingId: String? = null
    private var currentSource: Source = Source.None
    private var appContext: Context? = null
    private var lastTrack: Track? = null
    private var lastStartMs: Long = 0
    /** Komunikat po automatycznym przełączeniu na Dysk (uszkodzona kopia lokalna). */
    var fallbackNotice: String? = null
        private set
    /** Ostatni błąd odtwarzania (np. uszkodzony plik lokalny). Czyszczony przy nowym ładowaniu. */
    var lastError: String? = null
        private set

    /** Czyści alarm po tym, jak karta pokazała wyjaśnienie (nie powtarzamy go w kółko). */
    fun clearError() { lastError = null }

    enum class Source { None, Local, Drive }

    data class Track(
        val meetingId: String,
        val localPath: String?,
        val driveFileId: String?,
        val durationMs: Long
    )

    fun player(context: Context): ExoPlayer {
        exo?.let { return it }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
            .setDefaultRequestProperties(emptyMap())
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.repeatMode = Player.REPEAT_MODE_OFF
        // Błąd odtwarzacza nie może kończyć się cichym skokiem na koniec — zapisujemy go
        // i pokazujemy w karcie („Nie udało się odtworzyć pliku z urządzenia”).
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                lastError = error.message ?: error.errorCodeName
                RecLog.event(
                    "player.error",
                    "code=${error.errorCodeName} msg=${error.message} cause=${error.cause?.message}"
                )
                fallbackToDrive()
            }

            override fun onPlaybackStateChanged(state: Int) {
                // Plik lokalny bez czytelnego indeksu kończy się od razu, bez błędu —
                // dla użytkownika wygląda to jak „nie da się odtworzyć na urządzeniu”.
                if (state == Player.STATE_ENDED &&
                    currentSource == Source.Local &&
                    (exo?.duration ?: 0L) <= 0L
                ) {
                    RecLog.event("player.ended_zero", "mid=$currentMeetingId")
                    fallbackToDrive()
                }
            }
        })
        exo = player
        return player
    }

    fun currentMeetingId(): String? = currentMeetingId
    fun currentSource(): Source = currentSource

    fun load(context: Context, track: Track, startMs: Long, playWhenReady: Boolean = false) {
        lastError = null
        val player = player(context)
        val local = track.localPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
        val uri: Uri
        val headers: Map<String, String>
        if (local != null) {
            uri = Uri.fromFile(local)
            headers = emptyMap()
            currentSource = Source.Local
        } else if (track.driveFileId != null) {
            uri = Uri.parse("https://www.googleapis.com/drive/v3/files/${track.driveFileId}?alt=media")
            val token = ServiceLocator.settings.accessToken
            headers = if (token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()
            currentSource = Source.Drive
        } else {
            currentSource = Source.None
            return
        }
        currentMeetingId = track.meetingId
        appContext = context.applicationContext
        lastTrack = track
        lastStartMs = startMs
        val itemBuilder = MediaItem.Builder().setUri(uri)
        val mediaItem = itemBuilder.build()
        player.setMediaItem(mediaItem)
        if (headers.isNotEmpty()) {
            val factory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true)
            player.setMediaSource(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, factory))
                    .createMediaSource(mediaItem)
            )
        }
        player.prepare()
        player.seekTo(startMs.coerceAtLeast(0))
        player.playWhenReady = playWhenReady
    }

    /** Uszkodzona/niepełna kopia lokalna: gramy z Dysku, zamiast pokazywać ciszę. */
    private fun fallbackToDrive() {
        val track = lastTrack ?: return
        val context = appContext ?: return
        if (currentSource != Source.Local || track.driveFileId == null) return
        RecLog.event("player.fallback", "mid=${track.meetingId}")
        // Fallback zadziałał, więc nie straszymy błędem: użytkownik dostaje informację,
        // że plik lokalny został zwolniony i gramy z Dysku (wcześniej widział „Uwaga:
        // nie udało się odtworzyć”, mimo że dźwięk już leciał z chmury).
        lastError = null
        fallbackNotice = "Gram z Dysku — kopia na urządzeniu została już zwolniona."
        load(context, track.copy(localPath = null), lastStartMs, playWhenReady = exo?.playWhenReady ?: true)
    }

    fun pause() { exo?.pause() }
    fun play() {
        // Diagnostyka: „play” bez efektu bywa stanem IDLE/ENDED odtwarzacza, a nie błędem
        // sieci — log pokazuje, na czym stoimy.
        RecLog.event(
            "player.play",
            "exo=${exo != null} state=${exo?.playbackState} pos=${exo?.currentPosition} " +
                "dur=${exo?.duration} ready=${exo?.playWhenReady} src=$currentSource mid=$currentMeetingId"
        )
        exo?.play()
    }
    fun seekTo(ms: Long) { exo?.seekTo(ms.coerceAtLeast(0)) }
    fun isPlaying(): Boolean = exo?.isPlaying == true

    /** Utwór nie jest wczytany (stan IDLE) — „play” nie ma czego uruchomić. */
    fun isIdle(): Boolean = exo == null || exo?.playbackState == androidx.media3.common.Player.STATE_IDLE

    fun sourceIsLocal(): Boolean = currentSource == Source.Local

    /**
     * Zwalnia utwór, żeby karta mogła wczytać go od nowa z aktualnego źródła.
     * Używane, gdy plik lokalny zniknął po wysyłce, a odtwarzacz został na martwej ścieżce.
     */
    fun forgetTrack() {
        lastTrack = null
        currentMeetingId = null
        currentSource = Source.None
        exo?.stop()
    }

    /** Czy odtwarzacz czeka na dane (np. pierwszy fragment z Dysku). */
    fun isBuffering(): Boolean {
        val p = exo ?: return false
        return p.playbackState == androidx.media3.common.Player.STATE_BUFFERING
    }
    fun positionMs(): Long = exo?.currentPosition ?: 0L
    fun durationMs(): Long = exo?.duration?.takeIf { it > 0 } ?: 0L
    fun release() {
        exo?.release()
        exo = null
        currentMeetingId = null
        currentSource = Source.None
    }
}
