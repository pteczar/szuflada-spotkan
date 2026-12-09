package pl.teczar.szuflada.ui.share

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.teczar.szuflada.data.MeetingRepository
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.StagedTxt
import pl.teczar.szuflada.data.TxtAssignInbox
import pl.teczar.szuflada.data.TxtAssignOutcome
import pl.teczar.szuflada.data.TxtAssignProblem
import pl.teczar.szuflada.data.TxtAssignRules
import pl.teczar.szuflada.data.TxtAssignFlow
import pl.teczar.szuflada.data.TxtCandidate
import pl.teczar.szuflada.data.TxtFileInfo
import pl.teczar.szuflada.data.TxtMeetingTarget
import pl.teczar.szuflada.data.TxtNameMode
import pl.teczar.szuflada.data.TxtNameResult
import pl.teczar.szuflada.data.TxtPrepareResult
import pl.teczar.szuflada.data.TxtStager
import pl.teczar.szuflada.drive.DriveEntryKind
import pl.teczar.szuflada.drive.DriveFile
import pl.teczar.szuflada.rec.RecLog

data class AssignTxtUiState(
    val candidate: TxtCandidate? = null,
    val file: TxtFileInfo? = null,
    val staged: StagedTxt? = null,
    val preparing: Boolean = false,
    val pickerLoading: Boolean = false,
    val pickerFiles: List<DriveFile> = emptyList(),
    val pickerMessage: String? = null,
    val meetingsLoading: Boolean = true,
    val targets: List<TxtMeetingTarget> = emptyList(),
    val selectedId: String? = null,
    val mode: TxtNameMode = TxtNameMode.INHERIT,
    val customName: String = "",
    val problem: TxtAssignProblem? = null,
    val problemDetail: String? = null,
    val confirming: Boolean = false,
    /** Użytkownik potwierdził zamianę transkryptu w tym podejściu (także gdy lista była nieświeża). */
    val replaceConfirmed: Boolean = false,
    val assigning: Boolean = false,
    val message: String? = null,
    val done: String? = null
) {
    val selectedTarget: TxtMeetingTarget?
        get() = targets.firstOrNull { it.meetingId == selectedId }

    /** Wynik walidacji własnej nazwy — `null`, gdy tryb jej nie używa. */
    val customResult: TxtNameResult?
        get() {
            if (mode != TxtNameMode.CUSTOM) return null
            val target = selectedTarget ?: return null
            return TxtAssignRules.resolveName(TxtNameMode.CUSTOM, target, currentName, customName)
        }

    val currentName: String
        get() = file?.displayName.orEmpty()

    val previewName: String?
        get() {
            val target = selectedTarget ?: return null
            return TxtAssignRules.previewName(mode, target, currentName, customName)
        }

    val canConfirm: Boolean
        get() = problem == null &&
            !preparing &&
            candidate != null &&
            selectedTarget != null &&
            !assigning &&
            (mode != TxtNameMode.CUSTOM || customResult is TxtNameResult.Ok)

    val confirmLabel: String
        get() = when {
            assigning -> "Przypisywanie…"
            selectedTarget?.hasTxt == true -> "Zamień transkrypt"
            else -> "Przypisz do spotkania"
        }
}

/**
 * Ekran „Przypisz transkrypt” (A10).
 *
 * Plik może przyjść z „Udostępnij” albo z Dysku (wtedy lista ostatnich TXT-ów pozwala
 * go wskazać). Nazwa jest wybierana dopiero tutaj — żaden tryb nie działa po cichu.
 */
class AssignTxtViewModel(
    app: Application,
    private val preferredMeetingId: String? = null,
    fromShare: Boolean = false
) : AndroidViewModel(app) {

    private val repo = MeetingRepository(ServiceLocator.db, ServiceLocator.settings)
    // Tylko wejście z intencji czyta plik z „Udostępnij”. Wejście z biblioteki zawsze
    // pokazuje listę plików na Dysku, żeby nie wrócił tamten stary wybór.
    private val fromInbox: TxtCandidate? = if (fromShare) TxtAssignInbox.candidate.value else null
    private val _state = MutableStateFlow(AssignTxtUiState())
    val state: StateFlow<AssignTxtUiState> = _state.asStateFlow()

    init {
        collectMeetings()
        val candidate = fromInbox
        if (candidate != null) {
            setCandidate(candidate)
        } else {
            loadRecentTxt()
        }
    }

    private fun collectMeetings() {
        viewModelScope.launch {
            repo.observeMeetings().collect { rows ->
                val targets = TxtAssignRules.targets(rows)
                _state.update { current ->
                    current.copy(
                        targets = targets,
                        meetingsLoading = false,
                        selectedId = current.selectedId?.takeIf { id ->
                            targets.any { it.meetingId == id }
                        } ?: preferredMeetingId?.takeIf { id -> targets.any { it.meetingId == id } }
                    )
                }
            }
        }
    }

    /** Wejście bez pliku: pokazujemy ostatnie TXT-y z Dysku, żeby było co wskazać. */
    private fun loadRecentTxt() {
        _state.update { it.copy(pickerLoading = true, pickerMessage = null) }
        viewModelScope.launch {
            val files = runCatching {
                ServiceLocator.drive.recentFiles(DriveEntryKind.TXT, 30)
            }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    pickerLoading = false,
                    pickerFiles = files,
                    pickerMessage = if (files.isEmpty()) {
                        "Brak plików TXT w ostatnio otwieranych na tym koncie. " +
                            "Udostępnij transkrypt z innej aplikacji albo wrzuć go na Dysk."
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun choose(file: DriveFile) {
        if (!TxtAssignRules.isTxt(file.name, null)) {
            _state.update {
                it.copy(
                    problem = TxtAssignProblem.NOT_TXT,
                    problemDetail = file.name
                )
            }
            return
        }
        setCandidate(TxtCandidate.Drive(file.id, file.name, file.sizeBytes))
    }

    private fun setCandidate(candidate: TxtCandidate) {
        _state.update {
            it.copy(
                candidate = candidate,
                preparing = true,
                problem = null,
                problemDetail = null,
                message = null,
                replaceConfirmed = false
            )
        }
        viewModelScope.launch {
            when (val result = TxtAssignFlow.prepare(getApplication(), candidate)) {
                is TxtPrepareResult.Ready -> _state.update {
                    it.copy(
                        preparing = false,
                        file = result.info,
                        staged = result.staged,
                        problem = null
                    )
                }

                is TxtPrepareResult.Failed -> _state.update {
                    it.copy(
                        preparing = false,
                        problem = result.problem,
                        problemDetail = result.detail
                    )
                }
            }
        }
    }

    fun selectMeeting(meetingId: String) {
        _state.update {
            it.copy(selectedId = meetingId, message = null, replaceConfirmed = false)
        }
    }

    fun selectMode(mode: TxtNameMode) {
        _state.update { it.copy(mode = mode, message = null) }
    }

    fun setCustomName(value: String) {
        _state.update { it.copy(customName = value, message = null) }
    }

    fun askConfirm() {
        if (!_state.value.canConfirm) return
        _state.update { it.copy(confirming = true) }
    }

    fun dismissConfirm() {
        _state.update { it.copy(confirming = false, replaceConfirmed = false) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun confirm() {
        val current = _state.value
        if (current.assigning) return
        val target = current.selectedTarget ?: return
        val candidate = current.candidate ?: return
        _state.update { it.copy(confirming = false, assigning = true, message = null) }
        viewModelScope.launch {
            val outcome = TxtAssignFlow.assign(
                context = getApplication(),
                target = target,
                candidate = candidate,
                mode = current.mode,
                customName = current.customName,
                staged = current.staged,
                replaceConfirmed = target.hasTxt || current.replaceConfirmed
            )
            TxtAssignFlow.log(candidate, target, outcome)
            when (outcome) {
                is TxtAssignOutcome.Done -> {
                    // Transkrypt jest już wpisany w bazie — indeks od razu daje cytaty na karcie.
                    runCatching { ServiceLocator.indexer.index(target.meetingId, force = true) }
                    TxtStager.discard(current.staged)
                    TxtAssignInbox.clear()
                    _state.update {
                        it.copy(
                            assigning = false,
                            staged = null,
                            done = TxtAssignRules.successText(target, outcome.fileName)
                        )
                    }
                }

                is TxtAssignOutcome.Queued -> _state.update {
                    it.copy(assigning = false, message = outcome.message)
                }

                is TxtAssignOutcome.NeedsReplace -> _state.update {
                    // Lista spotkań mogła być nieświeża — pokazujemy pytanie i zapamiętujemy zgodę.
                    it.copy(assigning = false, confirming = true, replaceConfirmed = true)
                }

                is TxtAssignOutcome.Failed -> {
                    RecLog.event(
                        "txt.assign.fail id=" + target.meetingId.take(8) +
                            " problem=" + outcome.problem.name +
                            " detail=" + (outcome.detail ?: "-")
                    )
                    _state.update {
                        it.copy(
                            assigning = false,
                            message = failureText(outcome.problem, outcome.detail)
                        )
                    }
                }
            }
        }
    }

    /** Ponowienie odczytu — np. gdy plik był chwilowo zajęty albo sieć wróciła. */
    fun retryPrepare() {
        val candidate = _state.value.candidate ?: return
        _state.update { it.copy(problem = null, problemDetail = null, message = null) }
        setCandidate(candidate)
    }

    fun cancel() {
        TxtStager.discard(_state.value.staged)
        TxtAssignInbox.clear()
    }

    override fun onCleared() {
        super.onCleared()
        if (_state.value.done == null) TxtStager.discard(_state.value.staged)
    }

    private fun failureText(problem: TxtAssignProblem, detail: String?): String {
        val base = TxtAssignRules.problemText(problem)
        val extra = when (problem) {
            TxtAssignProblem.ALREADY_ASSIGNED -> detail?.let { " Przypisane do: „$it”." }
            TxtAssignProblem.NAME_IN_USE -> detail?.let { " Zajęta nazwa: „$it”." }
            else -> null
        }
        return base + extra.orEmpty()
    }
}
