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
import java.io.File

/**
 * Jeden odtwarzacz na całą kartę spotkania. Źródło wybierane jest w kolejności:
 * zweryfikowana kopia lokalna / przypięta, potem strumień z Dysku z nagłówkiem Bearer.
 */
object PlaybackController {

    private var exo: ExoPlayer? = null
    private var currentMeetingId: String? = null
    private var currentSource: Source = Source.None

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
        exo = player
        return player
    }

    fun currentMeetingId(): String? = currentMeetingId
    fun currentSource(): Source = currentSource

    fun load(context: Context, track: Track, startMs: Long, playWhenReady: Boolean = false) {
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

    fun pause() { exo?.pause() }
    fun play() { exo?.play() }
    fun seekTo(ms: Long) { exo?.seekTo(ms.coerceAtLeast(0)) }
    fun isPlaying(): Boolean = exo?.isPlaying == true
    fun positionMs(): Long = exo?.currentPosition ?: 0L
    fun durationMs(): Long = exo?.duration?.takeIf { it > 0 } ?: 0L
    fun release() {
        exo?.release()
        exo = null
        currentMeetingId = null
        currentSource = Source.None
    }
}
