package pl.teczar.szuflada.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pl.teczar.szuflada.data.MeetingRepository
import pl.teczar.szuflada.data.MeetingRow
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.text.TextNormalizer

enum class SearchMode { CONTENT, TOPIC }

data class Filters(
    val query: String = "",
    val mode: SearchMode = SearchMode.CONTENT,
    val from: String? = null,
    val to: String? = null
) {
    val hasDate: Boolean get() = from != null || to != null
    val active: Boolean get() = query.isNotBlank() || hasDate
}

/** Cel zmiany nazwy: spotkanie i jego obecny temat (do wypełnienia pola). */
data class RenameTarget(val meetingId: String, val current: String)

data class ContentHit(val meetingId: String, val ordinal: Int, val text: String, val timeMs: Long?)

data class LibraryUiState(
    val rows: List<MeetingRow> = emptyList(),
    val filters: Filters = Filters(),
    val hits: List<ContentHit> = emptyList(),
    val loading: Boolean = true
)

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = MeetingRepository(ServiceLocator.db, ServiceLocator.settings)
    private val filters = MutableStateFlow(Filters())

    private val _actions = MutableStateFlow<RenameTarget?>(null)
    /** Karta z otwartym menu akcji (długie przytrzymanie). */
    val actions: StateFlow<RenameTarget?> = _actions

    private val _deleteConfirm = MutableStateFlow<RenameTarget?>(null)
    /** Otwarte potwierdzenie usunięcia. */
    val deleteConfirm: StateFlow<RenameTarget?> = _deleteConfirm

    private val _message = MutableStateFlow<String?>(null)
    /** Komunikat po usunięciu — pokazywany nad listą. */
    val message: StateFlow<String?> = _message

    fun openActions(meetingId: String, topic: String?) {
        _actions.value = RenameTarget(meetingId, topic.orEmpty())
    }

    fun closeActions() { _actions.value = null }

    fun askDelete(target: RenameTarget) {
        _actions.value = null
        _deleteConfirm.value = target
    }

    fun cancelDelete() { _deleteConfirm.value = null }

    fun clearMessage() { _message.value = null }

    fun delete(meetingId: String, alsoDrive: Boolean) {
        _deleteConfirm.value = null
        viewModelScope.launch {
            val result = runCatching { ServiceLocator.drive.deleteMeeting(meetingId, alsoDrive) }
                .getOrElse { it.message ?: "Nie udało się usunąć spotkania." }
            _message.value = result
        }
    }

    private val _rename = MutableStateFlow<RenameTarget?>(null)
    /** Otwarte okno zmiany nazwy; `null` gdy zamknięte. */
    val rename: StateFlow<RenameTarget?> = _rename

    fun openRename(meetingId: String, topic: String?) {
        _rename.value = RenameTarget(meetingId, topic.orEmpty())
    }

    fun closeRename() { _rename.value = null }

    /**
     * Zmiana nazwy wszędzie: temat w bazie, `baseName`, nazwy plików lokalnych i na Dysku.
     * Operacja idzie przez kolejkę, więc działa też bez sieci — dogra się później.
     */
    fun applyRename(meetingId: String, newTopic: String) {
        _rename.value = null
        viewModelScope.launch {
            runCatching {
                MeetingRepository(ServiceLocator.db, ServiceLocator.settings)
                    .updateTopicAndRebuild(meetingId, newTopic.trim().ifBlank { null })
                ServiceLocator.drive.applyTopic(meetingId)
                ServiceLocator.indexer.rebuildSummary(meetingId)
            }
        }
    }
    private val hits = MutableStateFlow<List<ContentHit>>(emptyList())

    // Eagerly, nie WhileSubscribed: przy WhileSubscribed strumień bazy milknie po 5 s bez
    // subskrybenta (aplikacja idzie w tło, gdy dzwoni telefon), a po powrocie lista zostawała
    // ze starym stanem — wpis z wciągniętej rozmowy był w bazie, ale nie na liście (#22).
    val state: StateFlow<LibraryUiState> = combine(
        repo.observeMeetings().debounce(60),
        filters,
        hits
    ) { rows, f, h ->
        LibraryUiState(
            rows = applyFilters(rows, f),
            filters = f,
            hits = h,
            loading = false
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState())

    /** Komunikat spoza listy (np. po przypisaniu PDF-a) — ten sam baner co po usunięciu. */
    fun showMessage(text: String) {
        _message.value = text
    }

    private fun applyFilters(rows: List<MeetingRow>, f: Filters): List<MeetingRow> {
        var out = rows
        if (f.from != null) out = out.filter { it.meeting.localStartDate >= f.from }
        if (f.to != null) out = out.filter { it.meeting.localStartDate <= f.to }
        if (f.query.isNotBlank() && f.mode == SearchMode.TOPIC) {
            val q = TextNormalizer.searchForm(f.query)
            out = out.filter { TextNormalizer.searchForm(it.title).contains(q) }
        }
        if (f.query.isNotBlank() && f.mode == SearchMode.CONTENT) {
            val ids = hits.value.map { it.meetingId }.toSet()
            out = out.filter { it.meeting.id in ids }
        }
        return out
    }

    fun setQuery(q: String) {
        filters.value = filters.value.copy(query = q)
        refreshContentHits()
    }

    fun setMode(mode: SearchMode) {
        filters.value = filters.value.copy(mode = mode)
        refreshContentHits()
    }

    fun setDateRange(from: String?, to: String?) {
        filters.value = filters.value.copy(from = from, to = to)
        refreshContentHits()
    }

    fun clearFilters() {
        filters.value = Filters()
        hits.value = emptyList()
    }

    fun refreshContentHits() {
        val f = filters.value
        if (f.mode != SearchMode.CONTENT || f.query.isBlank()) {
            hits.value = emptyList()
            return
        }
        viewModelScope.launch {
            val segments = repo.searchContent(f.query, f.from, f.to)
            hits.value = segments.map { s ->
                ContentHit(s.meetingId, s.ordinal, s.rawText, s.startMs)
            }
        }
    }

    fun syncNow() {
        pl.teczar.szuflada.drive.DriveSyncScheduler.syncNow(getApplication())
    }

    /** Polska odmiana: 1 wpis, 2–4 wpisy, 5+ wpisów. */
    private fun plural(n: Int, one: String, few: String, many: String): String {
        val rest = n % 100
        val last = n % 10
        return when {
            n == 1 -> one
            last in 2..4 && rest !in 12..14 -> few
            else -> many
        }
    }

    private val _syncing = MutableStateFlow(false)
    /** Trwa odświeżanie biblioteki — pasek postępu przy ikonie i wskazówka pull-to-refresh. */
    val syncing: StateFlow<Boolean> = _syncing

    /**
     * Odświeżenie z widocznym skutkiem. Wcześniej przycisk tylko zlecał pracę w tle
     * i użytkownik nie miał żadnego sygnału, że cokolwiek się dzieje.
     */
    fun refreshLibrary() {
        if (_syncing.value) {
            // Cisza przy ponownym kliknięciu wyglądała jak zepsuty przycisk.
            _message.value = "Odświeżanie już trwa…"
            return
        }
        viewModelScope.launch {
            _syncing.value = true
            val message = try {
                val report = ServiceLocator.drive.importFromDrive()
                // Import sam nie odświeża dokumentów stanu. Nazwa wzięta z pliku na Dysku
                // (import.renamed) trafiała do tematu, ale baza scalania zostawała stara —
                // następna miejscowa zmiana tematu wyglądała jak „oboje zmienili” i kończyła
                // się konfliktem. Pull po imporcie domyka bazę do stanu z Dysku.
                val pulled = runCatching { ServiceLocator.drive.pullState() }
                    .onFailure { pl.teczar.szuflada.rec.RecLog.event("state.pull.fail " + (it.message ?: "-")) }
                    .getOrNull()
                val conflicts = pulled?.conflicts ?: 0
                when {
                    conflicts > 0 ->
                        "Odświeżono. $conflicts " +
                            "${plural(conflicts, "spotkanie ma", "spotkania mają", "spotkań ma")}" +
                            " konflikt do rozstrzygnięcia."
                    // Ukryte/odkryte wpisy to realna zmiana — „Biblioteka jest aktualna”
                    // przy znikających spotkaniach było mylące.
                    report.hidden > 0 && report.imported == 0 ->
                        "Zaktualizowano: ${report.hidden} ${plural(report.hidden, "wpis", "wpisy", "wpisów")} bez kopii na Dysku."
                    report.imported > 0 -> "Odświeżono: ${report.imported} nowych spotkań."
                    report.skipped > 0 && report.message == null -> "Biblioteka jest aktualna."
                    else -> report.message ?: "Biblioteka jest aktualna."
                }
            } catch (e: Exception) {
                e.message ?: "Nie udało się odświeżyć biblioteki."
            } finally {
                _syncing.value = false
            }
            _message.value = message
        }
    }
}
