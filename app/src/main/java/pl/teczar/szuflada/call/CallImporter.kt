package pl.teczar.szuflada.call

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.MeetingKind
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.TopicMode
import pl.teczar.szuflada.drive.DriveSyncScheduler
import pl.teczar.szuflada.rec.RecordingMeta
import pl.teczar.szuflada.rec.RecordingMuxer
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wciąga nagrania rozmów zapisane przez demona do biblioteki Szuflady.
 *
 * Demon działa jako `shell`, więc nie może pisać do prywatnego katalogu aplikacji;
 * pisze do `files/calls/<sesja>/` na pamięci współdzielonej. Tutaj zamieniamy PCM
 * na M4A tym samym muxerem, którego używa nagrywanie spotkań, i zakładamy wpis
 * z `kind = CALL`. Sesja znika dopiero po potwierdzonym zapisie w bazie, więc
 * przerwany import powtarza się przy następnym starcie zamiast gubić nagranie.
 */
internal object CallImporter {

    private const val STOP_MARKER = "audio.stop"
    /** Poniżej dwóch sekund to nie rozmowa, a stuknięcie w mikrofon. */
    private const val MIN_SEGMENT_BYTES = 2L * 48_000L * 2L


    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    /**
     * Import potrafi być wołany z dwóch miejsc naraz (odbiornik po rozmowie i wejście do aplikacji).
     * Dwa kodery piszące do tej samej sesji zamieniły jedną rozmowę w plik 00:34 (13.12),
     * więc wszystkie wywołania przechodzą przez jeden zamek.
     */
    private val importLock = kotlinx.coroutines.sync.Mutex()

    data class Outcome(
        val imported: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val lastMeetingId: String? = null
    )

    /** Katalog, do którego pisze demon. Tworzony przy starcie aplikacji. */
    fun sessionsDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "calls").apply { mkdirs() }
    }

    /** Wariant „odpal i zapomnij” — wołany z Application.onCreate, nie blokuje wątku głównego. */
    fun importPending(context: Context) {
        val app = context.applicationContext
        if (!running.compareAndSet(false, true)) return
        scope.launch {
            try {
                importPendingNow(app)
            } catch (t: Throwable) {
                Log.e("Szuflada", "Import rozmów nie powiódł się", t)
            } finally {
                running.set(false)
            }
        }
    }

    suspend fun importPendingNow(context: Context): Outcome =
        importLock.withLock { importPendingLocked(context) }

    private suspend fun importPendingLocked(context: Context): Outcome {
        if (!ServiceLocator.requireInitialized()) ServiceLocator.init(context)
        val root = sessionsDir(context)
        val sessions = root.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            .orEmpty()

        var imported = 0
        var skipped = 0
        var failed = 0
        var lastId: String? = null

        val recording = CallArmer.armedSession(context)?.absolutePath
        for (dir in sessions) {
            // Sesja, która właśnie nagrywa, nie może być importowana: transkodowanie i sprzątanie
            // usunęłyby otwarty `audio.pcm`, a rozmowa urwałaby się w połowie. Proces aplikacji
            // startuje też z WorkManagera, więc trafiamy tu w trakcie nagrania rutynowo.
            if (dir.absolutePath == recording && !File(dir, STOP_MARKER).exists()) {
                skipped++
                continue
            }
            // Tryb długożyjący (#22): katalog sterujący (bez audio) i sesja, do której demon
            // jeszcze pisze (`audio.active`), czekają — inaczej import uciąłby nagranie.
            if (File(dir, CallArmer.LIVE_CONTROL).isFile) {
                skipped++
                continue
            }
            if (File(dir, "audio.active").isFile) {
                skipped++
                continue
            }
            when (val result = importSession(context, dir)) {
                is SessionResult.Imported -> {
                    imported++
                    lastId = result.meetingId
                }
                is SessionResult.Skipped -> skipped++
                is SessionResult.Failed -> {
                    failed++
                    Log.w("Szuflada", "Rozmowa ${dir.name}: ${result.reason}")
                }
            }
        }

        if (imported > 0) {
            Log.i("Szuflada", "Zaimportowano rozmów: $imported (pominięte $skipped, błędy $failed)")
        }
        return Outcome(imported, skipped, failed, lastId)
    }

    private sealed interface SessionResult {
        data class Imported(val meetingId: String) : SessionResult
        data object Skipped : SessionResult
        data class Failed(val reason: String) : SessionResult
    }

    private suspend fun importSession(context: Context, dir: File): SessionResult {
        val pcm = File(dir, "audio.pcm").takeIf { it.isFile && it.length() > 0L }
        val wav = File(dir, "audio.wav").takeIf { it.isFile && it.length() > 0L }
        // Rozmowa VoIP nie idzie przez `VOICE_CALL`, więc jej treść jest w `voip.pcm` — i to ono
        // jest wtedy rozmową, a nie puste nagranie telefoniczne.
        // Demon pisze `audio.voip.pcm` (baza sesji to `audio`), a nie `voip.pcm` — bez tej nazwy
        // import brał 6 s ciszy po rozmowie WhatsApp zamiast 32 s samej rozmowy (zmierzone 13.12).
        val voipPcm = listOf("audio.voip.pcm", "voip.pcm")
            .map { File(dir, it) }
            .firstOrNull { it.isFile && it.length() > 0L }
        val source = listOfNotNull(voipPcm, pcm, wav).maxByOrNull { it.length() } ?: run {
            // Katalog bez audio to pozostałość po nieudanym uzbrojeniu — po godzinie nie ma czego
            // ratować, a bez sprzątania każdy raport importu kończy się licznikiem błędów.
            if (isEmptySessionJunk(dir)) {
                dir.deleteRecursively()
                return SessionResult.Skipped
            }
            return SessionResult.Failed("brak pliku audio")
        }
        val sidecar = readSidecar(File(dir, "audio.json"))
            ?: readSidecar(File(dir, "call.json"))
        // Demon zapisuje SOURCE <numer> przy starcie; to jedyny ślad, czy nagranie ma obie strony.
        val captureSource = if (source == voipPcm) {
            // Nagranie z mikrofonu ma z definicji jedną stronę — chip w bibliotece musi to mówić.
            android.media.MediaRecorder.AudioSource.MIC
        } else {
            readCaptureSource(File(dir, "daemon.log"))
        }

        // Jedna sesja może objąć kilka rozmów pod rząd: demon czeka 15 s ciszy, zanim zamknie
        // nagranie, więc drugi telefon w tej przerwie wchodzi do tego samego pliku. Granice
        // zapisuje w logu (VOIP SEG_OPEN/SEG_CLOSE z licznikiem bajtów) i tu je rozcinamy.
        if (source == voipPcm) {
            val raw = readVoipSegments(File(dir, "daemon.log"))
            val segments = raw.filter { it.endByte - it.startByte >= MIN_SEGMENT_BYTES }
            // O cięciu decydują surowe znaczniki: filtr długości nie może zamienić dwóch
            // rozmów w jeden wpis (13.12, przegląd). Krótkie odcinki i tak odrzuci import.
            if (raw.size >= 2) {
                val usable = if (segments.isEmpty()) raw else segments
                return importSegments(context, dir, source, usable, sidecar, captureSource, isVoip = true)
            }
        } else {
            // To samo dla zwykłych rozmów: demon znaczy granice, gdy włącza się tryb MODE_IN_CALL.
            val raw = readCallSegments(File(dir, "daemon.log"))
            val segments = raw.filter { it.endByte - it.startByte >= MIN_SEGMENT_BYTES }
            if (raw.size >= 2) {
                val usable = if (segments.isEmpty()) raw else segments
                return importSegments(context, dir, source, usable, sidecar, captureSource, isVoip = false)
            }
        }

        val meetingId = meetingIdFor(dir.name)
        val db = ServiceLocator.db

        // Sesja już wciągnięta — plik audio istnieje, więc nie ma czego powtarzać.
        val existing = db.meetingDao().byId(meetingId)
        if (existing != null) {
            val audio = db.fileDao().one(meetingId, FileRole.AUDIO.name)
            val path = audio?.localPath
            if (path != null && File(path).isFile) {
                dir.deleteRecursively()
                return SessionResult.Skipped
            }
        }

        val sampleRate = sidecar?.optInt("sampleRate", 0)?.takeIf { it > 0 } ?: 48_000
        val channels = sidecar?.optInt("channels", 0)?.takeIf { it > 0 } ?: 1
        // Ciszę mierzymy z samego nagrania, nie z cudzego wpisu: PCM z samymi zerami
        // znaczy, że demon nie dostał audio (np. brak atrybucji albo rozmowa nie trwała).
        val header = if (source.name.endsWith(".wav", ignoreCase = true)) 44L else 0L
        val peak = CallTranscoder.pcmPeak(source, header)
        val bytesPerSecond = sampleRate.toLong() * channels * 2L
        // Demon dopisuje po rozmowie kilkanaście sekund ciszy do auto-stopu, a `CALL SEG_CLOSE`
        // wskazuje ostatni bajt rozmowy. Bez tego cięcia wpis miał 01:25 dla rozmowy 50 s.
        // Nagranie z mikrofonu (VoIP) nie ma granic trybu rozmowy, więc jego nie ruszamy.
        val segmentEnd = if (source == voipPcm) 0L else lastCallSegmentEnd(File(dir, "daemon.log"))
        val audioBytes = (source.length() - header).coerceAtLeast(0L)
        val cut = if (segmentEnd > 0L && bytesPerSecond > 0L) {
            minOf(audioBytes, segmentEnd + 500L * bytesPerSecond / 1000L)
        } else {
            audioBytes
        }
        val pcmDuration = if (bytesPerSecond > 0L) cut * 1000L / bytesPerSecond else 0L
        if (pcmDuration < 500L) {
            // Za krótkie, żeby było rozmową. Świeżą sesję zostawiamy człowiekowi (może właśnie trwa),
            // ale starszą niż doba kasujemy: inaczej każde uruchomienie raportuje dziesiątki
            // „błędów importu” po testowych uzbrojeniach i nikt nie wie, co z tym zrobić.
            val ageMs = System.currentTimeMillis() - dir.lastModified()
            if (ageMs > 24 * 60 * 60 * 1000L) {
                dir.deleteRecursively()
                return SessionResult.Skipped
            }
            return SessionResult.Failed("nagranie krótsze niż 0,5 s")
        }

        val journal = File(dir, "frames.adts")
        val encodeStart = System.currentTimeMillis()
        val transcoded = CallTranscoder.pcmToAdtsJournal(
            pcm = source,
            journal = journal,
            sampleRate = sampleRate,
            channels = channels,
            maxBytes = cut
        )
        Log.d("Szuflada", "import.encode mid=$meetingId ms=${System.currentTimeMillis() - encodeStart} bytes=$cut")
        if (!transcoded.ok) return SessionResult.Failed(transcoded.error ?: "transkodowanie nie powiodło się")

        val startedAt = startedAtOf(dir.name, sidecar?.optLong("startedAt", 0L) ?: 0L)
        val zone = ZoneId.systemDefault().id
        val meta = RecordingMeta(
            meetingId = meetingId,
            sampleRate = sampleRate,
            channels = channels,
            bitRate = 64_000,
            mime = "audio/mp4a-latm",
            aacProfile = 2,
            startedAtUtcMs = startedAt,
            zoneId = zone,
            frameCount = transcoded.frameCount,
            durationMs = pcmDuration,
            csd0 = null,
            accountId = ServiceLocator.settings.accountId,
            rootFolderId = ServiceLocator.settings.rootFolderId,
            completed = true
        )

        val muxStart = System.currentTimeMillis()
        val muxed = RecordingMuxer.mux(context, meetingId, meta, journal)
        Log.d("Szuflada", "import.mux mid=$meetingId ms=${System.currentTimeMillis() - muxStart}")
        if (!muxed.ok) return SessionResult.Failed(muxed.error ?: "muxowanie nie powiodło się")

        val saveStart = System.currentTimeMillis()
        val saved = persist(
            context, meetingId, meta, muxed.path, muxed.sizeBytes, muxed.durationMs, peak <= 0, captureSource,
            isVoip = source == voipPcm
        )
        Log.d("Szuflada", "import.persist mid=$meetingId ms=${System.currentTimeMillis() - saveStart}")
        if (!saved) return SessionResult.Failed("zapis wpisu nie powiódł się")

        journal.delete()
        dir.deleteRecursively()
        return SessionResult.Imported(meetingId)
    }

    private suspend fun persist(
        context: Context,
        meetingId: String,
        meta: RecordingMeta,
        audioPath: String?,
        sizeBytes: Long,
        durationMs: Long,
        silent: Boolean,
        captureSource: Int?,
        isVoip: Boolean = false
    ): Boolean {
        return try {
            val db = ServiceLocator.db
            val settings = ServiceLocator.settings
            val startUtcMs = if (meta.startedAtUtcMs > 0L) {
                meta.startedAtUtcMs
            } else {
                (System.currentTimeMillis() - durationMs).coerceAtLeast(0L)
            }
            val zone = meta.zoneId.ifBlank { ZoneId.systemDefault().id }
            val duration = durationMs.coerceAtLeast(1L)
            val endUtcMs = startUtcMs + duration
            val localDate = runCatching {
                Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of(zone)).toLocalDate().toString()
            }.getOrElse {
                Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()
            }
            val now = System.currentTimeMillis()

            // Rejestr połączeń jest jedynym miejscem, gdzie numer jest także dla rozmów
            // wychodzących; szukamy dopiero tutaj, bo sesja jest już domknięta i znamy jej koniec.
            //
            // Wyjątek: rozmowa internetowa. WhatsApp nie zapisuje się w rejestrze, więc każde
            // trafienie w oknie ±3 min to cudze połączenie — 13.12 rozmowa z Matthiasem dostała
            // nazwę „Lina Sokol" po nieodebranych próbach do niej zaraz po rozmowie.
            val caller = if (isVoip) null else CallerLookup.find(context, startUtcMs, endUtcMs)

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
                            localStartDate = localDate,
                            durationMs = duration,
                            // Kto dzwonił, jeśli telefon to wie: nazwa z kontaktów albo numer.
                            // Puste pole zostaje puste — ręczna edycja i „Zmień temat” bez zmian.
                            topic = caller?.label,
                            topicMode = if (caller != null) TopicMode.USER.name else TopicMode.NONE.name,
                            interrupted = silent,
                            createdAt = now,
                            updatedAt = now,
                            baseName = null,
                            dayFolderId = null,
                            summaryFileId = null,
                            kind = MeetingKind.CALL.name,
                            captureSource = captureSource,
                            voip = isVoip
                        )
                    )
                } else {
                    db.meetingDao().update(
                        existing.copy(
                            topic = existing.topic ?: caller?.label,
                            durationMs = duration,
                            endUtcMs = endUtcMs,
                            kind = MeetingKind.CALL.name,
                            interrupted = existing.interrupted || silent,
                            captureSource = captureSource ?: existing.captureSource,
                            voip = existing.voip || isVoip,
                            updatedAt = now
                        )
                    )
                }

                if (audioPath != null) {
                    val file = db.fileDao().one(meetingId, FileRole.AUDIO.name)
                    db.fileDao().upsert(
                        MeetingFileEntity(
                            meetingId = meetingId,
                            role = FileRole.AUDIO.name,
                            driveFileId = file?.driveFileId,
                            parentId = file?.parentId,
                            version = file?.version,
                            sizeBytes = sizeBytes,
                            sha256 = file?.sha256,
                            localPath = audioPath,
                            nameMode = file?.nameMode ?: NameMode.INHERIT.name,
                            displayName = file?.displayName,
                            linkedAt = file?.linkedAt ?: now,
                            verifiedAt = file?.verifiedAt,
                            origin = "RECORDED",
                            absent = false
                        )
                    )
                }
            }

            // Wpis istnieje — teraz kolejkujemy wysyłkę, tak samo jak po nagraniu spotkania.
            if (audioPath != null) {
                runCatching {
                    ServiceLocator.drive.queue.enqueueAudioUpload(meetingId, audioPath)
                    DriveSyncScheduler.syncNow(context)
                }.onFailure { Log.w("Szuflada", "Rozmowa $meetingId: nie udało się zakolejkować wysyłki", it) }
            }
            true
        } catch (t: Throwable) {
            Log.e("Szuflada", "Import rozmowy $meetingId: wpis nie powstał", t)
            false
        }
    }

    /** Identyfikator wyprowadzony z nazwy sesji — ten sam przy każdym powtórzonym imporcie. */
    internal fun meetingIdFor(sessionName: String): String = "call-${sanitize(sessionName)}"

    private fun sanitize(name: String): String =
        name.trim().replace(Regex("[^A-Za-z0-9._-]"), "-").ifBlank { "sesja" }

    /**
     * Źródło audio z logu demona (`SOURCE 4 rate=48000 ch=1`). VOICE_CALL = 4 znaczy obie strony;
     * MIC = 1 czy CAMCORDER = 5 znaczą nagranie jednostronne i interfejs musi to pokazać.
     */
    /**
     * Czy katalog sesji to śmieć po nieudanym uzbrojeniu: brak jakiegokolwiek audio i cisza
     * w plikach od ponad godziny. Świeży katalog zostawiamy, bo demon może właśnie startować.
     */
    internal fun isEmptySessionJunk(dir: File, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (File(dir, "audio.pcm").isFile || File(dir, "audio.wav").isFile) return false
        if (File(dir, "audio.voip.pcm").isFile || File(dir, "voip.pcm").isFile) return false
        // Bez znacznika stopu nie wiemy, czy sesja się skończyła: uzbrojony demon trzyma katalog
        // otwarty, a plik audio powstaje dopiero przy pierwszym dźwięku — mógłby jeszcze nagrać.
        // Sesja jest domknięta znacznikiem `audio.stop` (zwykłe uzbrojenie) albo `audio.done`
        // (#22, tryb długożyjący).
        val files = dir.listFiles() ?: return false
        // Katalog bez ani jednego pliku to nieudane uzbrojenie: demon nie wstał, więc nie ma
        // nawet logu. Takich pustych katalogów potrafi zostać kilkadziesiąt po testach i każde
        // uruchomienie liczy je jako błędy importu.
        if (files.isEmpty()) return nowMs - dir.lastModified() > 10L * 60L * 1000L
        if (!File(dir, "audio.stop").isFile && !File(dir, "audio.done").isFile) return false
        val newest = files.maxOfOrNull { it.lastModified() } ?: dir.lastModified()
        return nowMs - newest > 60L * 60L * 1000L
    }

    /** Jedna rozmowa wewnątrz sesji: zakres bajtów w `audio.voip.pcm` i jej czas. */
    internal data class VoipSegment(
        val startByte: Long,
        val endByte: Long,
        val startAt: Long,
        val endAt: Long
    )

    /**
     * Granice rozmów zapisane przez demona w `daemon.log`. Pusty wynik znaczy „starszy demon,
     * bez znaczników” — wtedy cała sesja zostaje jedną rozmową, jak dotąd.
     */
    internal fun readVoipSegments(log: File): List<VoipSegment> = readSegments(log, "VOIP")

    /** Granice rozmów telefonicznych — tryb MODE_IN_CALL, zapisywany jako `CALL SEG_*`. */
    internal fun readCallSegments(log: File): List<VoipSegment> = readSegments(log, "CALL")

    /**
     * Ostatnia granica końca rozmowy z logu demona, w bajtach PCM. Po niej demon nagrywa jeszcze
     * kilkanaście sekund ciszy do auto-stopu — import ma kodować tylko to, co przed nią.
     */
    internal fun lastCallSegmentEnd(log: File): Long {
        if (!log.isFile) return 0L
        var last = 0L
        runCatching {
            log.useLines { lines ->
                lines.forEach { line ->
                    if (line.startsWith("CALL SEG_CLOSE bytes=")) {
                        val value = line.substringAfter("bytes=").substringBefore(' ').toLongOrNull()
                        if (value != null) last = value
                    }
                }
            }
        }
        return last
    }

    internal fun readSegments(log: File, prefix: String): List<VoipSegment> = runCatching {
        if (!log.isFile) return emptyList()
        val open = Regex("""$prefix SEG_OPEN bytes=(\d+) at=(\d+)""")
        val close = Regex("""$prefix SEG_CLOSE bytes=(\d+) at=(\d+)""")
        val found = mutableListOf<VoipSegment>()
        var pendingStart = -1L
        var pendingAt = 0L
        log.useLines { lines ->
            for (line in lines) {
                open.find(line)?.let {
                    pendingStart = it.groupValues[1].toLong()
                    pendingAt = it.groupValues[2].toLong()
                }
                close.find(line)?.let {
                    val end = it.groupValues[1].toLong()
                    val endAt = it.groupValues[2].toLong()
                    if (pendingStart >= 0L && end > pendingStart) {
                        found += VoipSegment(pendingStart, end, pendingAt, endAt)
                    }
                    pendingStart = -1L
                }
            }
        }
        found
    }.getOrDefault(emptyList())

    /** Kopiuje zakres bajtów do osobnego pliku — dalej wszystko idzie zwykłą ścieżką importu. */
    private fun copyRange(source: File, target: File, startByte: Long, endByte: Long): Boolean =
        runCatching {
            val length = endByte - startByte
            if (length <= 0L) return false
            source.inputStream().use { input ->
                var skipped = 0L
                while (skipped < startByte) {
                    val step = input.skip(startByte - skipped)
                    if (step <= 0L) return false
                    skipped += step
                }
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var left = length
                    while (left > 0L) {
                        val read = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        left -= read
                    }
                }
            }
            target.length() > 0L
        }.getOrDefault(false)

    /** Każda rozmowa z osobna: własny wpis, własny czas i własna długość. */
    private suspend fun importSegments(
        context: Context,
        dir: File,
        pcm: File,
        segments: List<VoipSegment>,
        sidecar: JSONObject?,
        captureSource: Int?,
        isVoip: Boolean
    ): SessionResult {
        var imported = 0
        var failedParts = 0
        var lastId: String? = null
        val db = ServiceLocator.db
        Log.i("Szuflada", "CALL split: rozmów w sesji " + dir.name + " = " + segments.size)
        segments.forEachIndexed { index, segment ->
            val meetingId = meetingIdFor(dir.name) + "-s" + (index + 1)
            // Wpis już jest: sesję zostawiamy na dysku, gdy inna część się nie udała, więc
            // ponowny import nie może tworzyć duplikatów.
            if (db.meetingDao().byId(meetingId) != null) {
                Log.i("Szuflada", "CALL split czesc " + (index + 1) + ": już wciągnięta")
                imported++
                lastId = meetingId
                return@forEachIndexed
            }
            val part = File(dir, "part_" + (index + 1) + ".pcm")
            // Znaczniki w logu liczą bajty PCM; plik WAV ma 44 bajty nagłówka RIFF na początku,
            // więc granice trzeba przesunąć, inaczej każde cięcie wypada o 22 próbki wcześniej.
            val shift = if (pcm.name.endsWith(".wav", ignoreCase = true)) 44L else 0L
            val from = segment.startByte + shift
            val to = segment.endByte + shift
            val copied = copyRange(pcm, part, from, to)
            Log.i("Szuflada", "CALL split czesc " + (index + 1) + ": bajty " + from + ".."
                + to + " kopiowanie=" + copied + " plik=" + part.length())
            if (copied) {
                val ok = importOneCall(
                    context, dir, meetingId, part, segment.startAt, sidecar, captureSource, isVoip
                )
                Log.i("Szuflada", "CALL split czesc " + (index + 1) + ": zapis=" + ok)
                if (ok) {
                    imported++
                    lastId = meetingId
                } else {
                    failedParts++
                }
            } else {
                failedParts++
            }
            part.delete()
        }
        if (imported == 0) return SessionResult.Failed("nie udało się zapisać żadnej rozmowy z sesji")
        if (failedParts > 0) {
            // Nie kasujemy sesji: audio nieudanej części zostaje na dysku, a ponowny import
            // pominie części, które już są (13.12, przegląd).
            Log.w("Szuflada", "CALL split: " + failedParts + " z " + segments.size
                + " części nie zapisano — sesja zostaje na dysku")
            return SessionResult.Imported(lastId ?: meetingIdFor(dir.name))
        }
        dir.deleteRecursively()
        return SessionResult.Imported(lastId ?: meetingIdFor(dir.name))
    }

    /** Wspólny ogon importu: transkodowanie, muxowanie i wpis w bazie dla jednego pliku audio. */
    private suspend fun importOneCall(
        context: Context,
        dir: File,
        meetingId: String,
        audio: File,
        startedAtUtcMs: Long,
        sidecar: JSONObject?,
        captureSource: Int?,
        isVoip: Boolean
    ): Boolean = runCatching {
        val sampleRate = sidecar?.optInt("sampleRate", 0)?.takeIf { it > 0 } ?: 48_000
        val channels = sidecar?.optInt("channels", 0)?.takeIf { it > 0 } ?: 1
        // WAV ma 44-bajtowy nagłówek RIFF. Bez jego pominięcia „szczyt" wychodzi 0x4952 („RI"),
        // więc cisza nigdy nie była ciszą i stan „Nie nagrano" był nieosiągalny (13.12, przegląd).
        val header = if (audio.name.endsWith(".wav", ignoreCase = true)) 44L else 0L
        val peak = CallTranscoder.pcmPeak(audio, header)
        val bytesPerSecond = sampleRate.toLong() * channels * 2L
        // Koniec rozmowy zna demon: `CALL SEG_CLOSE bytes=` wskazuje ostatni bajt rozmowy, a za nim
        // zostaje kilkanaście sekund ciszy do auto-stopu. Cięcie po „ostatnim głośnym miejscu"
        // ucinało ciche fragmenty (13.12: rozmowa 50 s, wpis 34 s), więc używamy granicy z logu.
        val segmentEnd = lastCallSegmentEnd(File(dir, "daemon.log"))
        val audioBytes = (audio.length() - header).coerceAtLeast(0L)
        val cut = if (segmentEnd > 0L && bytesPerSecond > 0L) {
            minOf(audioBytes, segmentEnd + 500L * bytesPerSecond / 1000L)
        } else {
            audioBytes
        }
        val durationMs = if (bytesPerSecond > 0L) cut * 1000L / bytesPerSecond else 0L
        if (durationMs < 800L) return false
        val journal = File(dir, "frames_" + meetingId + ".adts")
        val transcoded = CallTranscoder.pcmToAdtsJournal(
            audio, journal, sampleRate, channels,
            maxBytes = cut
        )
        if (!transcoded.ok) {
            journal.delete()
            return false
        }
        val meta = RecordingMeta(
            meetingId = meetingId,
            sampleRate = sampleRate,
            channels = channels,
            bitRate = 64_000,
            mime = "audio/mp4a-latm",
            aacProfile = 2,
            startedAtUtcMs = startedAtUtcMs,
            zoneId = ZoneId.systemDefault().id,
            frameCount = transcoded.frameCount,
            durationMs = durationMs,
            csd0 = null,
            accountId = ServiceLocator.settings.accountId,
            rootFolderId = ServiceLocator.settings.rootFolderId,
            completed = true
        )
        val muxed = RecordingMuxer.mux(context, meetingId, meta, journal)
        journal.delete()
        if (!muxed.ok) return false
        persist(
            context, meetingId, meta, muxed.path, muxed.sizeBytes, muxed.durationMs, peak <= 0,
            captureSource, isVoip = isVoip
        )
    }.getOrDefault(false)

    internal fun readCaptureSource(log: File): Int? = runCatching {
        if (!log.isFile) return null
        Regex("""SOURCE (\d+)""").find(log.readText())?.groupValues?.get(1)?.toIntOrNull()
    }.getOrNull()

    private fun readSidecar(file: File): JSONObject? = runCatching {
        if (!file.isFile) null else JSONObject(file.readText(Charsets.UTF_8))
    }.getOrNull()

    /** Czas startu: z `call.json`, a gdy go brak — z nazwy sesji `yyyyMMdd_HHmmss`. */
    internal fun startedAtOf(sessionName: String, sidecarStartedAt: Long): Long {
        if (sidecarStartedAt > 0L) return sidecarStartedAt
        val match = Regex("(\\d{8})_(\\d{6})").find(sessionName) ?: return 0L
        val date = match.groupValues[1]
        val time = match.groupValues[2]
        val parsed = runCatching {
            java.time.LocalDateTime.of(
                date.substring(0, 4).toInt(),
                date.substring(4, 6).toInt(),
                date.substring(6, 8).toInt(),
                time.substring(0, 2).toInt(),
                time.substring(2, 4).toInt(),
                time.substring(4, 6).toInt()
            ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
        return parsed ?: 0L
    }
}
