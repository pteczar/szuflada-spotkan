package pl.teczar.szuflada.rec

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Faza życia sesji — niezależna od stanu widocznego w UI. */
internal enum class RecordingPhase { IDLE, STARTING, RECORDING, PAUSED, STOPPING }

/**
 * Stan procesu nagrywania współdzielony przez usługę, repozytorium i UI.
 * Usługa jest jedynym właścicielem zapisu; reszta tylko czyta lub prosi o zmianę.
 */
internal object RecordingRuntime {

    private const val PREFS = "szuflada.recording"
    private const val KEY_PENDING_TOPIC = "pending.topic.meetingId"

    private val _state = MutableStateFlow(RecordingUiState())
    val state: StateFlow<RecordingUiState> = _state.asStateFlow()

    private val _params = MutableStateFlow<RecordingParams?>(null)
    val params: StateFlow<RecordingParams?> = _params.asStateFlow()

    /** Spotkanie, dla którego UI ma pokazać pytanie o temat (po Stop albo z powiadomienia). */
    private val _topicPrompt = MutableStateFlow<String?>(null)
    val topicPrompt: StateFlow<String?> = _topicPrompt.asStateFlow()

    private val _lastCompleted = MutableStateFlow<String?>(null)
    val lastCompleted: StateFlow<String?> = _lastCompleted.asStateFlow()

    private val _recovered = MutableStateFlow<String?>(null)
    val recovered: StateFlow<String?> = _recovered.asStateFlow()

    @Volatile
    var phase: RecordingPhase = RecordingPhase.IDLE
        private set

    @Volatile
    var meetingId: String? = null
        private set

    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (appContext != null) return
        synchronized(this) {
            if (appContext != null) return
            val app = context.applicationContext
            appContext = app
            RecLog.init(app)
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            _topicPrompt.value = p.getString(KEY_PENDING_TOPIC, null)
        }
    }

    /**
     * Rezerwuje jedną sesję. Zwraca false, gdy trwa start, nagranie albo zapis.
     */
    fun beginStart(context: Context, id: String, startedAtUtcMs: Long): Boolean {
        init(context)
        synchronized(this) {
            if (phase != RecordingPhase.IDLE) return false
            phase = RecordingPhase.STARTING
            meetingId = id
            _params.value = null
            _state.value = RecordingUiState(
                active = false,
                meetingId = id,
                startedAtUtcMs = startedAtUtcMs,
                startedAtLocal = formatLocalTime(startedAtUtcMs),
                elapsedMs = 0L,
                message = "Przygotowywanie mikrofonu…"
            )
            return true
        }
    }

    fun markRecording(params: RecordingParams) {
        synchronized(this) {
            _params.value = params
            if (phase == RecordingPhase.STARTING) {
                phase = RecordingPhase.RECORDING
                _state.value = _state.value.copy(
                    active = true,
                    paused = false,
                    message = null,
                    error = null,
                    micAvailable = true
                )
            }
        }
    }

    /**
     * Wstrzymuje bieżącą sesję: mikrofon zwolniony, dziennik zostaje na dysku.
     * Czas [elapsedMs] to czas audio (bez pauzy) — licznik staje w miejscu.
     */
    fun markPaused(elapsedMs: Long) {
        synchronized(this) {
            if (phase != RecordingPhase.RECORDING) return
            phase = RecordingPhase.PAUSED
            _state.value = _state.value.copy(
                active = false,
                paused = true,
                elapsedMs = elapsedMs,
                message = "Nagranie wstrzymane"
            )
        }
    }

    /** Pauza → przygotowanie mikrofonu; ta sama sesja, ten sam dziennik. */
    fun beginResume(context: Context, id: String): Boolean {
        init(context)
        synchronized(this) {
            if (phase != RecordingPhase.PAUSED || meetingId != id) return false
            phase = RecordingPhase.STARTING
            _state.value = _state.value.copy(
                active = false,
                message = "Przygotowywanie mikrofonu…"
            )
            return true
        }
    }

    fun markStopping() {
        synchronized(this) {
            if (phase == RecordingPhase.STARTING || phase == RecordingPhase.RECORDING ||
                phase == RecordingPhase.PAUSED
            ) {
                phase = RecordingPhase.STOPPING
            }
            _state.value = _state.value.copy(
                active = false,
                message = "Zapisywanie nagrania…"
            )
        }
    }

    fun updateElapsed(elapsedMs: Long) {
        val current = _state.value
        if (!current.active || current.elapsedMs == elapsedMs) return
        _state.value = current.copy(elapsedMs = elapsedMs)
    }

    /** Krótka informacja dla UI (np. o wyłączonych powiadomieniach) bez zmiany fazy. */
    fun setNotice(message: String?) {
        val current = _state.value
        if (!current.active) return
        if (current.message == message) return
        _state.value = current.copy(message = message)
    }

    fun finishSuccess(
        context: Context?,
        meetingId: String,
        startedAtUtcMs: Long,
        durationMs: Long,
        interrupted: Boolean
    ) {
        synchronized(this) {
            phase = RecordingPhase.IDLE
            this.meetingId = null
        }
        _lastCompleted.value = meetingId
        _state.value = RecordingUiState(
            active = false,
            meetingId = meetingId,
            startedAtUtcMs = startedAtUtcMs,
            startedAtLocal = formatLocalTime(startedAtUtcMs),
            elapsedMs = durationMs,
            interrupted = interrupted,
            message = if (interrupted) {
                "Nagranie przerwane — zapisano dostępną część"
            } else {
                "Nagranie zapisane"
            }
        )
        setPendingTopic(context, meetingId)
    }

    fun finishFailure(context: Context?, message: String, micAvailable: Boolean = true) {
        synchronized(this) {
            phase = RecordingPhase.IDLE
            meetingId = null
        }
        _state.value = RecordingUiState(
            active = false,
            micAvailable = micAvailable,
            error = message
        )
    }

    fun markRecovered(meetingId: String) {
        _recovered.value = meetingId
    }

    fun setPendingTopic(context: Context?, meetingId: String?) {
        if (context != null) init(context)
        _topicPrompt.value = meetingId
        prefs?.edit()?.putString(KEY_PENDING_TOPIC, meetingId)?.commit()
    }

    fun consumeTopicPrompt() {
        setPendingTopic(null, null)
    }

    fun clearError() {
        val current = _state.value
        if (current.error == null && current.message == null) return
        if (current.active) return
        _state.value = current.copy(error = null, message = null)
    }

    private fun formatLocalTime(utcMs: Long): String = runCatching {
        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(utcMs).atZone(zone).toLocalTime()
        DateTimeFormatter.ofPattern("HH:mm").format(time)
    }.getOrDefault("")
}
