package pl.teczar.szuflada.playback

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Jedna sesja odtwarzania dla całej karty spotkania. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
}
