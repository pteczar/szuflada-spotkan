package pl.teczar.szuflada.rec

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import pl.teczar.szuflada.data.ServiceLocator
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Publiczne wejście modułu nagrywania. UI i powiadomienia rozmawiają wyłącznie
 * z tym obiektem; usługa pozostaje właścicielem mikrofonu i plików.
 */
object RecordingRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recoveryScheduled = AtomicBoolean(false)

    val state: StateFlow<RecordingUiState> get() = RecordingRuntime.state

    /** Parametry faktycznie użyte przez ostatnią sesję (diagnostyka i ekran nagrywania). */
    val params: StateFlow<RecordingParams?> get() = RecordingRuntime.params

    /** Spotkanie, dla którego UI ma pokazać pytanie o temat. */
    val topicPrompt: StateFlow<String?> get() = RecordingRuntime.topicPrompt

    /** Czytelny alias dla UI — to samo źródło co [topicPrompt]. */
    val pendingTopicMeetingId: StateFlow<String?> get() = RecordingRuntime.topicPrompt

    /** Ostatnio zapisane spotkanie — wygodne dla UI po powrocie do aplikacji. */
    val lastCompletedMeetingId: StateFlow<String?> get() = RecordingRuntime.lastCompleted

    /** Ostatnio odzyskane spotkanie po zimnym starcie. */
    val lastRecoveredMeetingId: StateFlow<String?> get() = RecordingRuntime.recovered

    /**
     * Odzysk po zimnym starcie. Wywoływane z Application.onCreate, więc nie może
     * blokować wątku głównego — muxowanie dziennika idzie na Dispatchers.IO.
     */
    fun recoverInterruptedSessions(context: Context) {
        val app = context.applicationContext
        RecordingRuntime.init(app)
        if (!recoveryScheduled.compareAndSet(false, true)) return
        scope.launch {
            try {
                RecordingRecovery.recoverPending(app)
            } catch (t: Throwable) {
                Log.e("Szuflada", "Odzysk nagrań nie powiódł się", t)
            } finally {
                recoveryScheduled.set(false)
            }
        }
    }

    /** Wariant zawieszalny — dla testów i miejsc, które muszą poczekać na odzysk. */
    suspend fun recoverInterruptedSessionsNow(context: Context) {
        val app = context.applicationContext
        RecordingRuntime.init(app)
        RecordingRecovery.recoverPending(app)
    }

    fun start(context: Context): StartResult {
        val app = context.applicationContext
        RecordingRuntime.init(app)

        when (RecordingRuntime.phase) {
            RecordingPhase.STARTING, RecordingPhase.RECORDING ->
                return StartResult(false, "Nagrywanie już trwa.")
            RecordingPhase.PAUSED ->
                return StartResult(false, "Nagranie jest wstrzymane — wznów je zamiast zaczynać nowe.")
            RecordingPhase.STOPPING ->
                return StartResult(false, "Trwa zapisywanie poprzedniego nagrania.")
            RecordingPhase.IDLE -> Unit
        }

        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return StartResult(
                false,
                "Brak zgody na mikrofon. Zezwól na dostęp do mikrofonu w Ustawieniach."
            )
        }

        RecordingStorage.startRefusal(app)?.let { return StartResult(false, it) }

        if (!ServiceLocator.requireInitialized()) {
            runCatching { ServiceLocator.init(app) }.onFailure {
                Log.e("Szuflada", "Nie można otworzyć bazy przy starcie nagrywania", it)
                return StartResult(false, "Nie można otworzyć bazy spotkań.")
            }
        }

        val meetingId = UUID.randomUUID().toString()
        val startedAtUtcMs = System.currentTimeMillis()
        val zone = ZoneId.systemDefault().id

        if (!RecordingRuntime.beginStart(app, meetingId, startedAtUtcMs)) {
            return StartResult(false, "Nagrywanie już trwa.")
        }

        val intent = Intent(app, RecordingService::class.java).apply {
            action = RecordingIntents.ACTION_START
            putExtra(RecordingIntents.EXTRA_MEETING_ID, meetingId)
            putExtra(RecordingIntents.EXTRA_STARTED_AT_UTC_MS, startedAtUtcMs)
            putExtra(RecordingIntents.EXTRA_ZONE_ID, zone)
        }
        return try {
            ContextCompat.startForegroundService(app, intent)
            StartResult(true)
        } catch (t: Throwable) {
            Log.e("Szuflada", "Nie można uruchomić usługi nagrywania", t)
            RecordingRuntime.finishFailure(
                app,
                "Nie można uruchomić usługi nagrywania. Spróbuj ponownie."
            )
            StartResult(false, "Nie można uruchomić usługi nagrywania. Spróbuj ponownie.")
        }
    }

    /** Idempotentne: powtórzone Stop nie tworzy drugiego pliku ani wpisu. */
    fun stop(context: Context) {
        val app = context.applicationContext
        val phase = RecordingRuntime.phase
        val intent = Intent(app, RecordingService::class.java).apply {
            action = RecordingIntents.ACTION_STOP
        }
        // Stop wysyłamy także przy IDLE: usługa może jeszcze trzymać dziennik sesji,
        // której runtime już nie pamięta — wtedy tylko ona może ją domknąć.
        RecLog.event("stop.send", "phase=$phase")
        val sent = runCatching { app.startService(intent) }.isSuccess
        if (!sent) {
            val fallback = runCatching {
                ContextCompat.startForegroundService(app, intent)
                true
            }.getOrDefault(false)
            RecLog.event("stop.fallback", "startService=false foreground=$fallback")
            if (!fallback) {
                Log.w("Szuflada", "Nie udało się przekazać Stop do usługi")
                RecordingRuntime.setNotice(
                    "Nie udało się zatrzymać nagrania. Spróbuj ponownie z powiadomienia."
                )
            }
        }
    }

    /** Wstrzymuje nagranie: ta sama sesja i dziennik, mikrofon zwolniony. */
    fun pause(context: Context) {
        val app = context.applicationContext
        if (RecordingRuntime.phase != RecordingPhase.RECORDING) return
        RecLog.event("pause.send", "phase=${RecordingRuntime.phase}")
        val intent = Intent(app, RecordingService::class.java).apply {
            action = RecordingIntents.ACTION_PAUSE
        }
        runCatching { app.startService(intent) }
            .onFailure { Log.w("Szuflada", "Nie udało się przekazać pauzy do usługi", it) }
    }

    /** Wznawia nagranie po pauzie — dopisuje do tego samego dziennika. */
    fun resume(context: Context) {
        val app = context.applicationContext
        if (RecordingRuntime.phase != RecordingPhase.PAUSED) return
        RecLog.event("resume.send", "phase=${RecordingRuntime.phase}")
        val intent = Intent(app, RecordingService::class.java).apply {
            action = RecordingIntents.ACTION_RESUME
        }
        runCatching { app.startService(intent) }
            .onFailure { Log.w("Szuflada", "Nie udało się przekazać wznowienia do usługi", it) }
    }

    /** „Nie wznawiaj”: anuluje oczekujące auto-wznowienie po rozmowie (zostaje pauza ręczna). */
    fun cancelAutoResume(context: Context) {
        val app = context.applicationContext
        if (RecordingRuntime.phase != RecordingPhase.PAUSED) return
        RecLog.event("call.cancelAuto.send", "phase=${RecordingRuntime.phase}")
        val intent = Intent(app, RecordingService::class.java).apply {
            action = RecordingIntents.ACTION_CANCEL_AUTO
        }
        runCatching { app.startService(intent) }
            .onFailure { Log.w("Szuflada", "Nie udało się anulować auto-wznowienia", it) }
    }

    /** Ustawia pytanie o temat dla spotkania (używane także przez powiadomienie). */
    fun addTopic(meetingId: String) {
        if (meetingId.isBlank()) return
        val app = if (ServiceLocator.requireInitialized()) ServiceLocator.appContext else null
        RecordingRuntime.setPendingTopic(app, meetingId)
    }

    /** UI woła po obsłużeniu pytania (Zapisz temat albo Pomiń). */
    fun clearTopicPrompt() {
        RecordingRuntime.consumeTopicPrompt()
    }

    fun clearError() {
        RecordingRuntime.clearError()
    }

    fun isRecording(): Boolean =
        RecordingRuntime.phase == RecordingPhase.STARTING ||
            RecordingRuntime.phase == RecordingPhase.RECORDING

    fun controller(context: Context): RecordingController {
        val app = context.applicationContext
        RecordingRuntime.init(app)
        return object : RecordingController {
            override val state: StateFlow<RecordingUiState>
                get() = RecordingRepository.state

            override fun start(): StartResult = RecordingRepository.start(app)

            override fun stop() = RecordingRepository.stop(app)

            override fun pause() = RecordingRepository.pause(app)

            override fun resume() = RecordingRepository.resume(app)

            override fun addTopic(meetingId: String) = RecordingRepository.addTopic(meetingId)
        }
    }
}
