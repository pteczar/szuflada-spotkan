package pl.teczar.szuflada.ui.meeting

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingFileHistoryEntity
import pl.teczar.szuflada.rec.RecLog
import pl.teczar.szuflada.data.MeetingDetail
import pl.teczar.szuflada.data.MeetingRepository
import pl.teczar.szuflada.data.PlaybackEntity
import pl.teczar.szuflada.data.SegmentEntity
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.TopicMode
import pl.teczar.szuflada.text.ParsedSegment
import pl.teczar.szuflada.text.Quote
import pl.teczar.szuflada.text.QuoteSelector
import pl.teczar.szuflada.text.SummaryParagraph
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class MeetingUiState(
    val detail: MeetingDetail? = null,
    val quotes: List<Quote> = emptyList(),
    /** A12: akapit streszczenia; pusty, gdy nie ma transkryptu albo nie ma z czego go złożyć. */
    val summary: String = "",
    val playing: Boolean = false,
    /** Pierwsze dane z Dysku jeszcze lecą — karta pokazuje „Ładuję z Dysku…”. */
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val source: String = "",
    val message: String? = null,
    val busy: Boolean = false,
    val topicDialog: Boolean = false,
    val conflict: PlaybackEntity? = null,
    val pdfSuggestion: PdfSuggestionUi? = null,
    val pdfUnavailable: String? = null,
    val picker: String? = null,
    val pickerFiles: List<pl.teczar.szuflada.drive.DriveFile> = emptyList(),
    /** Więcej niż jedno nagranie tego spotkania na Dysku — decyzja należy do użytkownika. */
    val audioCopies: List<pl.teczar.szuflada.data.AudioCopies.Copy> = emptyList(),
    /** Nowy plik w folderze dnia dla roli zajętej innym, wciąż istniejącym plikiem. */
    val fileCandidates: List<pl.teczar.szuflada.data.FileCandidates.Candidate> = emptyList(),
    /** Temat nadpisany stanem z innego urządzenia — z możliwością cofnięcia. */
    val topicNotice: pl.teczar.szuflada.data.TopicNotices.Notice? = null,
    /** Sesja Google wygasła — wysyłka wymaga ponownego połączenia, nie „Ponów”. */
    val authExpired: Boolean = false
) {
    val meeting get() = detail?.meeting
}

data class PdfSuggestionUi(
    val pdfName: String,
    val currentTopic: String?,
    val proposedTopic: String,
    val pdfFileId: String
)

class MeetingViewModel(app: Application, private val meetingId: String) : AndroidViewModel(app) {

    private val repo = MeetingRepository(ServiceLocator.db, ServiceLocator.settings)
    private val transient = MutableStateFlow(Transient())
    private val authExpired = MutableStateFlow(false)
    /** Podbicie wymusza ponowne odczytanie komunikatu o nadpisanej nazwie. */
    private val noticeTick = MutableStateFlow(0)

    /** Ostatnio policzony akapit A12; klucz to dokładnie ta sama lista segmentów. */
    private var summaryCache: Pair<List<SegmentEntity>, String>? = null

    private data class Transient(
        val playing: Boolean = false,
        /** Pierwsze sekundy z Dysku: pokazujemy „Ładuję…”, zamiast zamrożonego 00:00. */
        val buffering: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val source: String = "",
        val message: String? = null,
        val busy: Boolean = false,
        val topicDialog: Boolean = false,
        val conflict: PlaybackEntity? = null,
        val pdfSuggestion: PdfSuggestionUi? = null,
        val pdfUnavailable: String? = null,
        val picker: String? = null,
        val pickerFiles: List<pl.teczar.szuflada.drive.DriveFile> = emptyList()
    )

    val state: StateFlow<MeetingUiState> = combine(
        repo.observeDetail(meetingId),
        transient,
        authExpired,
        noticeTick
    ) { detail, t, expired, _ ->
        MeetingUiState(
            detail = detail,
            quotes = quotesOf(detail),
            summary = summaryOf(detail),
            playing = t.playing,
            buffering = t.buffering,
            positionMs = t.positionMs,
            durationMs = t.durationMs,
            source = t.source,
            message = t.message,
            busy = t.busy,
            topicDialog = t.topicDialog,
            conflict = t.conflict,
            pdfSuggestion = t.pdfSuggestion,
            pdfUnavailable = t.pdfUnavailable,
            picker = t.picker,
            pickerFiles = t.pickerFiles,
            // Komunikat wisi tylko wtedy, gdy w bazie faktycznie jest nazwa z Dysku,
            // a zapisana „poprzednia” różni się od niej. Inaczej pokazywałby „Było: <ta sama nazwa>”.
            topicNotice = pl.teczar.szuflada.data.TopicNotices.get(meetingId)?.let { notice ->
                // Zaległy wpis konfliktu jest mocniejszym dowodem niż rodzaj komunikatu:
                // spór zapisany wcześniej starszą wersją aplikacji miał kind=SEQ i baner znikał,
                // choć wybór nadal czeka. Podnosimy go do CONF na podstawie samego konfliktu.
                val pending = t.conflict?.conflictJson
                val upgraded = if (notice.kind != pl.teczar.szuflada.data.TopicNotices.KIND_CONF &&
                    pending != null && pending.contains("\"topic\"")
                ) {
                    val remote = runCatching {
                        org.json.JSONObject(pending).optJSONObject("topic")?.optString("remote")
                    }.getOrNull()
                    if (!remote.isNullOrBlank() && remote != detail?.meeting?.topic) {
                        pl.teczar.szuflada.data.TopicNotices.Notice(
                            previous = detail?.meeting?.topic.orEmpty(),
                            current = remote,
                            deviceId = notice.deviceId,
                            kind = pl.teczar.szuflada.data.TopicNotices.KIND_CONF
                        )
                    } else notice
                } else notice
                upgraded.takeIf { notice2 ->
                    val shown = detail?.meeting?.topic
                    if (notice2.kind == pl.teczar.szuflada.data.TopicNotices.KIND_CONF) {
                    // Spór: liczy się to, że nazwa na Dysku różni się od tej, którą widzisz.
                    notice.current.isNotBlank() && notice.current != shown
                } else {
                    // Zmiana z drugiego urządzenia: jest co cofać, gdy poprzednia nazwa zniknęła.
                    notice2.previous.isNotBlank() && notice2.previous != shown
                    }
                }
            },
            audioCopies = pl.teczar.szuflada.data.AudioCopies.get(meetingId),
            fileCandidates = pl.teczar.szuflada.data.FileCandidates.get(meetingId),
            authExpired = expired
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MeetingUiState())

    init {
        viewModelScope.launch {
            ServiceLocator.drive.authState.collect { auth ->
                // Każdy stan inny niż Connected/Connecting oznacza, że wysyłka nie ma szans:
                // karta musi powiedzieć „połącz ponownie", a nie proponować kolejną próbę.
                authExpired.value = auth is pl.teczar.szuflada.drive.AuthState.NeedsReconnect ||
                    auth is pl.teczar.szuflada.drive.AuthState.Disconnected
            }
        }
        viewModelScope.launch {
            repo.observeDetail(meetingId).collect { detail ->
                maybeLoadPlayer(detail)
                maybeSuggestPdfTopic(detail)
                maybeShowPlaybackConflict(detail?.playback)
            }
        }
    }

    /**
     * F10: gdy w folderze spotkania pojawi się PDF, proponujemy jego nazwę jako temat.
     * Pytanie nie wraca po decyzji użytkownika (zapamiętanej per PDF i spotkanie).
     */
    private suspend fun maybeSuggestPdfTopic(detail: MeetingDetail?) {
        val pdf = detail?.file(FileRole.PDF) ?: return
        if (pdf.absent) return
        val pdfId = pdf.driveFileId ?: return
        val decided = ServiceLocator.db.pdfSuggestionDao().get(meetingId, pdfId)
        if (decided != null) return
        val proposed = topicFromPdfName(pdf.displayName) ?: return
        if (proposed.isBlank()) return
        if (proposed.equals(detail.meeting.topic?.trim(), ignoreCase = true)) return
        if (transient.value.pdfSuggestion?.pdfFileId == pdfId) return
        transient.value = transient.value.copy(
            pdfSuggestion = PdfSuggestionUi(
                pdfName = pdf.displayName ?: "notatka.pdf",
                currentTopic = detail.meeting.topic,
                proposedTopic = proposed,
                pdfFileId = pdfId
            )
        )
    }

    /**
     * F06: karta zawsze startuje od zapisanej pozycji (także po restarcie).
     * Odtwarzacz ładujemy raz na spotkanie; dalsze zmiany obsługuje tick().
     */
    /** Czy karta jest na ekranie. Ukryte karty nie mogą przeładowywać globalnego odtwarzacza. */
    private var visible = false

    /**
     * Każde odwiedzone spotkanie zostawia żywy ViewModel (klucz `meeting-<id>` w Activity).
     * Bez tej bramki dwa ukryte karty na zmianę ładowały jeden wspólny odtwarzacz —
     * efekt: nagranie startowało i po ~2 s wracało do zera.
     */
    fun onScreenVisible() {
        visible = true
        maybeLoadPlayer(state.value.detail)
        // Karta zawsze otwiera się na początku: play gra od zera, a ostatnie miejsce
        // podaje kapsułka „Wznów od …”. Bez tego powrót do karty zostawiał odtwarzacz
        // na starej pozycji i kapsułka znikała (wyglądało to jak zepsute zapamiętywanie).
        val pc = pl.teczar.szuflada.playback.PlaybackController
        if (pc.currentMeetingId() == meetingId && !pc.isPlaying()) {
            pc.seekTo(0)
            transient.value = transient.value.copy(positionMs = 0L)
        }
    }

    fun onScreenHidden() {
        visible = false
        if (pl.teczar.szuflada.playback.PlaybackController.currentMeetingId() == meetingId) {
            savePositionNow()
            pl.teczar.szuflada.playback.PlaybackController.pause()
        }
    }

    private fun maybeLoadPlayer(detail: MeetingDetail?) {
        if (!visible) return
        if (detail == null) return
        val audio = detail.file(FileRole.AUDIO) ?: return
        pl.teczar.szuflada.rec.RecLog.event(
            "player.src",
            "mid=$meetingId local=${audio.localPath} exists=${audio.localPath?.let { java.io.File(it).exists() }} " +
                "absent=${audio.absent} fid=${audio.driveFileId} origin=${audio.origin}"
        )
        if (pl.teczar.szuflada.playback.PlaybackController.currentMeetingId() == meetingId) return
        // Play zawsze gra od początku (życzenie właściciela), a ostatnie miejsce pamięta
        // kapsułka „Wznów od …”. Wcześniej karta startowała na zapisanej pozycji, przez co
        // „Wznów” i „play” robiły dokładnie to samo.
        val start = 0L
        // Ścieżka bywa nieaktualna: aplikacja zwalnia lokalną kopię po weryfikacji wysyłki.
        // Wcześniej odtwarzacz dostawał nieistniejący plik i za każdym wejściem zgłaszał błąd.
        val usableLocal = audio.localPath?.let { java.io.File(it) }?.takeIf { it.isFile && it.length() > 0 }?.absolutePath
        pl.teczar.szuflada.playback.PlaybackController.load(
            context = getApplication(),
            track = pl.teczar.szuflada.playback.PlaybackController.Track(
                meetingId = meetingId,
                localPath = usableLocal,
                driveFileId = audio.driveFileId,
                durationMs = detail.meeting.durationMs
            ),
            startMs = start
        )
        transient.value = transient.value.copy(
            positionMs = 0L,
            durationMs = detail.meeting.durationMs,
            source = if (usableLocal != null) "device" else "drive"
        )
    }

    /** F13: dwie niezależne pozycje offline pokazujemy jako wybór, nie zgadujemy. */
    private fun maybeShowPlaybackConflict(playback: PlaybackEntity?) {
        if (playback == null) return
        val json = playback.conflictJson ?: return
        if (transient.value.conflict != null) return
        val remote = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return
        val remotePos = remote.optLong("positionMs", -1L)
        if (remotePos < 0) return
        transient.value = transient.value.copy(
            conflict = playback.copy(remotePositionMs = remotePos)
        )
    }

    private fun topicFromPdfName(name: String?): String? {
        if (name.isNullOrBlank()) return null
        var base = name.substringBeforeLast('.', name)
        // Prefiks czasowy nadawany przez aplikację: 2026-12-04_10-00_10-45 — Temat
        val prefix = Regex("^\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}(_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2})?_\\d{2}-\\d{2}\\s*—\\s*")
        base = prefix.replace(base, "")
        // Prefiks eksportu BOOX Notes: 2026-12-04 10.00 Temat
        val boox = Regex("^\\d{4}-\\d{2}-\\d{2}[ _]\\d{2}[.:-]\\d{2}\\s*[-—]?\\s*")
        base = boox.replace(base, "")
        return base.trim().takeIf { it.isNotEmpty() }
    }

    private fun quotesOf(detail: MeetingDetail?): List<Quote> {
        val segments = detail?.segments.orEmpty()
        if (segments.isEmpty()) return emptyList()
        val parsed = segments.map {
            ParsedSegment(it.rawText, it.searchText, it.startMs, it.endMs)
        }
        return QuoteSelector.select(parsed, 5)
    }

    /**
     * A12: akapit streszczenia z tych samych segmentów, ale liczony osobno od cytatów.
     * Cache po liście segmentów — odtwarzanie odświeża pozycję kilka razy na sekundę,
     * a akapit nie może być liczony od nowa przy każdym ticku.
     */
    private fun summaryOf(detail: MeetingDetail?): String {
        val segments = detail?.segments.orEmpty()
        if (segments.isEmpty()) return ""
        summaryCache?.let { (cachedSegments, text) ->
            if (cachedSegments == segments) return text
        }
        val parsed = segments.map {
            ParsedSegment(it.rawText, it.searchText, it.startMs, it.endMs)
        }
        val text = SummaryParagraph.build(parsed)
        summaryCache = segments to text
        return text
    }

    fun openTopicDialog() { transient.value = transient.value.copy(topicDialog = true) }
    fun closeTopicDialog() { transient.value = transient.value.copy(topicDialog = false) }
    fun clearMessage() { transient.value = transient.value.copy(message = null) }

    /** Przywraca nazwę, która została nadpisana przez drugie urządzenie. */
    fun revertTopicNotice() {
        val notice = pl.teczar.szuflada.data.TopicNotices.get(meetingId) ?: return
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                repo.updateTopicAndRebuild(meetingId, notice.previous)
                ServiceLocator.drive.applyTopic(meetingId)
                ServiceLocator.indexer.rebuildSummary(meetingId)
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            pl.teczar.szuflada.data.TopicNotices.clear(meetingId)
            noticeTick.value = noticeTick.value + 1
            transient.value = transient.value.copy(
                busy = false,
                message = "Przywrócono nazwę: " + notice.previous
            )
        }
    }

    /** „Zostaw obie”: chowamy pytanie o duplikat dla tego zestawu kopii. */
    fun keepAudioCopies() {
        val copies = pl.teczar.szuflada.data.AudioCopies.get(meetingId)
        pl.teczar.szuflada.data.AudioCopies.dismiss(meetingId, copies)
        noticeTick.value = noticeTick.value + 1
    }

    /** „Podmień”: rola przechodzi na plik z folderu dnia; stary plik zostaje na Dysku. */
    fun replaceFileFromCandidate(candidate: pl.teczar.szuflada.data.FileCandidates.Candidate) {
        if (transient.value.busy) return
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                val swapped = ServiceLocator.drive.replaceRoleWithFile(meetingId, candidate.role, candidate.fileId)
                if (swapped) {
                    pl.teczar.szuflada.data.FileCandidates.remove(meetingId, candidate.role)
                    if (candidate.role == FileRole.TXT.name) {
                        ServiceLocator.indexer.index(meetingId, force = true)
                    }
                }
                transient.value = transient.value.copy(
                    message = if (swapped) {
                        "Podmieniono plik na: " + candidate.name
                    } else {
                        transient.value.message ?: "Nie udało się podmienić pliku."
                    }
                )
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
            noticeTick.value = noticeTick.value + 1
        }
    }

    /** „Użyj tego pliku” z historii ról (#23 etap 2): rola wraca do wcześniejszego pliku. */
    fun useHistoryFile(entry: MeetingFileHistoryEntity) {
        if (transient.value.busy) return
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                val swapped = ServiceLocator.drive.useHistoryFile(meetingId, entry.id)
                if (swapped && entry.role == FileRole.TXT.name) {
                    ServiceLocator.indexer.index(meetingId, force = true)
                }
                transient.value = transient.value.copy(
                    message = if (swapped) {
                        "Przywrócono plik: " + (entry.name ?: entry.driveFileId.take(8))
                    } else {
                        transient.value.message ?: "Nie udało się przywrócić pliku z historii."
                    }
                )
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
            noticeTick.value = noticeTick.value + 1
        }
    }

    /** „Usuń” wpis historii: lokalny spis tylko — plik na Dysku zostaje nietknięty. */
    fun removeHistoryEntry(entry: MeetingFileHistoryEntity) {
        viewModelScope.launch {
            runCatching { ServiceLocator.db.fileHistoryDao().delete(entry.id) }
            noticeTick.value = noticeTick.value + 1
        }
    }

    /** „Zostaw”: ten zestaw kandydatów nie wraca z pytaniem. */
    fun dismissFileCandidates() {
        val candidates = pl.teczar.szuflada.data.FileCandidates.get(meetingId)
        pl.teczar.szuflada.data.FileCandidates.dismiss(meetingId, candidates)
        noticeTick.value = noticeTick.value + 1
    }

    /** „Do kosza”: przenosi wskazaną kopię do kosza na Dysku — tylko na wyraźne kliknięcie. */
    fun discardAudioCopy(fileId: String) {
        viewModelScope.launch {
            val done = runCatching { ServiceLocator.drive.trashAudioCopy(meetingId, fileId) }
                .onFailure { transient.value = transient.value.copy(message = it.message) }
                .isSuccess
            if (done) {
                transient.value = transient.value.copy(message = "Kopia przeniesiona do kosza na Dysku.")
            }
            noticeTick.value = noticeTick.value + 1
        }
    }

    /** Konflikt nazwy: bierzemy wersję z drugiego urządzenia. */
    fun useTheirTopic() {
        val notice = pl.teczar.szuflada.data.TopicNotices.get(meetingId) ?: return
        viewModelScope.launch {
            val done = runCatching { ServiceLocator.drive.resolveStateConflict(meetingId, useLocal = false) }
                .onFailure { transient.value = transient.value.copy(message = it.message) }
                .getOrDefault(false)
            if (done) {
                pl.teczar.szuflada.data.TopicNotices.clear(meetingId)
                transient.value = transient.value.copy(message = "Wczytano nazwę z Dysku: " + notice.current)
            } else {
                transient.value = transient.value.copy(
                    message = "Nie udało się wczytać nazwy z Dysku. Odśwież i spróbuj ponownie."
                )
            }
            noticeTick.value = noticeTick.value + 1
        }
    }

    /** Konflikt nazwy: zostawiamy miejscową i publikujemy ją jako nową zmianę. */
    fun keepMyTopic() {
        val notice = pl.teczar.szuflada.data.TopicNotices.get(meetingId) ?: return
        viewModelScope.launch {
            val done = runCatching {
                val ok = ServiceLocator.drive.resolveStateConflict(meetingId, useLocal = true)
                if (ok) ServiceLocator.drive.applyTopic(meetingId)
                ok
            }.onFailure { transient.value = transient.value.copy(message = it.message) }.getOrDefault(false)
            if (done) {
                pl.teczar.szuflada.data.TopicNotices.clear(meetingId)
                transient.value = transient.value.copy(message = "Zostaje nazwa: " + notice.previous)
            } else {
                transient.value = transient.value.copy(
                    message = "Nie udało się zapisać wyboru. Odśwież i spróbuj ponownie."
                )
            }
            noticeTick.value = noticeTick.value + 1
        }
    }

    fun dismissTopicNotice() {
        pl.teczar.szuflada.data.TopicNotices.clear(meetingId)
        noticeTick.value = noticeTick.value + 1
    }

    fun saveTopic(topic: String?) {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true, topicDialog = false)
            runCatching {
                repo.updateTopicAndRebuild(meetingId, topic)
                // Nazwy na Dysku i treść podsumowania idą za tematem (F04, F11).
                ServiceLocator.drive.applyTopic(meetingId)
                ServiceLocator.indexer.rebuildSummary(meetingId)
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
        }
    }

    fun togglePlayback() {
        val player = pl.teczar.szuflada.playback.PlaybackController
        // Jeśli odtwarzacz nie stoi na tym spotkaniu (albo nie ma go wcale), najpierw go wczytaj —
        // „play” na pustym odtwarzaczu nic nie robił i wyglądało to jak zepsute odtwarzanie z Dysku.
        if (player.currentMeetingId() != meetingId) {
            pl.teczar.szuflada.rec.RecLog.event("player.play.reload", "mid=$meetingId")
            maybeLoadPlayer(state.value.detail)
        }
        if (player.isIdle()) {
            // Odtwarzacz nie ma wczytanego utworu (np. po zwolnieniu kopii lokalnej) —
            // bez tego „play” było martwym kliknięciem, a wyglądało jak brak dźwięku z Dysku.
            pl.teczar.szuflada.rec.RecLog.event("player.play.idle", "mid=$meetingId")
            player.forgetTrack()
            maybeLoadPlayer(state.value.detail)
        }
        if (player.isPlaying()) {
            player.pause()
            savePositionNow()
            transient.value = transient.value.copy(playing = false, positionMs = player.positionMs())
        } else {
            // Nagranie odsłuchane do końca: samo „play” nic nie robiło (pozycja stała na
            // ostatniej sekundzie). Zaczynamy od początku.
            val duration = effectiveDurationMs()
            if (duration > 0 && player.positionMs() >= duration - 400) {
                player.seekTo(0)
                transient.value = transient.value.copy(positionMs = 0)
            }
            player.play()
            transient.value = transient.value.copy(playing = true)
        }
    }

    fun seekTo(ms: Long) {
        val player = pl.teczar.szuflada.playback.PlaybackController
        // Pozycja nigdy nie może wyjść za długość: wcześniej „+15 s” w krótkim nagraniu
        // ustawiało 1:15 przy 0:12 i taka wartość szła do odtwarzacza oraz do zapisu postępu.
        val duration = effectiveDurationMs()
        val target = when {
            duration > 0 -> ms.coerceIn(0, duration)
            else -> ms.coerceAtLeast(0)
        }
        player.seekTo(target)
        transient.value = transient.value.copy(positionMs = target)
        savePositionSoon()
    }

    /** Skok o krok („−15 s / +15 s”) z informacją, gdy nie ma już gdzie skoczyć. */
    fun seekBy(stepMs: Long, durationHintMs: Long = 0) {
        val duration = maxOf(effectiveDurationMs(), durationHintMs)
        val position = transient.value.positionMs
        val result = if (stepMs >= 0) {
            pl.teczar.szuflada.playback.SeekRules.forward(position, duration, stepMs)
        } else {
            pl.teczar.szuflada.playback.SeekRules.backward(position, duration, -stepMs)
        }
        when (result) {
            is pl.teczar.szuflada.playback.SeekRules.Result.Move -> seekTo(result.toMs)
            is pl.teczar.szuflada.playback.SeekRules.Result.AtEnd -> {
                // Nie ruszamy odtwarzacza: pozycja na końcu kończy strumień i resetuje odtwarzacz.
                transient.value = transient.value.copy(
                    message = "To już koniec nagrania (" +
                        pl.teczar.szuflada.text.DisplayFormats.duration(result.durationMs) +
                        ") — dalej nie ma czego odtwarzać."
                )
            }
            pl.teczar.szuflada.playback.SeekRules.Result.AtStart -> {
                transient.value = transient.value.copy(
                    message = "To początek nagrania — wcześniej nic nie ma."
                )
            }
            pl.teczar.szuflada.playback.SeekRules.Result.UnknownDuration -> {
                transient.value = transient.value.copy(
                    message = "Nie znam jeszcze długości nagrania. Poczekaj, aż się wczyta."
                )
            }
        }
    }

    /** Długość z odtwarzacza, a gdy go nie ma — z wpisu spotkania. */
    private fun effectiveDurationMs(): Long {
        // Bierzemy większą z dwóch wartości: odtwarzacz bywa o włos krótszy niż zmierzony czas
        // nagrania (11,99 s → 11 s), a wtedy komunikat „koniec (0:11)” kłóciłby się z „/ 0:12”.
        val fromPlayer = pl.teczar.szuflada.playback.PlaybackController.durationMs()
        val fromState = transient.value.durationMs
        return maxOf(fromPlayer, fromState)
    }

    /** Cichy zapis w trakcie odsłuchu — bez zleceń sieciowych. */
    fun persistPosition() {
        viewModelScope.launch {
            val pos = pl.teczar.szuflada.playback.PlaybackController.positionMs()
            // Zero znaczy „nie zaczęto odsłuchu”, a nie „wróć na początek”. Zapis zera
            // przy samym otwarciu karty kasował postęp z drugiego urządzenia.
            if (pos > 0) repo.savePlayback(meetingId, pos)
        }
    }

    fun savePositionNow() {
        viewModelScope.launch {
            val pos = pl.teczar.szuflada.playback.PlaybackController.positionMs()
            if (pos > 0) {
                repo.savePlayback(meetingId, pos)
                // Postęp odsłuchu jedzie na Dysk, żeby drugie urządzenie wznowiło to samo miejsce.
                runCatching { ServiceLocator.drive.queue.enqueuePlaybackSync(meetingId) }
                pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(getApplication())
            }
        }
    }

    private fun savePositionSoon() {
        viewModelScope.launch {
            repo.savePlayback(meetingId, pl.teczar.szuflada.playback.PlaybackController.positionMs())
        }
    }

    fun tick() {
        val player = pl.teczar.szuflada.playback.PlaybackController
        // Sami zwalniamy plik lokalny po wysyłce, więc odtwarzacz bywa zostawiony na
        // nieistniejącej ścieżce (stan IDLE). Wtedy cicho przeładowujemy z Dysku.
        val currentAudio = state.value.detail?.file(FileRole.AUDIO)
        val localGone = currentAudio?.localPath?.let { !java.io.File(it).isFile } ?: (currentAudio?.driveFileId != null)
        if (player.currentMeetingId() == meetingId && player.isIdle() && player.sourceIsLocal() && localGone) {
            pl.teczar.szuflada.rec.RecLog.event("player.reload.drive", "mid=$meetingId")
            player.forgetTrack()
        }
        if (player.currentMeetingId() == meetingId) {
            val error = player.lastError
            val audio = state.value.detail?.file(FileRole.AUDIO)
            // Nie straszymy użytkownika brakiem kopii lokalnej, bo sami ją zwalniamy po
            // udanej wysyłce. Komunikat mówi, co się dzieje naprawdę: albo gramy z Dysku,
            // albo plik jest jeszcze w kolejce wysyłki.
            val explained = player.fallbackNotice ?: error?.let {
                if (audio?.driveFileId != null) {
                    "Gram z Dysku — kopia na urządzeniu została już zwolniona."
                } else {
                    "Nagranie jest jeszcze wysyłane na Dysk — odsłuch za chwilę."
                }
            }
            if (error != null && explained != null) player.clearError()
            transient.value = transient.value.copy(
                playing = player.isPlaying(),
                buffering = player.isBuffering(),
                positionMs = player.positionMs(),
                durationMs = player.durationMs(),
                message = transient.value.message ?: explained
            )
        }
    }

    /**
     * Usuwa wpis, którego nagranie zniknęło z Dysku. Tylko lokalnie — pliku i tak nie ma,
     * a tombstone blokuje ponowne wciągnięcie go przy odświeżeniu.
     */
    fun deleteEntry(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val message = runCatching {
                ServiceLocator.drive.deleteMeeting(meetingId, alsoDrive = false)
            }.getOrElse { it.message ?: "Nie udało się usunąć wpisu." }
            transient.value = transient.value.copy(message = message)
            onDeleted()
        }
    }

    /** Nagranie jest na urządzeniu, ale zniknęło z Dysku — wysyłamy je ponownie. */
    fun restoreAudioToDrive() {
        viewModelScope.launch {
            val message = runCatching {
                ServiceLocator.drive.reuploadMissingAudio(meetingId)
            }.getOrElse { it.message ?: "Nie udało się wysłać nagrania na Dysk." }
            transient.value = transient.value.copy(message = message)
        }
    }

    /** F05: ponowienie wysyłki bez tworzenia drugiego pliku (to samo ID). */
    fun retryUpload() {
        viewModelScope.launch {
            val audio = ServiceLocator.db.fileDao().one(meetingId, FileRole.AUDIO.name) ?: return@launch
            val path = audio.localPath
            if (path == null) {
                transient.value = transient.value.copy(
                    message = "Brak lokalnej kopii do ponowienia. Nagranie jest już na Dysku."
                )
                return@launch
            }
            runCatching {
                ServiceLocator.drive.queue.enqueueAudioUpload(meetingId, path)
                // Ręczne „Ponów wysyłkę” nie może czekać na backoff, który FAILED dostaje teraz od kolejki.
                ServiceLocator.drive.queue.retryPendingNow(meetingId)
                pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(getApplication())
                transient.value = transient.value.copy(message = "Wysyłka została zlecona ponownie.")
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
        }
    }

    /**
     * Po przypięciu lub usunięciu kopii trzeba przeładować źródło odtwarzacza: `maybeLoadPlayer`
     * ładuje raz na spotkanie, więc bez tego karta dalej grałaby ze strumienia z Dysku.
     */
    private fun reloadPlayerSource() {
        val detail = state.value.detail ?: return
        val wasPlaying = pl.teczar.szuflada.playback.PlaybackController.isPlaying()
        val position = pl.teczar.szuflada.playback.PlaybackController.positionMs()
        pl.teczar.szuflada.playback.PlaybackController.release()
        maybeLoadPlayer(detail)
        pl.teczar.szuflada.playback.PlaybackController.seekTo(position)
        if (wasPlaying) pl.teczar.szuflada.playback.PlaybackController.play()
    }

    fun pinAudio() {
        viewModelScope.launch {
            val ok = runCatching { ServiceLocator.drive.pin(meetingId) }
                .onFailure { transient.value = transient.value.copy(message = it.message) }
                .getOrDefault(false)
            // Repozytorium tłumaczy odmowę w `lastMessage` — bez tego przycisk milczy.
            RecLog.event(if (ok) "pin.ok" else "pin.fail", "id=$meetingId")
            if (ok) reloadPlayerSource()
            if (!ok) {
                // Nie nadpisuj komunikatu wyjątku pustką: repozytorium nie zawsze ustawia lastMessage.
                val info = ServiceLocator.drive.lastMessage.value
                transient.value = transient.value.copy(
                    message = info?.takeIf { it.isNotBlank() }
                        ?: transient.value.message
                        ?: "Nie udało się pobrać kopii. Spróbuj ponownie."
                )
            }
        }
    }

    fun unpinAudio() {
        viewModelScope.launch {
            val ok = runCatching { ServiceLocator.drive.unpin(meetingId) }
                .onFailure { transient.value = transient.value.copy(message = it.message) }
                .getOrDefault(false)
            RecLog.event(if (ok) "unpin.ok" else "unpin.fail", "id=$meetingId")
            if (ok) reloadPlayerSource()
            if (!ok) {
                // Nie nadpisuj komunikatu wyjątku pustką: repozytorium nie zawsze ustawia lastMessage.
                val info = ServiceLocator.drive.lastMessage.value
                transient.value = transient.value.copy(
                    message = info?.takeIf { it.isNotBlank() }
                        ?: transient.value.message
                        ?: "Nie udało się usunąć kopii. Spróbuj ponownie."
                )
            }
        }
    }

    /** F09: ręczne wskazanie pliku z Dysku (ostatnio otwierane TXT). */
    fun openTxtPicker() {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            val files = runCatching {
                ServiceLocator.drive.recentFiles(pl.teczar.szuflada.drive.DriveEntryKind.TXT, 20)
            }.getOrDefault(emptyList())
            transient.value = transient.value.copy(
                busy = false,
                picker = "TXT",
                pickerFiles = files,
                // Nie kasujemy powodu odmowy autołączenia (np. „są też podobne pliki”) —
                // inaczej picker wyskakuje bez wyjaśnienia.
                message = if (files.isEmpty()) {
                    "Brak plików TXT w ostatnio otwieranych na tym koncie."
                } else {
                    transient.value.message
                }
            )
        }
    }

    fun openPdfPicker() {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            val files = runCatching {
                ServiceLocator.drive.recentFiles(pl.teczar.szuflada.drive.DriveEntryKind.PDF, 20)
            }.getOrDefault(emptyList())
            transient.value = transient.value.copy(
                busy = false,
                picker = "PDF",
                pickerFiles = files,
                message = if (files.isEmpty()) "Brak plików PDF w ostatnio otwieranych na tym koncie." else null
            )
        }
    }

    fun closePicker() {
        transient.value = transient.value.copy(picker = null, pickerFiles = emptyList())
    }

    fun linkChosenFile(file: pl.teczar.szuflada.drive.DriveFile) {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true, picker = null)
            runCatching {
                val role = if (file.name.endsWith(".pdf", ignoreCase = true)) {
                    pl.teczar.szuflada.data.FileRole.PDF.name
                } else {
                    pl.teczar.szuflada.data.FileRole.TXT.name
                }
                ServiceLocator.drive.queue.enqueueLinkFile(meetingId, role, file.id, file.name)
                pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(getApplication())
                transient.value = transient.value.copy(message = "Plik ${file.name} zlecony do połączenia.")
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
        }
    }

    /**
     * A09: „Dodaj transkrypt” najpierw próbuje jednoznacznego autołączenia z folderu dnia
     * (jedna wolna para TXT dla tej nazwy bazowej). Picker otwieramy tylko wtedy, gdy takiej
     * pary nie ma — wtedy człowiek wybiera sam. Wcześniej przycisk zawsze otwierał picker,
     * więc plik leżący obok nagrania trzeba było szukać ręcznie.
     */
    fun addTxt() {
        if (transient.value.busy) return
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            val auto = runCatching { ServiceLocator.drive.autoLinkTxtResult(meetingId) }
                .getOrNull()
            val linked = auto?.linked == true
            transient.value = transient.value.copy(busy = false)
            if (linked) {
                var count = runCatching { ServiceLocator.indexer.index(meetingId, force = true) }.getOrDefault(0)
                if (count == 0) {
                    // Plik zapisany na Dysku tuż przed testem bywa jeszcze niewgrany do chmury:
                    // indekser czyta wersję z chmury i widzi pustkę. Jedna ponowna próba.
                    kotlinx.coroutines.delay(4000)
                    count = runCatching { ServiceLocator.indexer.index(meetingId, force = true) }.getOrDefault(0)
                }
                transient.value = transient.value.copy(
                    message = when {
                        count > 0 -> "Transkrypt dołączony z folderu spotkania. Cytaty gotowe."
                        count == 0 -> "Transkrypt jest pusty albo plik jeszcze się wgrywa na Dysk. Spróbuj odświeżyć za chwilę."
                        else -> "Transkrypt jest na Dysku, ale nie udało się go odczytać. Spróbuj po połączeniu z siecią."
                    }
                )
            } else {
                // Powód odmowy zostaje na ekranie — inaczej picker wyskakuje „znikąd”.
                auto?.message?.let { reason ->
                    transient.value = transient.value.copy(message = reason)
                }
                openTxtPicker()
            }
        }
    }

    fun linkTxt() {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                val linked = ServiceLocator.drive.autoLinkTxt(meetingId)
                if (linked) {
                    val count = ServiceLocator.indexer.index(meetingId, force = true)
                    val text = when {
                        count > 0 -> "Transkrypt dołączony. Cytaty gotowe."
                        count == 0 -> "Transkrypt nie zawiera tekstu."
                        else -> "Transkrypt jest na Dysku, ale nie udało się go odczytać. Spróbuj po połączeniu z siecią."
                    }
                    transient.value = transient.value.copy(message = text)
                } else {
                    transient.value = transient.value.copy(
                        message = "Nie znaleziono jednoznacznego pliku TXT w folderze dnia."
                    )
                }
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
        }
    }

    fun linkPdf() {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                val linked = ServiceLocator.drive.autoLinkPdf(meetingId)
                transient.value = transient.value.copy(
                    message = if (linked) "Notatka PDF dołączona." else "Nie znaleziono jednoznacznego PDF w folderze dnia."
                )
            }.onFailure { transient.value = transient.value.copy(message = it.message) }
            transient.value = transient.value.copy(busy = false)
        }
    }

    fun resolveConflict(useLocal: Boolean) {
        val conflict = transient.value.conflict ?: return
        viewModelScope.launch {
            val chosen = if (useLocal) conflict.positionMs else (conflict.remotePositionMs ?: 0L)
            repo.savePlayback(meetingId, chosen)
            pl.teczar.szuflada.playback.PlaybackController.seekTo(chosen)
            transient.value = transient.value.copy(conflict = null, positionMs = chosen)
        }
    }

    fun applyPdfTopic(usePdfName: Boolean, fromDialog: PdfSuggestionUi? = null) {
        // Dialog przekazuje swoją propozycję wprost. Wcześniej funkcja czytała tylko
        // stan przejściowy i przy rozjechaniu stanów kończyła się po cichu — temat się
        // nie zmieniał, a okno wracało.
        val suggestion = fromDialog ?: transient.value.pdfSuggestion ?: state.value.pdfSuggestion ?: return
        viewModelScope.launch {
            if (usePdfName) {
                runCatching {
                    repo.updateTopicAndRebuild(meetingId, suggestion.proposedTopic)
                    // To samo, co ręczna zmiana tematu: nazwy plików na Dysku muszą pójść za
                    // tematem, inaczej drugie urządzenie nigdy się o zmianie nie dowie.
                    ServiceLocator.drive.applyTopic(meetingId)
                    ServiceLocator.indexer.rebuildSummary(meetingId)
                }
                    .onFailure {
                        // Cichy wyjątek zostawiał okno i pusty temat — teraz użytkownik widzi powód.
                        transient.value = transient.value.copy(
                            message = "Nie udało się ustawić tematu z PDF: ${it.message}"
                        )
                    }
                ServiceLocator.db.pdfSuggestionDao().upsert(
                    pl.teczar.szuflada.data.PdfSuggestionEntity(
                        meetingId = meetingId,
                        pdfFileId = suggestion.pdfFileId,
                        proposedTopic = suggestion.proposedTopic,
                        decision = "USED",
                        decidedAt = System.currentTimeMillis()
                    )
                )
            } else {
                ServiceLocator.db.pdfSuggestionDao().upsert(
                    pl.teczar.szuflada.data.PdfSuggestionEntity(
                        meetingId = meetingId,
                        pdfFileId = suggestion.pdfFileId,
                        proposedTopic = suggestion.proposedTopic,
                        decision = "SKIPPED",
                        decidedAt = System.currentTimeMillis()
                    )
                )
            }
            transient.value = transient.value.copy(pdfSuggestion = null)
        }
    }

    fun dismissPdfSuggestion() { transient.value = transient.value.copy(pdfSuggestion = null) }

    suspend fun downloadPdf(): java.io.File? = ServiceLocator.drive.fetchPdfLocal(meetingId)

    fun dayLabel(): String {
        val m = state.value.meeting ?: return ""
        val zone = runCatching { ZoneId.of(m.zoneId) }.getOrDefault(ZoneId.systemDefault())
        val formatter = DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.forLanguageTag("pl"))
        return Instant.ofEpochMilli(m.startUtcMs).atZone(zone).toLocalDate().format(formatter)
    }

    fun hoursLabel(): String {
        val m = state.value.meeting ?: return ""
        val zone = runCatching { ZoneId.of(m.zoneId) }.getOrDefault(ZoneId.systemDefault())
        val f = DateTimeFormatter.ofPattern("HH:mm")
        return Instant.ofEpochMilli(m.startUtcMs).atZone(zone).format(f) + "–" +
            Instant.ofEpochMilli(m.endUtcMs).atZone(zone).format(f)
    }

    fun buildSummaryNow() {
        viewModelScope.launch {
            transient.value = transient.value.copy(busy = true)
            runCatching {
                val detail = repo.observeDetailOnce(meetingId) ?: return@runCatching
                val quotes = quotesOf(detail)
                val summary = pl.teczar.szuflada.text.SummaryBuilder.build(
                    topic = detail.meeting.topic,
                    dateLabel = dayLabel(),
                    hoursLabel = hoursLabel(),
                    durationMs = detail.meeting.durationMs,
                    quotes = quotes
                )
                ServiceLocator.drive.writeLocalSummary(meetingId, summary)
                // Ręczne „Odśwież podsumowanie” nie może czekać na backoff starego, nieudanego
                // zlecenia UPLOAD_SUMMARY — dedupe w kolejce zwraca je bez zmiany terminu.
                ServiceLocator.drive.queue.retryPendingNow(meetingId)
                pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(getApplication())
            }.onFailure { transient.value = transient.value.copy(message = "Nie udało się zapisać podsumowania: ${it.message}") }
            transient.value = transient.value.copy(busy = false)
        }
    }
}
