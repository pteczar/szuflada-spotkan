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
import pl.teczar.szuflada.data.PdfMeetingTarget
import pl.teczar.szuflada.data.PdfShareException
import pl.teczar.szuflada.data.PdfShareInbox
import pl.teczar.szuflada.data.PdfShareProblem
import pl.teczar.szuflada.data.PdfShareRequest
import pl.teczar.szuflada.data.PdfShareRules
import pl.teczar.szuflada.data.PdfStageResult
import pl.teczar.szuflada.data.PdfStager
import pl.teczar.szuflada.data.PdfAttachment
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.SharedPdf
import pl.teczar.szuflada.data.StagedPdf

data class SharedPdfUiState(
    val fileName: String = "",
    val sizeText: String? = null,
    val meetingsLoading: Boolean = true,
    val targets: List<PdfMeetingTarget> = emptyList(),
    val selectedId: String? = null,
    val staged: StagedPdf? = null,
    val preparing: Boolean = true,
    val problem: PdfShareProblem? = null,
    val confirming: Boolean = false,
    val assigning: Boolean = false,
    val message: String? = null,
    val done: String? = null
) {
    val selectedTarget: PdfMeetingTarget?
        get() = targets.firstOrNull { it.meetingId == selectedId }

    val canConfirm: Boolean
        get() = problem == null && staged != null && selectedId != null && !assigning

    val confirmLabel: String
        get() = when {
            assigning -> "Przypisywanie…"
            selectedTarget?.hasPdf == true -> "Zamień notatkę"
            else -> "Przypisz do spotkania"
        }
}

/**
 * Ekran wyboru spotkania dla PDF-a z „Udostępnij”.
 *
 * Plik jest czytany od razu (żeby błąd odczytu pokazać przed wyborem), a do
 * magazynu aplikacji trafia dopiero po potwierdzeniu. Przypisanie idzie po
 * `meetingId` (`mid`), nigdy po tytule.
 */
class SharedPdfViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = MeetingRepository(ServiceLocator.db, ServiceLocator.settings)
    private val request: PdfShareRequest? = PdfShareInbox.request.value
    private val _state = MutableStateFlow(SharedPdfUiState())
    val state: StateFlow<SharedPdfUiState> = _state.asStateFlow()

    init {
        collectMeetings()
        prepareFile()
    }

    private fun collectMeetings() {
        viewModelScope.launch {
            repo.observeMeetings().collect { rows ->
                val targets = PdfShareRules.targets(rows)
                _state.update { current ->
                    current.copy(
                        targets = targets,
                        meetingsLoading = false,
                        selectedId = current.selectedId?.takeIf { id ->
                            targets.any { it.meetingId == id }
                        }
                    )
                }
            }
        }
    }

    private fun prepareFile() {
        val ready = (request as? PdfShareRequest.Ready)?.pdf
        if (ready == null) {
            val problem = (request as? PdfShareRequest.Rejected)?.problem ?: PdfShareProblem.NO_FILE
            _state.update {
                it.copy(
                    preparing = false,
                    meetingsLoading = false,
                    problem = problem
                )
            }
            return
        }
        if (!PdfShareRules.isPdf(ready.displayName, ready.mimeType)) {
            _state.update {
                it.copy(
                    preparing = false,
                    fileName = PdfShareRules.cleanFileName(ready.displayName),
                    problem = PdfShareProblem.NOT_PDF
                )
            }
            return
        }
        val displayName = PdfShareRules.cleanFileName(ready.displayName)
        _state.update {
            it.copy(fileName = displayName, preparing = true, problem = null)
        }
        stage(ready)
    }

    private fun stage(ready: SharedPdf) {
        viewModelScope.launch {
            when (val result = PdfStager.stage(getApplication(), ready)) {
                is PdfStageResult.Failed -> _state.update {
                    it.copy(preparing = false, problem = result.problem)
                }

                is PdfStageResult.Ready -> _state.update {
                    it.copy(
                        preparing = false,
                        staged = result.staged,
                        fileName = result.staged.displayName,
                        sizeText = PdfShareRules.fileSizeText(result.staged.sizeBytes),
                        problem = null
                    )
                }
            }
        }
    }

    /** Ponowienie odczytu tego samego URI — przydatne, gdy plik był chwilowo zajęty. */
    fun retryPrepare() {
        val ready = (request as? PdfShareRequest.Ready)?.pdf ?: return
        PdfStager.discard(_state.value.staged)
        _state.update {
            it.copy(staged = null, preparing = true, problem = null, message = null)
        }
        stage(ready)
    }

    fun select(meetingId: String) {
        _state.update { it.copy(selectedId = meetingId, message = null) }
    }

    fun askConfirm() {
        if (!_state.value.canConfirm) return
        _state.update { it.copy(confirming = true) }
    }

    fun dismissConfirm() {
        _state.update { it.copy(confirming = false) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun confirm() {
        val current = _state.value
        if (current.assigning) return
        val staged = current.staged ?: return
        val target = current.selectedTarget ?: return
        _state.update { it.copy(confirming = false, assigning = true, message = null) }
        viewModelScope.launch {
            PdfAttachment.attach(getApplication(), target, staged)
                .onSuccess {
                    PdfStager.discard(staged)
                    PdfShareInbox.clear()
                    _state.update {
                        it.copy(
                            assigning = false,
                            done = PdfShareRules.successText(target)
                        )
                    }
                }
                .onFailure { error ->
                    val problem = (error as? PdfShareException)?.problem
                    _state.update {
                        it.copy(
                            assigning = false,
                            message = problem?.let { p -> PdfShareRules.problemText(p) }
                                ?: "Nie udało się przypisać notatki. Spróbuj ponownie."
                        )
                    }
                }
        }
    }

    /** Anulowanie: żadnego wpisu w bazie, żadnego pliku w magazynie aplikacji. */
    fun cancel() {
        PdfStager.discard(_state.value.staged)
        PdfShareInbox.clear()
    }

    override fun onCleared() {
        super.onCleared()
        // Ekran opuszczony bez potwierdzenia nie zostawia kopii roboczej.
        if (_state.value.done == null) PdfStager.discard(_state.value.staged)
    }
}
