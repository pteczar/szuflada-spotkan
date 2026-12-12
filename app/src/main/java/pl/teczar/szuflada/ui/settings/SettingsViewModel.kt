package pl.teczar.szuflada.ui.settings

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.call.CallKeys
import pl.teczar.szuflada.call.CallStatusNotifier
import pl.teczar.szuflada.drive.AuthState

data class SettingsUiState(
    val configured: Boolean = true,
    val connected: Boolean = false,
    val email: String? = null,
    val folderName: String? = null,
    val notesExportName: String? = null,
    val needsReconnect: Boolean = false,
    val reason: String? = null,
    val callKeyFingerprint: String? = null,
    val callRevokedMessage: String? = null,
    val dndAccess: Boolean = false
)

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val drive = ServiceLocator.drive
    private val settings = ServiceLocator.settings
    private val _state = MutableStateFlow(
        SettingsUiState(
            configured = drive.isConfigured,
            connected = drive.hasToken,
            email = settings.accountEmail,
            folderName = settings.rootFolderName,
            notesExportName = settings.notesExportFolderName ?: settings.notesExportFolderId,
            callKeyFingerprint = CallKeys.fingerprint(getApplication()),
            dndAccess = CallStatusNotifier.dndAccessGranted(getApplication())
        )
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** Kasuje klucz aplikacji i kończy demona — jedyny sposób odebrania sobie dostępu powłoki. */
    fun revokeCallAccess() {
        viewModelScope.launch {
            val message = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                CallKeys.revoke(getApplication())
            }
            _state.value = _state.value.copy(
                callRevokedMessage = message,
                callKeyFingerprint = CallKeys.fingerprint(getApplication())
            )
        }
    }

    fun openDeveloperSettings(activity: Activity) {
        runCatching { activity.startActivity(CallKeys.developerSettingsIntent()) }
    }

    /** Pyta system o zgodę na widoczność powiadomienia przy „Nie przeszkadzaj”. */
    fun requestDndAccess(activity: Activity) {
        CallStatusNotifier.requestDndAccess(activity)
    }

    /** Wołane po powrocie na ekran: zgoda mogła zostać właśnie udzielona. */
    fun refreshDndAccess() {
        CallStatusNotifier.refreshChannel(getApplication())
        _state.value = _state.value.copy(dndAccess = CallStatusNotifier.dndAccessGranted(getApplication()))
    }

    init {
        // Ekran musi reagować na wynik logowania, a nie tylko na kliknięcie „Połącz":
        // zgoda w przeglądarce trwa dłużej niż pojedyncze odświeżenie po starcie.
        viewModelScope.launch {
            drive.authState.collect { auth ->
                _state.value = _state.value.copy(
                    configured = drive.isConfigured,
                    connected = auth is AuthState.Connected,
                    email = (auth as? AuthState.Connected)?.email?.takeIf { it.isNotBlank() }
                        ?: settings.accountEmail,
                    needsReconnect = auth is AuthState.NeedsReconnect,
                    reason = (auth as? AuthState.NeedsReconnect)?.reason,
                    folderName = settings.rootFolderName,
                    notesExportName = settings.notesExportFolderName ?: settings.notesExportFolderId
                )
            }
        }
    }

    /** Odświeża lokalne dane po powrocie z przeglądarki folderów. */
    fun refresh() {
        _state.value = _state.value.copy(
            folderName = settings.rootFolderName,
            notesExportName = settings.notesExportFolderName ?: settings.notesExportFolderId,
            connected = drive.hasToken,
            email = settings.accountEmail
        )
    }

    fun connect(activity: Activity) {
        drive.connect(activity)
        refreshLater()
    }

    fun disconnect() {
        drive.disconnect()
        _state.value = _state.value.copy(connected = false, email = null, folderName = null)
    }

    fun pickFolder(activity: Activity) {
        drive.pickFolder(activity) { id, name ->
            settings.rootFolderId = id
            settings.rootFolderName = name
            _state.value = _state.value.copy(folderName = name)
        }
    }

    fun pickNotesExportFolder(activity: Activity) {
        drive.pickFolder(activity) { id, name ->
            settings.notesExportFolderId = id
            _state.value = _state.value.copy(notesExportName = name)
        }
    }

    private fun refreshLater() {
        viewModelScope.launch {
            kotlinx.coroutines.delay(1000)
            _state.value = _state.value.copy(
                connected = drive.hasToken,
                email = settings.accountEmail,
                folderName = settings.rootFolderName
            )
        }
    }
}
