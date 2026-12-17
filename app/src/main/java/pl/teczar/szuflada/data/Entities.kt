package pl.teczar.szuflada.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.PrimaryKey

/** Biblioteka = konto Google + folder główny wybrany przez użytkownika. */
@Entity(tableName = "library")
data class LibraryEntity(
    @PrimaryKey val accountId: String,
    val email: String,
    val rootFolderId: String,
    val rootFolderName: String,
    val createdAt: Long
)

enum class TopicMode { NONE, USER, PDF }

/** Rodzaj wpisu w bibliotece: spotkanie nagrane przyciskiem albo rozmowa telefoniczna. */
enum class MeetingKind { MEETING, CALL }

/** Jedno spotkanie — tożsamość pochodzi z UUID nadanego przy Nagraj. */
@Entity(
    tableName = "meeting",
    indices = [Index("accountId"), Index("localStartDate"), Index("startUtcMs")]
)
data class MeetingEntity(
    @PrimaryKey val id: String,
    val accountId: String?,
    val rootFolderId: String?,
    val startUtcMs: Long,
    val endUtcMs: Long,
    val zoneId: String,
    val localStartDate: String,
    val durationMs: Long,
    val topic: String?,
    val topicMode: String,
    val interrupted: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    // Nazwa bazowa używana na Dysku. Null przed nadaniem tematu (nazwa bez tematu).
    val baseName: String?,
    val dayFolderId: String?,
    val summaryFileId: String?,
    /**
     * Ukryte w bibliotece: nie ma ani kopii lokalnej, ani pliku na Dysku.
     * Rekordu nie kasujemy — jeśli plik wróci z kosza Dysku, wpis wraca z tytułem
     * i zapisaną pozycją odsłuchu.
     */
    val hiddenAt: Long? = null,
    /**
     * MEETING (domyślnie) albo CALL. Wpis bez wartości — na przykład plik z Dysku
     * nagrany przed tą wersją — czytamy jako MEETING, żeby stare nagrania zostały spotkaniami.
     */
    @ColumnInfo(defaultValue = "MEETING")
    val kind: String = MeetingKind.MEETING.name,
    /**
     * Źródło dźwięku z `MediaRecorder.AudioSource`, z którego demon naprawdę nagrał.
     * VOICE_CALL (4) to obie strony; MIC (1) czy CAMCORDER (5) znaczą, że słychać głównie
     * osobę nagrywającą — nie zgadujemy tego, tylko czytamy z `daemon.log`.
     */
    val captureSource: Int? = null,
    /**
     * Nagranie z komunikatora (WhatsApp i podobne). Dźwięk idzie z mikrofonu, ale to nie jest
     * rozmowa telefoniczna: nie ma nazwy z rejestru, a biblioteka mówi o tym osobnym chipem
     * („Nagranie z komunikatora”) zamiast „Jedna strona — z mikrofonu”.
     */
    val voip: Boolean = false
)

enum class FileRole { AUDIO, TXT, PDF, SUMMARY }

enum class NameMode { INHERIT, CUSTOM, CURRENT }

@Entity(
    tableName = "meeting_file",
    primaryKeys = ["meetingId", "role"],
    indices = [Index("driveFileId"), Index("role")]
)
data class MeetingFileEntity(
    val meetingId: String,
    val role: String,
    val driveFileId: String?,
    val parentId: String?,
    val version: String?,
    val sizeBytes: Long,
    val sha256: String?,
    val localPath: String?,
    val nameMode: String,
    val displayName: String?,
    val linkedAt: Long,
    val verifiedAt: Long?,
    val origin: String,
    val absent: Boolean
)

/**
 * Historia plików roli (#23 etap 2). `meeting_file` zostaje jedynym aktywnym wskaźnikiem —
 * tutaj leżą referencje do plików, które wcześniej były przypisane do roli. Bez kopii treści;
 * historia jest lokalna dla urządzenia (powstaje z jego własnych skanów folderu).
 */
@Entity(
    tableName = "meeting_file_history",
    indices = [Index("meetingId", "role")]
)
data class MeetingFileHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val meetingId: String,
    val role: String,
    val driveFileId: String,
    val name: String?,
    val version: String?,
    val sizeBytes: Long,
    val replacedAt: Long
)

/** Segment transkryptu. Ordinal rośnie od początku nagrania. */
@Entity(tableName = "segment", primaryKeys = ["meetingId", "ordinal"], indices = [Index("meetingId")])
data class SegmentEntity(
    val meetingId: String,
    val ordinal: Int,
    val rawText: String,
    val searchText: String,
    val startMs: Long?,
    val endMs: Long?
)

/**
 * Trwała kolejka operacji zdalnych. Stan lokalny zmienia się w tej samej
 * transakcji co wpis operacji, więc po restarcie worker wie, co zostało zrobione.
 */
@Entity(tableName = "operation", indices = [Index("meetingId"), Index("type")])
data class OperationEntity(
    @PrimaryKey val operationId: String,
    val meetingId: String?,
    val type: String,
    val payloadJson: String,
    val stage: String,
    val attempts: Int,
    val nextAttemptAtMs: Long,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long
)

/** Postęp odsłuchu per urządzenie — do wykrywania dwóch niezależnych edycji offline. */
@Entity(tableName = "playback")
data class PlaybackEntity(
    @PrimaryKey val meetingId: String,
    val positionMs: Long,
    val updatedAtMs: Long,
    val deviceId: String,
    val revision: Long,
    val syncedRevision: Long,
    val conflictJson: String?,
    val remotePositionMs: Long?,
    val remoteUpdatedAtMs: Long?,
    val remoteDeviceId: String?
)

/** Decyzja wobec propozycji tematu z nazwy PDF (zapamiętana na obu urządzeniach). */
@Entity(tableName = "pdf_suggestion", primaryKeys = ["meetingId", "pdfFileId"])
data class PdfSuggestionEntity(
    val meetingId: String,
    val pdfFileId: String,
    val proposedTopic: String,
    val decision: String,
    val decidedAt: Long
)

/** Lokalna kolejka PDF z systemowego Udostępnij, zanim trafi do folderu spotkania. */
@Entity(tableName = "pending_import")
data class PendingImportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val meetingId: String?,
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val createdAt: Long,
    val state: String,
    val lastError: String?
)

/**
 * Ślad usuniętego spotkania. `LOCAL` — usunięte tylko z tego urządzenia (plik zostaje na Dysku
 * i import nie może go wskrzesić); `REMOTE` — usunięte wszędzie (plik jest w koszu Dysku).
 */
@Entity(tableName = "tombstone")
data class TombstoneEntity(
    @PrimaryKey val mid: String,
    val driveFileId: String?,
    val scope: String,
    val baseName: String?,
    val deletedAt: Long
)
