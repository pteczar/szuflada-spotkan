package pl.teczar.szuflada.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import pl.teczar.szuflada.drive.DriveSyncScheduler
import pl.teczar.szuflada.drive.OperationType
import pl.teczar.szuflada.rec.RecLog
import java.io.File

/** Plik PDF udostępniony z innej aplikacji, zanim użytkownik wskaże spotkanie. */
data class SharedPdf(
    val uri: Uri,
    val displayName: String,
    val mimeType: String?,
    val declaredSizeBytes: Long?
)

/** Wejście z „Udostępnij”: plik albo powód, dla którego nie da się go przyjąć. */
sealed interface PdfShareRequest {
    data class Ready(val pdf: SharedPdf) : PdfShareRequest
    data class Rejected(val problem: PdfShareProblem) : PdfShareRequest
}

/**
 * Jedno miejsce, w którym intent z innej aplikacji czeka na wybór spotkania.
 *
 * Ekran wyboru czyta ten stan przy otwarciu, więc obrót ekranu ani ponowne
 * utworzenie aktywności nie gubią udostępnionego pliku.
 */
object PdfShareInbox {

    private val _request = MutableStateFlow<PdfShareRequest?>(null)
    val request: StateFlow<PdfShareRequest?> = _request.asStateFlow()

    fun offer(pdf: SharedPdf?) {
        _request.value = if (pdf == null) {
            PdfShareRequest.Rejected(PdfShareProblem.NO_FILE)
        } else {
            PdfShareRequest.Ready(pdf)
        }
    }

    fun reject(problem: PdfShareProblem) {
        _request.value = PdfShareRequest.Rejected(problem)
    }

    fun clear() {
        _request.value = null
    }
}

/** Plik przygotowany do przypisania: kopia w pamięci podręcznej i nazwa do pokazania. */
data class StagedPdf(
    val file: File,
    val displayName: String,
    val sizeBytes: Long
)

sealed interface PdfStageResult {
    data class Ready(val staged: StagedPdf) : PdfStageResult
    data class Failed(val problem: PdfShareProblem) : PdfStageResult
}

/**
 * Odczyt udostępnionego URI i kopiowanie pliku.
 *
 * Plik jest czytany od razu do pamięci podręcznej — uprawnienie do URI z intencji
 * nie musi przetrwać do momentu potwierdzenia. Do magazynu aplikacji trafia
 * dopiero po wyborze i potwierdzeniu spotkania.
 */
object PdfStager {

    private const val STAGING_DIR = "shared-pdf"

    suspend fun stage(context: Context, pdf: SharedPdf): PdfStageResult = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, STAGING_DIR).apply { mkdirs() }
        // Poprzednie próby nie mogą zajmować miejsca ani mylić kolejnego odczytu.
        dir.listFiles()?.forEach { it.delete() }
        val temp = File(dir, "przygotowanie.part")
        val copied = try {
            context.contentResolver.openInputStream(pdf.uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
                true
            } ?: false
        } catch (_: Throwable) {
            false
        }
        if (!copied) {
            temp.delete()
            return@withContext PdfStageResult.Failed(PdfShareProblem.UNREADABLE)
        }
        val size = temp.length()
        if (size <= 0L) {
            temp.delete()
            return@withContext PdfStageResult.Failed(PdfShareProblem.EMPTY_FILE)
        }
        PdfStageResult.Ready(
            StagedPdf(
                file = temp,
                displayName = PdfShareRules.cleanFileName(pdf.displayName),
                sizeBytes = size
            )
        )
    }

    /** Kopiuje przygotowany plik do `filesDir/pdf` pod nazwą zależną od `mid` i czasu. */
    suspend fun install(
        context: Context,
        meetingId: String,
        staged: StagedPdf,
        now: Long
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "pdf").apply { mkdirs() }
        val target = File(dir, PdfShareRules.storageName(meetingId, now))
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
            // Rzadki przypadek: katalogi na różnych systemach plików.
            val again = try {
                staged.file.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                true
            } catch (_: Throwable) {
                false
            }
            temp.delete()
            if (!again || target.length() <= 0L) {
                target.delete()
                return@withContext null
            }
        }
        target
    }

    fun discard(staged: StagedPdf?) {
        staged?.file?.delete()
    }
}

/** Błąd przypisania z powodem gotowym do pokazania użytkownikowi. */
class PdfShareException(
    val problem: PdfShareProblem,
    cause: Throwable? = null
) : Exception(problem.name, cause)

/**
 * Przypina PDF do spotkania po `mid` i zleca jego wysłanie.
 *
 * Kolejność jest celowa: najpierw powstaje nowa kopia, potem (przy zamianie)
 * stara notatka znika z Dysku, a wpis lokalny i kolejka idą na końcu. Stara
 * notatka nie jest ruszana, dopóki nowej nie da się zapisać.
 */
object PdfAttachment {

    suspend fun attach(
        context: Context,
        target: PdfMeetingTarget,
        staged: StagedPdf,
        now: Long = System.currentTimeMillis()
    ): Result<File> = runCatching {
        val db = ServiceLocator.db
        val meeting = db.meetingDao().byId(target.meetingId)
            ?: throw PdfShareException(PdfShareProblem.NO_MEETING)
        val installed = PdfStager.install(context, meeting.id, staged, now)
            ?: throw PdfShareException(PdfShareProblem.COPY_FAILED)
        val previous = db.fileDao().one(meeting.id, FileRole.PDF.name)

        // Zamiana notatki: stary plik z Dysku idzie do kosza tylko po zgodzie użytkownika.
        // Bez tego stary PDF z tym samym `mid` wróciłby przy odświeżeniu jako przypięty
        // i wysyłka nowego pliku trafiłaby w zły identyfikator.
        val oldFileId = previous?.driveFileId
        if (!oldFileId.isNullOrBlank() && !previous.absent) {
            try {
                ServiceLocator.drive.trashAudioCopy(meeting.id, oldFileId)
                RecLog.event(
                    "pdf.replace id=" + meeting.id.take(8) + " old=" + oldFileId.take(8)
                )
            } catch (notFound: pl.teczar.szuflada.drive.DriveException.NotFound) {
                // Plik już zniknął z Dysku — nie ma czego przenosić do kosza.
                RecLog.event("pdf.replace.missing id=" + meeting.id.take(8))
            } catch (t: Throwable) {
                installed.delete()
                throw PdfShareException(PdfShareProblem.REPLACE_FAILED, t)
            }
        }

        // Zaległa wysyłka starego PDF-a przechwyciłaby nowe zlecenie: `enqueue` deduplikuje
        // po typie operacji i nie podmienia opisu. Usuwamy same zlecenia, nie pliki.
        db.operationDao().pending()
            .filter { it.meetingId == meeting.id && it.type == OperationType.UPLOAD_PDF }
            .forEach { db.operationDao().delete(it.operationId) }

        val row = MeetingFileEntity(
            meetingId = meeting.id,
            role = FileRole.PDF.name,
            driveFileId = null,
            parentId = meeting.dayFolderId ?: previous?.parentId,
            version = null,
            sizeBytes = installed.length(),
            sha256 = null,
            localPath = installed.absolutePath,
            nameMode = NameMode.CUSTOM.name,
            displayName = staged.displayName,
            linkedAt = now,
            verifiedAt = null,
            origin = "LOCAL",
            absent = false
        )
        db.fileDao().upsert(row)
        try {
            ServiceLocator.drive.queue.enqueuePdfUpload(
                meetingId = meeting.id,
                localPath = installed.absolutePath,
                displayName = staged.displayName
            )
        } catch (t: Throwable) {
            if (previous != null) {
                db.fileDao().upsert(previous)
            } else {
                db.fileDao().delete(meeting.id, FileRole.PDF.name)
            }
            installed.delete()
            throw PdfShareException(PdfShareProblem.QUEUE_FAILED, t)
        }

        // Stara kopia lokalna jest już zbędna; plik na Dysku został obsłużony wyżej.
        val pdfDir = File(context.filesDir, "pdf").canonicalFile
        previous?.localPath?.let { oldPath ->
            val old = runCatching { File(oldPath).canonicalFile }.getOrNull()
            if (old != null && old != installed.canonicalFile && old.parentFile == pdfDir) {
                old.delete()
            }
        }
        RecLog.event(
            "pdf.attach id=" + meeting.id.take(8) +
                " name=" + staged.displayName +
                " replace=" + (previous != null)
        )
        DriveSyncScheduler.syncNow(context)
        installed
    }
}
