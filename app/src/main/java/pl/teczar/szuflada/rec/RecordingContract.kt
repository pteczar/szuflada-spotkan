package pl.teczar.szuflada.rec

import kotlinx.coroutines.flow.StateFlow

/** Stan widoczny w aplikacji i w powiadomieniu. */
data class RecordingUiState(
    val active: Boolean = false,
    val meetingId: String? = null,
    val startedAtUtcMs: Long = 0,
    val startedAtLocal: String = "",
    val elapsedMs: Long = 0,
    val micAvailable: Boolean = true,
    val interrupted: Boolean = false,
    /** Nagranie wstrzymane (pauza): mikrofon zwolniony, dziennik czeka na wznowienie. */
    val paused: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

/** Parametry faktycznie użyte przez kodek, zapisane obok nagrania. */
data class RecordingParams(
    val sampleRate: Int,
    val channels: Int,
    val bitRate: Int,
    val mime: String,
    val startedAtUtcMs: Long,
    val zoneId: String
)

data class StartResult(val ok: Boolean, val reason: String? = null)

interface RecordingController {
    val state: StateFlow<RecordingUiState>
    fun start(): StartResult
    fun stop()
    fun pause()
    fun resume()
    fun addTopic(meetingId: String)
}
