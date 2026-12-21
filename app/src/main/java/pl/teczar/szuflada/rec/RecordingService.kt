package pl.teczar.szuflada.rec

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import kotlinx.coroutines.runBlocking
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.TopicMode
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Usługa pierwszoplanowa typu microphone. Cały cykl — otwarcie mikrofonu,
 * kodowanie, dziennik i publikacja M4A — wykonuje się poza wątkiem głównym.
 * Powiadomienie jest pokazywane natychmiast, jeszcze przed otwarciem wejścia.
 */
class RecordingService : Service() {

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "szuflada-recording-worker")
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val startSubmitted = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private val tickerRunning = AtomicBoolean(false)
    private val pausing = AtomicBoolean(false)

    /** Następny start silnika dopisuje do istniejącego dziennika (wznowienie po pauzie). */
    @Volatile
    private var appendOnStart = false

    /** Czekamy na koniec rozmowy telefonicznej (pauza z powodem CALL, #29). */
    private val callPause = AtomicBoolean(false)
    private var callPausedAtMs = 0L
    private var callNormalSinceMs = 0L
    private var callResumeAttempts = 0

    private var engine: RecordingEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    private var currentMeetingId: String? = null
    private var startedAtUtcMs = 0L
    private var zoneId: String = ZoneId.systemDefault().id
    private var interruptionReason: String? = null
    private var interruptionFlag = false
    private var lastNotifiedMinute = -1L

    @Volatile
    private var destroying = false

    override fun onCreate() {
        super.onCreate()
        RecordingNotifier.createChannel(this)
        RecLog.event("service.onCreate", "id=${RecordingRuntime.meetingId ?: "-"}")
        audioManager = getSystemService(AudioManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY
        RecLog.event("service.action", "${intent.action}")

        when (intent.action) {
            RecordingIntents.ACTION_START -> handleStart(intent)
            RecordingIntents.ACTION_STOP -> handleStop()
            RecordingIntents.ACTION_PAUSE -> handlePause()
            RecordingIntents.ACTION_RESUME -> handleResume()
            RecordingIntents.ACTION_CANCEL_AUTO -> handleCancelAutoResume()
            RecordingIntents.ACTION_ADD_TOPIC -> {
                intent.getStringExtra(RecordingIntents.EXTRA_MEETING_ID)?.let {
                    RecordingRuntime.setPendingTopic(this, it)
                }
                if (RecordingRuntime.phase == RecordingPhase.IDLE) stopSelfSafely()
            }
            else -> if (RecordingRuntime.phase == RecordingPhase.IDLE) stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent) {
        val id = intent.getStringExtra(RecordingIntents.EXTRA_MEETING_ID)
            ?: UUID.randomUUID().toString()
        val startedAt = intent.getLongExtra(
            RecordingIntents.EXTRA_STARTED_AT_UTC_MS,
            System.currentTimeMillis()
        )
        val zone = intent.getStringExtra(RecordingIntents.EXTRA_ZONE_ID)
            ?: ZoneId.systemDefault().id

        val phaseBefore = RecordingRuntime.phase
        RecLog.event("start.request", "id=$id phase=$phaseBefore")
        if (phaseBefore == RecordingPhase.STOPPING) {
            // Trwa domykanie poprzedniej sesji — nowy start musi poczekać.
            return
        }
        if (phaseBefore != RecordingPhase.IDLE && RecordingRuntime.meetingId != id) {
            // Druga równoczesna sesja jest zabroniona — bieżąca trwa dalej.
            Log.w("Szuflada", "Zignorowano drugi start nagrywania")
            val activeId = RecordingRuntime.meetingId ?: id
            startInForeground(
                RecordingNotifier.ongoing(
                    this,
                    activeId,
                    RecordingRuntime.state.value.elapsedMs,
                    starting = false
                )
            )
            return
        }

        val newSession = currentMeetingId != id
        currentMeetingId = id
        startedAtUtcMs = startedAt
        zoneId = zone
        if (newSession) {
            // Nowa sesja — ewentualne flagi poprzedniej nie mogą blokować startu.
            startSubmitted.set(false)
            stopping.set(false)
            pausing.set(false)
            appendOnStart = false
            callResumeAttempts = 0
            stopCallWatch()
            interruptionFlag = false
            interruptionReason = null
            lastNotifiedMinute = -1L
        }

        // Powiadomienie musi powstać natychmiast, jeszcze przed otwarciem mikrofonu.
        val notification = RecordingNotifier.ongoing(
            this,
            id,
            0L,
            starting = phaseBefore != RecordingPhase.RECORDING
        )
        if (!startInForeground(notification)) {
            failStart("System nie pozwolił uruchomić nagrywania w tle.", micAvailable = false)
            return
        }

        if (RecordingRuntime.phase == RecordingPhase.IDLE) {
            if (!RecordingRuntime.beginStart(this, id, startedAt)) {
                if (RecordingRuntime.phase == RecordingPhase.IDLE) {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    stopSelfSafely()
                }
                return
            }
        }

        startTicker()

        if (startSubmitted.compareAndSet(false, true)) {
            worker.execute {
                runCatching { doStart() }.onFailure {
                    Log.e("Szuflada", "Nieoczekiwany błąd startu nagrywania", it)
                    failStart("Nie udało się uruchomić nagrywania.", micAvailable = false)
                }
                // Po otwarciu mikrofonu domykamy sieroty z poprzednich sesji. Bez tego
                // dziennik po nieudanym Stop leżałby do najbliższego zimnego startu
                // aplikacji, czyli nagranie „znikało" z biblioteki na cały dzień.
                runCatching {
                    runBlocking { RecordingRecovery.recoverPending(this@RecordingService) }
                }.onFailure {
                    Log.w("Szuflada", "Domknięcie sierot nie powiodło się", it)
                }
            }
        }
    }

    private fun handleStop() {
        val phase = RecordingRuntime.phase
        val id = currentMeetingId ?: RecordingRuntime.meetingId
        RecLog.event("stop.request", "id=${id ?: "-"} phase=$phase")
        if (phase == RecordingPhase.IDLE) {
            // Usługa żyje, ale stan w pamięci jest już IDLE (np. po restarcie procesu
            // albo po wcześniejszym błędzie). Dziennik mógł zostać na dysku — wtedy
            // trzeba go domknąć, a nie tylko zgasić usługę, bo nagranie zostaje sierotą
            // do najbliższego zimnego startu aplikacji.
            val journal = id?.let { RecordingStorage.journalFile(this, it) }
            if (id != null && journal != null && journal.isFile && journal.length() > 0L) {
                RecLog.event("stop.recover", "id=$id journal=${journal.length()}B")
                currentMeetingId = id
                stopping.set(false)
                requestFinalize(reason = null, interrupted = false)
            } else {
                RecLog.event("stop.idle", "brak dziennika do domknięcia")
                stopSelfSafely()
            }
            return
        }
        requestFinalize(reason = null, interrupted = false)
    }

    /**
     * Wstrzymanie: zatrzymuje silnik (mikrofon i kodek zwolnione), ale NIE finalizuje
     * nagrania — dziennik czeka na wznowienie (`ACTION_RESUME`).
     */
    private fun handlePause() {
        val phase = RecordingRuntime.phase
        val id = currentMeetingId ?: RecordingRuntime.meetingId
        RecLog.event("pause.request", "id=${id ?: "-"} phase=$phase")
        if (phase != RecordingPhase.RECORDING) return
        if (!pausing.compareAndSet(false, true)) return
        val elapsed = engine?.elapsedMs() ?: RecordingRuntime.state.value.elapsedMs
        worker.execute {
            val recorder = engine
            runCatching {
                recorder?.requestStop()
                recorder?.awaitFinished(PAUSE_TIMEOUT_MS)
            }
            engine = null
            tickerRunning.set(false)
            releaseRecordingResources()
            RecordingRuntime.markPaused(elapsed)
            RecLog.event("pause.done", "id=${id ?: "-"} elapsed=$elapsed")
            mainHandler.post {
                runCatching {
                    val notif = if (callPause.get()) {
                        RecordingNotifier.pausedCall(this@RecordingService, id, elapsed)
                    } else {
                        RecordingNotifier.paused(this@RecordingService, id, elapsed)
                    }
                    NotificationManagerCompat.from(this@RecordingService)
                        .notify(RecordingNotifier.ONGOING_ID, notif)
                }
            }
        }
    }

    /** Wznowienie po pauzie: ta sama sesja, ten sam dziennik (dopisywanie ramek). */
    private fun handleResume() {
        val phase = RecordingRuntime.phase
        val id = currentMeetingId ?: RecordingRuntime.meetingId
        RecLog.event("resume.request", "id=${id ?: "-"} phase=$phase")
        if (phase != RecordingPhase.PAUSED || id == null) return
        if (destroying) return
        if (!RecordingRuntime.beginResume(this, id)) return
        pausing.set(false)
        stopping.set(false)
        startSubmitted.set(false)
        appendOnStart = true
        val notification = RecordingNotifier.ongoing(
            this,
            id,
            RecordingRuntime.state.value.elapsedMs,
            starting = true
        )
        if (!startInForeground(notification)) {
            failStart("System nie pozwolił wznowić nagrywania w tle.", micAvailable = false)
            return
        }
        startTicker()
        if (startSubmitted.compareAndSet(false, true)) {
            worker.execute {
                runCatching { doStart() }.onFailure {
                    Log.e("Szuflada", "Nieoczekiwany błąd wznowienia nagrywania", it)
                    failStart("Nie udało się wznowić nagrywania.", micAvailable = false)
                }
            }
        }
    }

    private fun doStart() {
        if (destroying) return
        val id = currentMeetingId
        if (id == null) {
            failStart("Brak identyfikatora spotkania.", micAvailable = false)
            return
        }
        if (RecordingRuntime.phase == RecordingPhase.STOPPING) return

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            failStart(
                "Brak zgody na mikrofon. Zezwól na dostęp do mikrofonu w Ustawieniach.",
                micAvailable = false
            )
            return
        }

        RecordingStorage.startRefusal(this)?.let {
            failStart(it, micAvailable = true)
            return
        }

        if (!ServiceLocator.requireInitialized()) {
            runCatching { ServiceLocator.init(this) }
                .onFailure {
                    Log.e("Szuflada", "Nie można otworzyć bazy", it)
                    failStart("Nie można otworzyć bazy spotkań.", micAvailable = true)
                    return
                }
        }
        val settings = runCatching { ServiceLocator.settings }.getOrElse {
            failStart("Nie można odczytać ustawień.", micAvailable = true)
            return
        }

        acquireWakeLock()
        requestAudioFocus()
        registerRecordingCallback()

        val recorder = RecordingEngine(
            context = this,
            meetingId = id,
            startedAtUtcMs = startedAtUtcMs,
            zoneId = zoneId,
            accountId = settings.accountId,
            rootFolderId = settings.rootFolderId,
            append = appendOnStart
        )
        appendOnStart = false
        engine = recorder

        val started = recorder.start()
        if (!started.ok) {
            failStart(
                started.reason ?: "Nie można uruchomić mikrofonu.",
                micAvailable = false
            )
            return
        }

        if (destroying) {
            // Usługa została zniszczona w trakcie otwierania wejścia.
            recorder.requestStop()
            recorder.awaitFinished(5_000L)
            return
        }

        if (RecordingRuntime.phase != RecordingPhase.STARTING) {
            // Stop, zniszczenie usługi albo inna zmiana fazy w trakcie otwierania wejścia.
            recorder.requestStop()
            recorder.awaitFinished(5_000L)
            return
        }

        RecordingRuntime.markRecording(recorder.currentParams())
        if (!RecordingNotifier.canPost(this)) {
            RecordingRuntime.setNotice(
                "Powiadomienia są wyłączone — Stop znajdziesz w aplikacji."
            )
        }
        mainHandler.post { updateOngoingNotification(starting = false) }
    }

    private fun requestFinalize(reason: String?, interrupted: Boolean) {
        if (RecordingRuntime.phase == RecordingPhase.IDLE) {
            stopSelfSafely()
            return
        }
        RecLog.event("finalize.request", "reason=${reason ?: "-"} interrupted=$interrupted")
        if (!stopping.compareAndSet(false, true)) return
        if (reason != null) {
            interruptionReason = reason
            interruptionFlag = interrupted
        }
        RecordingRuntime.markStopping()
        val id = currentMeetingId ?: RecordingRuntime.meetingId
        worker.execute {
            runCatching { doFinalize(id) }.onFailure {
                Log.e("Szuflada", "Nieoczekiwany błąd finalizacji nagrania", it)
                publishFailure("Nie udało się zakończyć nagrania. Plik roboczy zachowano.")
            }
        }
    }

    private fun doFinalize(meetingId: String?) {
        if (meetingId == null) {
            publishFailure("Brak identyfikatora nagrania. Plik roboczy zachowano.")
            return
        }
        val recorder = engine
        val paused = RecordingRuntime.state.value.paused
        if (recorder == null && !paused) {
            val journal = RecordingStorage.journalFile(this, meetingId)
            if (!journal.isFile || journal.length() <= 0L) {
                // Stop dotarł przed otwarciem mikrofonu — nie ma czego zapisywać.
                RecordingRuntime.finishFailure(
                    this,
                    "Nagrywanie zostało zatrzymane przed uruchomieniem mikrofonu."
                )
                mainHandler.post {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    stopSelfSafely()
                }
            } else {
                publishFailure("Nagrywanie nie zostało uruchomione. Plik roboczy zachowano.")
            }
            return
        }

        if (recorder != null) {
            RecLog.event("finalize.engineStop", "id=$meetingId")
            recorder.requestStop()
            if (!recorder.awaitFinished(FINALIZE_TIMEOUT_MS)) {
                RecLog.event("finalize.engineTimeout", "id=$meetingId")
                publishFailure(
                    "Nie udało się zatrzymać mikrofonu. Nagranie robocze zachowano do odzyskania."
                )
                return
            }
        }

        val result = recorder?.resultOrNull()
        val meta = RecordingMeta.read(RecordingStorage.metaFile(this, meetingId))
            ?: buildMetaFromResult(meetingId, result)
        if (meta == null) {
            publishFailure("Brak metadanych nagrania. Plik roboczy zachowano do odzyskania.")
            return
        }

        val journal = RecordingStorage.journalFile(this, meetingId)
        val muxed = RecordingMuxer.mux(this, meetingId, meta, journal)
        RecLog.event(
            "finalize.mux",
            "id=$meetingId ok=${muxed.ok} frames=${muxed.frameCount} size=${muxed.sizeBytes} dur=${muxed.durationMs} err=${muxed.error ?: "-"}"
        )
        if (!muxed.ok) {
            publishFailure(
                muxed.error ?: "Nie udało się zapisać pliku M4A. Plik roboczy zachowano."
            )
            return
        }

        val interrupted = interruptionFlag || result?.error != null ||
            interruptionReason != null
        val persisted = persistMeeting(meetingId, meta, muxed, interrupted)
        RecLog.event("finalize.persist", "id=$meetingId ok=$persisted")
        if (!persisted) {
            publishFailure(
                "Nie udało się dodać spotkania do biblioteki. Plik audio zachowano."
            )
            return
        }

        // Dopiero po potwierdzonym wpisie w bazie wolno usunąć źródło odzysku.
        val sessionDir = RecordingStorage.sessionDir(this, meetingId)
        RecLog.event("finalize.sessionDelete", "id=$meetingId files=${sessionDir.list()?.size ?: 0}")
        runCatching { sessionDir.deleteRecursively() }
        val startForState = meta.startedAtUtcMs.takeIf { it > 0L } ?: startedAtUtcMs
        RecordingRuntime.finishSuccess(
            context = this,
            meetingId = meetingId,
            startedAtUtcMs = startForState,
            durationMs = muxed.durationMs,
            interrupted = interrupted
        )
        mainHandler.post { completeService(meetingId, interrupted) }
    }

    private fun persistMeeting(
        meetingId: String,
        meta: RecordingMeta,
        muxed: RecordingMuxer.Result,
        interrupted: Boolean
    ): Boolean = runBlocking {
        try {
            if (!ServiceLocator.requireInitialized()) ServiceLocator.init(this@RecordingService)
            val db = ServiceLocator.db
            val settings = ServiceLocator.settings

            val startUtcMs = if (meta.startedAtUtcMs > 0L) meta.startedAtUtcMs else startedAtUtcMs
            val zone = meta.zoneId.ifBlank { zoneId }
                .ifBlank { ZoneId.systemDefault().id }
            val durationMs = muxed.durationMs.coerceAtLeast(1L)
            val endUtcMs = startUtcMs + durationMs
            val localStartDate = runCatching {
                Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of(zone)).toLocalDate().toString()
            }.getOrElse {
                Instant.ofEpochMilli(startUtcMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
            }
            val now = System.currentTimeMillis()

            db.withTransaction {
                val existing = db.meetingDao().byId(meetingId)
                if (existing == null) {
                    db.meetingDao().upsert(
                        MeetingEntity(
                            id = meetingId,
                            accountId = meta.accountId ?: settings.accountId,
                            rootFolderId = meta.rootFolderId ?: settings.rootFolderId,
                            startUtcMs = startUtcMs,
                            endUtcMs = endUtcMs,
                            zoneId = zone,
                            localStartDate = localStartDate,
                            durationMs = durationMs,
                            topic = null,
                            topicMode = TopicMode.NONE.name,
                            interrupted = interrupted,
                            createdAt = now,
                            updatedAt = now,
                            baseName = null,
                            dayFolderId = null,
                            summaryFileId = null
                        )
                    )
                } else if (existing.durationMs <= 0L || existing.endUtcMs <= existing.startUtcMs) {
                    db.meetingDao().update(
                        existing.copy(
                            endUtcMs = endUtcMs,
                            durationMs = durationMs,
                            interrupted = existing.interrupted || interrupted,
                            updatedAt = now
                        )
                    )
                }

                val existingFile = db.fileDao().one(meetingId, FileRole.AUDIO.name)
                if (existingFile == null) {
                    db.fileDao().upsert(
                        MeetingFileEntity(
                            meetingId = meetingId,
                            role = FileRole.AUDIO.name,
                            driveFileId = null,
                            parentId = null,
                            version = null,
                            sizeBytes = muxed.sizeBytes,
                            sha256 = null,
                            localPath = muxed.path,
                            nameMode = NameMode.INHERIT.name,
                            displayName = null,
                            linkedAt = now,
                            verifiedAt = null,
                            origin = "RECORDED",
                            absent = false
                        )
                    )
                } else if (existingFile.localPath.isNullOrBlank()) {
                    db.fileDao().upsert(
                        existingFile.copy(
                            localPath = muxed.path,
                            sizeBytes = muxed.sizeBytes,
                            absent = false,
                            origin = existingFile.origin.ifBlank { "RECORDED" }
                        )
                    )
                }
            }
            true
        } catch (t: Throwable) {
            Log.e("Szuflada", "Zapis spotkania do bazy nie powiódł się", t)
            false
        }
    }

    private fun buildMetaFromResult(meetingId: String, result: RecordingEngine.CaptureResult?): RecordingMeta? {
        if (result == null) return null
        val settings = runCatching { ServiceLocator.settings }.getOrNull()
        return RecordingMeta(
            meetingId = meetingId,
            sampleRate = result.params.sampleRate,
            channels = result.params.channels,
            bitRate = result.params.bitRate,
            mime = result.params.mime,
            aacProfile = 2,
            startedAtUtcMs = result.params.startedAtUtcMs,
            zoneId = result.params.zoneId,
            frameCount = result.frameCount,
            durationMs = result.durationMs,
            csd0 = result.csd0,
            accountId = settings?.accountId,
            rootFolderId = settings?.rootFolderId,
            completed = true
        )
    }

    private fun completeService(meetingId: String, interrupted: Boolean) {
        RecLog.event("service.complete", "id=$meetingId interrupted=$interrupted")
        tickerRunning.set(false)
        mainHandler.removeCallbacks(ticker)
        stopCallWatch()
        releaseRecordingResources()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        RecordingNotifier.finished(this, meetingId, interrupted)
        stopSelfSafely()
    }

    private fun failStart(reason: String, micAvailable: Boolean) {
        if (stopping.get()) return
        stopping.set(true)
        tickerRunning.set(false)
        mainHandler.removeCallbacks(ticker)
        stopCallWatch()
        releaseRecordingResources()
        RecordingRuntime.finishFailure(this, reason, micAvailable)
        mainHandler.post {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            RecordingNotifier.failed(this, reason)
            stopSelfSafely()
        }
    }

    private fun publishFailure(message: String) {
        RecLog.event("failure", message)
        stopCallWatch()
        RecordingRuntime.finishFailure(this, message)
        mainHandler.post {
            tickerRunning.set(false)
            mainHandler.removeCallbacks(ticker)
            releaseRecordingResources()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            RecordingNotifier.failed(this, message)
            stopSelfSafely()
        }
    }

    // ------------------------------------------------------------------ ticker

    private val ticker = object : Runnable {
        override fun run() {
            if (!tickerRunning.get()) return
            val phase = RecordingRuntime.phase
            if (phase != RecordingPhase.STARTING && phase != RecordingPhase.RECORDING) return

            val recorder = engine
            if (recorder != null && phase == RecordingPhase.RECORDING) {
                val elapsed = recorder.elapsedMs()
                RecordingRuntime.updateElapsed(elapsed)

                val minute = elapsed / 60_000L
                if (minute != lastNotifiedMinute) {
                    lastNotifiedMinute = minute
                    updateOngoingNotification(starting = false)
                }

                if (!recorder.isRunning) {
                    requestFinalize(
                        recorder.error ?: RecordingEngine.MIC_FAILED,
                        interrupted = true
                    )
                    return
                }
                checkAudioMode()
            }
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    private fun startTicker() {
        if (tickerRunning.compareAndSet(false, true)) {
            mainHandler.postDelayed(ticker, 1_000L)
        }
    }

    private fun hasTelephonyFeature(): Boolean =
        runCatching { packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) }
            .getOrDefault(false)

    private fun isCallMode(mode: Int): Boolean =
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION

    private fun currentAudioMode(): Int =
        runCatching { audioManager?.mode }.getOrNull() ?: AudioManager.MODE_NORMAL

    private fun autoResumeAfterCallEnabled(): Boolean =
        runCatching { ServiceLocator.settings.autoResumeAfterCall }.getOrDefault(true)

    /** Auto-pauza po rozmowie tylko na telefonie (BOOX nie ma telefonii) i gdy włączona w Ustawieniach. */
    private fun callAutoPauseAllowed(): Boolean =
        hasTelephonyFeature() && autoResumeAfterCallEnabled()

    private fun callAutoPausePossible(): Boolean =
        callAutoPauseAllowed() && callResumeAttempts < CallAutoResumeRule.MAX_ATTEMPTS

    private fun checkAudioMode() {
        if (!isCallMode(currentAudioMode())) return
        if (callAutoPausePossible()) {
            beginCallPause()
        } else {
            requestFinalize(
                "Połączenie telefoniczne przerwało nagrywanie. Zapisano dotychczasową część.",
                interrupted = true
            )
        }
    }

    /** Wstrzymuje nagranie zamiast je kończyć — po rozmowie wznowi tę samą sesję (#29). */
    private fun beginCallPause() {
        if (RecordingRuntime.phase != RecordingPhase.RECORDING) return
        if (!callPause.compareAndSet(false, true)) return
        callPausedAtMs = SystemClock.elapsedRealtime()
        callNormalSinceMs = 0L
        RecLog.event("call.pause", "id=${currentMeetingId ?: "-"} attempts=$callResumeAttempts")
        handlePause()
        mainHandler.postDelayed(callWatcher, CallAutoResumeRule.POLL_MS)
    }

    private val callWatcher = object : Runnable {
        override fun run() {
            if (!callPause.get()) return
            val now = SystemClock.elapsedRealtime()
            val inCall = isCallMode(currentAudioMode())
            if (inCall) {
                callNormalSinceMs = 0L
            } else if (callNormalSinceMs == 0L) {
                callNormalSinceMs = now
            }
            val normalMs = if (callNormalSinceMs == 0L) 0L else now - callNormalSinceMs
            val action = CallAutoResumeRule.decide(
                paused = RecordingRuntime.phase == RecordingPhase.PAUSED,
                inCall = inCall,
                waitedMs = now - callPausedAtMs,
                normalMs = normalMs,
                attempts = callResumeAttempts
            )
            when (action) {
                CallAutoResumeRule.Action.WAIT ->
                    mainHandler.postDelayed(this, CallAutoResumeRule.POLL_MS)
                CallAutoResumeRule.Action.RESUME -> autoResumeAfterCall()
                CallAutoResumeRule.Action.GIVE_UP -> giveUpCallWait()
                CallAutoResumeRule.Action.STOP_WAITING -> callPause.set(false)
            }
        }
    }

    private fun autoResumeAfterCall() {
        if (RecordingRuntime.phase != RecordingPhase.PAUSED) {
            callPause.set(false)
            return
        }
        callResumeAttempts++
        RecLog.event("call.resume.auto", "id=${currentMeetingId ?: "-"} attempt=$callResumeAttempts")
        callPause.set(false)
        callNormalSinceMs = 0L
        handleResume()
    }

    private fun giveUpCallWait() {
        callPause.set(false)
        RecLog.event(
            "call.waitLimit",
            "id=${currentMeetingId ?: "-"} waited=${SystemClock.elapsedRealtime() - callPausedAtMs}"
        )
        requestFinalize(
            "Rozmowa telefoniczna trwa dłużej niż limit czekania. Zapisano dotychczasową część.",
            interrupted = true
        )
    }

    /** „Nie wznawiaj” z powiadomienia: zostaje pauza ręczna (Wznów / Stop). */
    private fun handleCancelAutoResume() {
        if (!callPause.get()) return
        callPause.set(false)
        callNormalSinceMs = 0L
        mainHandler.removeCallbacks(callWatcher)
        RecLog.event("call.cancelAuto", "id=${currentMeetingId ?: "-"}")
        val id = currentMeetingId ?: RecordingRuntime.meetingId ?: return
        if (RecordingRuntime.phase != RecordingPhase.PAUSED) return
        val elapsed = RecordingRuntime.state.value.elapsedMs
        runCatching {
            NotificationManagerCompat.from(this).notify(
                RecordingNotifier.ONGOING_ID,
                RecordingNotifier.paused(this, id, elapsed)
            )
        }
    }

    private fun stopCallWatch() {
        callPause.set(false)
        callNormalSinceMs = 0L
        mainHandler.removeCallbacks(callWatcher)
        mainHandler.removeCallbacks(focusProbe)
    }

    private fun updateOngoingNotification(starting: Boolean) {
        val id = currentMeetingId ?: RecordingRuntime.meetingId ?: return
        if (RecordingRuntime.phase == RecordingPhase.IDLE) return
        val elapsed = RecordingRuntime.state.value.elapsedMs
        val notification = RecordingNotifier.ongoing(this, id, elapsed, starting)
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(RecordingNotifier.ONGOING_ID, notification)
        }
    }

    private fun startInForeground(notification: Notification): Boolean = runCatching {
        ServiceCompat.startForeground(
            this,
            RecordingNotifier.ONGOING_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )
        true
    }.onFailure {
        Log.e("Szuflada", "startForeground(microphone) nie powiódł się", it)
    }.getOrDefault(false)

    // ------------------------------------------------------------------ zasoby

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Szuflada::Nagrywanie"
            ).apply {
                setReferenceCounted(false)
                acquire(8L * 60L * 60L * 1000L)
            }
        }.onFailure { Log.w("Szuflada", "Nie udało się wziąć WakeLock", it) }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> handleFocusLoss()
        }
    }

    /**
     * Utrata fokusu: telefon potrafi zabrać fokus chwilę przed przełączeniem trybu audio,
     * więc najpierw sprawdzamy tryb rozmowy (i za chwilę jeszcze raz). Brak trybu rozmowy
     * kończy nagranie jako przerwane — tak jak dotąd dla YouTube, nawigacji itp.
     */
    private fun handleFocusLoss() {
        if (RecordingRuntime.phase != RecordingPhase.RECORDING) return
        if (callAutoPausePossible()) {
            if (isCallMode(currentAudioMode())) {
                beginCallPause()
            } else {
                mainHandler.removeCallbacks(focusProbe)
                mainHandler.postDelayed(focusProbe, FOCUS_CALL_PROBE_MS)
            }
            return
        }
        requestFinalize(
            "Inna aplikacja przejęła dźwięk. Zapisano dotychczasową część nagrania.",
            interrupted = true
        )
    }

    private val focusProbe = Runnable {
        if (RecordingRuntime.phase != RecordingPhase.RECORDING) return@Runnable
        if (callAutoPausePossible() && isCallMode(currentAudioMode())) {
            beginCallPause()
        } else {
            requestFinalize(
                "Inna aplikacja przejęła dźwięk. Zapisano dotychczasową część nagrania.",
                interrupted = true
            )
        }
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        if (focusRequest != null) return
        runCatching {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(focusListener, mainHandler)
                .setWillPauseWhenDucked(false)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        }.onFailure { Log.w("Szuflada", "requestAudioFocus nie powiódł się", it) }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager
        val request = focusRequest
        focusRequest = null
        if (manager != null && request != null) {
            runCatching { manager.abandonAudioFocusRequest(request) }
        }
    }

    private val silenceCheck = Runnable {
        if (RecordingRuntime.phase != RecordingPhase.RECORDING) return@Runnable
        val manager = audioManager ?: return@Runnable
        val sessionId = engine?.audioSessionId() ?: 0
        if (sessionId <= 0) return@Runnable
        val configs = runCatching { manager.activeRecordingConfigurations }.getOrNull()
            ?: return@Runnable
        val silenced = configs.any {
            it.clientAudioSessionId == sessionId && it.isClientSilenced
        }
        if (silenced) {
            requestFinalize(
                "System wyciszył mikrofon. Zapisano dotychczasową część nagrania.",
                interrupted = true
            )
        }
    }

    private fun registerRecordingCallback() {
        val manager = audioManager ?: return
        if (recordingCallback != null) return
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                if (RecordingRuntime.phase != RecordingPhase.RECORDING) return
                mainHandler.removeCallbacks(silenceCheck)
                mainHandler.postDelayed(silenceCheck, SILENCE_RECHECK_MS)
            }
        }
        recordingCallback = callback
        runCatching { manager.registerAudioRecordingCallback(callback, mainHandler) }
            .onFailure { Log.w("Szuflada", "Rejestracja AudioRecordingCallback nie powiodła się", it) }
    }

    private fun unregisterRecordingCallback() {
        mainHandler.removeCallbacks(silenceCheck)
        val callback = recordingCallback
        recordingCallback = null
        if (callback != null) {
            runCatching { audioManager?.unregisterAudioRecordingCallback(callback) }
        }
    }

    private fun releaseRecordingResources() {
        tickerRunning.set(false)
        releaseWakeLock()
        abandonAudioFocus()
        unregisterRecordingCallback()
    }

    private fun stopSelfSafely() {
        runCatching { stopSelf() }
    }

    override fun onDestroy() {
        destroying = true
        tickerRunning.set(false)
        callPause.set(false)
        mainHandler.removeCallbacksAndMessages(null)

        val recorder = engine
        if (recorder != null) {
            recorder.requestStop()
            runCatching { worker.execute { recorder.awaitFinished(10_000L) } }
        }
        releaseRecordingResources()

        if (!stopping.get() && RecordingRuntime.phase != RecordingPhase.IDLE) {
            RecordingRuntime.finishFailure(
                this,
                "Nagrywanie zostało przerwane. Dostępna część zostanie odzyskana przy następnym uruchomieniu."
            )
        }
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val FINALIZE_TIMEOUT_MS = 20_000L
        private const val PAUSE_TIMEOUT_MS = 15_000L
        private const val SILENCE_RECHECK_MS = 2_000L
        private const val FOCUS_CALL_PROBE_MS = 1_500L
    }
}
