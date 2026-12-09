package pl.teczar.szuflada.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import pl.teczar.szuflada.rec.RecLog
import java.io.File

/**
 * Plik TXT wskazany do przypisania.
 *
 * [Drive] leży już na Dysku — przypisanie przenosi go z zachowaniem tego samego ID.
 * [Shared] przyszedł z innej aplikacji i nie ma jeszcze ID na Dysku, więc trafia do
 * folderu dnia jako nowy plik. Ekran mówi to wprost, żeby nikt nie oczekiwał cudzego ID.
 */
sealed interface TxtCandidate {
    data class Drive(
        val fileId: String,
        val name: String,
        val sizeBytes: Long?
    ) : TxtCandidate

    data class Shared(
        val uri: Uri,
        val displayName: String,
        val mimeType: String?,
        val declaredSizeBytes: Long?
    ) : TxtCandidate
}

/**
 * Jedno miejsce, w którym TXT z „Udostępnij” czeka na wybór spotkania.
 * Ekran czyta ten stan przy otwarciu, więc obrót ekranu nie gubi pliku.
 */
object TxtAssignInbox {

    private val _candidate = MutableStateFlow<TxtCandidate?>(null)
    val candidate: StateFlow<TxtCandidate?> = _candidate.asStateFlow()

    fun offer(candidate: TxtCandidate) {
        _candidate.value = candidate
    }

    fun clear() {
        _candidate.value = null
    }
}

/** Plik przygotowany do pokazania na ekranie przypisania. */
data class TxtFileInfo(
    val displayName: String,
    val sizeBytes: Long,
    val onDrive: Boolean,
    val fileId: String? = null
)

/** Kopia robocza pliku udostępnionego z innej aplikacji. */
data class StagedTxt(
    val file: File,
    val displayName: String,
    val sizeBytes: Long
)

sealed interface TxtPrepareResult {
    data class Ready(val info: TxtFileInfo, val staged: StagedTxt? = null) : TxtPrepareResult
    data class Failed(val problem: TxtAssignProblem, val detail: String? = null) : TxtPrepareResult
}

/** Wynik przypisania. `Done` oznacza potwierdzony zapis na Dysku, nie samo zlecenie. */
sealed interface TxtAssignOutcome {
    data class Done(val fileName: String) : TxtAssignOutcome
    data class NeedsReplace(val existingName: String?) : TxtAssignOutcome
    data class Failed(val problem: TxtAssignProblem, val detail: String? = null) : TxtAssignOutcome
    data class Queued(val message: String) : TxtAssignOutcome
}

/**
 * Odczyt udostępnionego URI od razu, żeby błąd pliku pokazać przed wyborem spotkania.
 * Uprawnienie do URI z intencji nie musi przetrwać do potwierdzenia.
 */
object TxtStager {

    private const val STAGING_DIR = "shared-txt"

    suspend fun stage(context: Context, shared: TxtCandidate.Shared): TxtPrepareResult =
        withContext(Dispatchers.IO) {
            val displayName = TxtAssignRules.cleanFileName(shared.displayName, shared.mimeType)
            if (!TxtAssignRules.isTxt(shared.displayName, shared.mimeType)) {
                return@withContext TxtPrepareResult.Failed(
                    TxtAssignProblem.NOT_TXT,
                    shared.displayName.takeIf { it.isNotBlank() }
                )
            }
            val dir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
            // Poprzednia próba nie może zajmować miejsca ani mylić odczytu.
            dir.listFiles()?.forEach { it.delete() }
            val temp = File(dir, "przygotowanie.part")
            val copied = try {
                context.contentResolver.openInputStream(shared.uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                    true
                } ?: false
            } catch (_: Throwable) {
                false
            }
            if (!copied) {
                temp.delete()
                return@withContext TxtPrepareResult.Failed(TxtAssignProblem.UNREADABLE)
            }
            val size = temp.length()
            if (size <= 0L) {
                temp.delete()
                return@withContext TxtPrepareResult.Failed(TxtAssignProblem.EMPTY_FILE)
            }
            val staged = StagedTxt(file = temp, displayName = displayName, sizeBytes = size)
            TxtPrepareResult.Ready(
                TxtFileInfo(
                    displayName = displayName,
                    sizeBytes = size,
                    onDrive = false,
                    fileId = null
                ),
                staged
            )
        }

    fun discard(staged: StagedTxt?) {
        staged?.file?.delete()
    }

    /**
     * Kopiuje przygotowany plik do `filesDir/txt` pod nazwą zależną od `mid` i czasu.
     * Unikalna ścieżka jest dowodem, że ponowienie wysyłki dotyczy tego samego pliku —
     * dzięki temu kolejka nie rezerwuje drugiego ID po przerwaniu.
     */
    suspend fun install(
        context: Context,
        meetingId: String,
        staged: StagedTxt,
        now: Long
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "txt").apply { mkdirs() }
        val target = File(dir, TxtAssignRules.storageName(meetingId, now))
        val temp = File(dir, target.name + ".part")
        val copied = try {
            staged.file.inputStream().use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            true
        } catch (_: Throwable) {
            false
        }
        if (!copied || temp.length() <= 0L) {
            temp.delete()
            return@withContext null
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            return@withContext null
        }
        target
    }
}

/**
 * Wejście ekranu „Przypisz transkrypt”: sprawdzenie pliku i wykonanie przypisania.
 * Decyzje o nazwie i konflikcie podejmuje [TxtAssignRules]; tutaj zostaje tylko
 * rozmowa z Dyskiem i kolejka.
 */
object TxtAssignFlow {

    suspend fun prepare(context: Context, candidate: TxtCandidate): TxtPrepareResult = try {
        when (candidate) {
            is TxtCandidate.Drive -> ServiceLocator.drive.inspectTxt(candidate)
            is TxtCandidate.Shared -> TxtStager.stage(context, candidate)
        }
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (_: Throwable) {
        // Nieoczekiwany błąd odczytu nie może wyglądać na sukces ani wywrócić ekranu.
        TxtPrepareResult.Failed(TxtAssignProblem.UNREADABLE)
    }

    suspend fun assign(
        context: Context,
        target: TxtMeetingTarget,
        candidate: TxtCandidate,
        mode: TxtNameMode,
        customName: String,
        staged: StagedTxt?,
        replaceConfirmed: Boolean
    ): TxtAssignOutcome = try {
        when (candidate) {
            is TxtCandidate.Drive -> ServiceLocator.drive.assignTxtFromDrive(
                meetingId = target.meetingId,
                fileId = candidate.fileId,
                mode = mode,
                customName = customName,
                replaceConfirmed = replaceConfirmed
            )

            is TxtCandidate.Shared -> {
                val local = staged
                if (local == null) {
                    TxtAssignOutcome.Failed(TxtAssignProblem.COPY_FAILED)
                } else {
                    val installed = TxtStager.install(
                        context,
                        target.meetingId,
                        local,
                        System.currentTimeMillis()
                    )
                    TxtStager.discard(local)
                    if (installed == null) {
                        TxtAssignOutcome.Failed(TxtAssignProblem.COPY_FAILED)
                    } else {
                        ServiceLocator.drive.uploadSharedTxt(
                            meetingId = target.meetingId,
                            localFile = installed,
                            mode = mode,
                            customName = customName,
                            replaceConfirmed = replaceConfirmed
                        )
                    }
                }
            }
        }
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (t: Throwable) {
        // Nieoczekiwany błąd nie może udawać zapisu — pokazujemy porażkę.
        TxtAssignOutcome.Failed(
            if (candidate is TxtCandidate.Shared) {
                TxtAssignProblem.UPLOAD_FAILED
            } else {
                TxtAssignProblem.MOVE_FAILED
            },
            t.message
        )
    }

    fun log(candidate: TxtCandidate, target: TxtMeetingTarget, outcome: TxtAssignOutcome) {
        val source = if (candidate is TxtCandidate.Drive) "dysk" else "share"
        val detail = when (outcome) {
            is TxtAssignOutcome.Done -> "done name=" + outcome.fileName
            is TxtAssignOutcome.NeedsReplace -> "replace name=" + (outcome.existingName ?: "-")
            is TxtAssignOutcome.Queued -> "queued"
            is TxtAssignOutcome.Failed -> "failed=" + outcome.problem.name
        }
        RecLog.event("txt.assign src=$source id=" + target.meetingId.take(8) + " " + detail)
    }
}
