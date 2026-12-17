package pl.teczar.szuflada.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class AudioState { UNKNOWN, LOCAL_ONLY, UPLOADING, ON_DRIVE, PINNED, MISSING_ON_DRIVE }

data class MeetingRow(
    val meeting: MeetingEntity,
    val resumeMs: Long,
    val hasTxt: Boolean,
    val hasPdf: Boolean,
    val audioOnDisk: Boolean,
    val audioLocal: Boolean,
    val audioPinned: Boolean,
    val interrupted: Boolean,
    val audioState: AudioState = AudioState.UNKNOWN,
    /** Nazwa przypiętej notatki PDF — potrzebna, gdy przy zamianie pytamy, co zostanie zastąpione. */
    val pdfName: String? = null,
    /** Nazwa podłączonego transkryptu — przy zamianie TXT pytamy, co zostanie odłączone. */
    val txtName: String? = null
) {
    val title: String
        get() = pl.teczar.szuflada.text.NameBuilder.uiTitle(
            meeting.topic,
            meeting.baseName,
            meeting.kind == pl.teczar.szuflada.data.MeetingKind.CALL.name,
            meeting.startUtcMs,
            meeting.zoneId
        )
}

data class MeetingDetail(
    val meeting: MeetingEntity,
    val files: List<MeetingFileEntity>,
    val segments: List<SegmentEntity>,
    val playback: PlaybackEntity?,
    val suggestion: PdfSuggestionEntity?,
    /** Wcześniejsze pliki ról (#23 etap 2) — tylko referencje, najnowsze pierwsze. */
    val history: List<MeetingFileHistoryEntity> = emptyList()
) {
    fun file(role: FileRole): MeetingFileEntity? = files.firstOrNull { it.role == role.name }
    val hasAudio: Boolean get() = file(FileRole.AUDIO) != null
    // Wiersz pliku zostaje po usunięciu go z folderu (absent=true), ale karta nie może
    // dalej pokazywać starej treści — lista używa tego samego filtra.
    val hasTxt: Boolean get() = file(FileRole.TXT)?.absent == false
    val hasPdf: Boolean get() = file(FileRole.PDF)?.absent == false
}

/** Odczyt i zapis stanu spotkań; operacje zdalne delegowane do warstwy Dysku. */
class MeetingRepository(
    private val db: SzufladaDatabase,
    private val settings: Settings
) {
    private val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE

    fun observeMeetings(): Flow<List<MeetingRow>> = combine(
        db.meetingDao().observeAll(),
        db.fileDao().observeAll(),
        db.playbackDao().observeAll()
    ) { meetings, files, playbacks ->
        val byMeeting = files.groupBy { it.meetingId }
        val playbackByMeeting = playbacks.associateBy { it.meetingId }
        meetings.map { m -> toRow(m, byMeeting[m.id].orEmpty(), playbackByMeeting[m.id]) }
    }

    private fun toRow(m: MeetingEntity, files: List<MeetingFileEntity>, playback: PlaybackEntity?): MeetingRow {
        val audio = files.firstOrNull { it.role == FileRole.AUDIO.name }
        val pinned = files.firstOrNull { it.role == FileRole.AUDIO.name && it.origin == "PIN" }
        val pdf = files.firstOrNull { it.role == FileRole.PDF.name && !it.absent }
        val txt = files.firstOrNull { it.role == FileRole.TXT.name && !it.absent }
        return MeetingRow(
            meeting = m,
            resumeMs = playback?.positionMs ?: 0L,
            hasTxt = files.any { it.role == FileRole.TXT.name && !it.absent },
            hasPdf = pdf != null,
            audioOnDisk = audio?.driveFileId != null,
            audioLocal = audio?.localPath != null || pinned != null,
            audioPinned = pinned != null,
            interrupted = m.interrupted,
            pdfName = pdf?.displayName ?: pdf?.localPath?.let { java.io.File(it).name },
            txtName = txt?.displayName ?: txt?.localPath?.let { java.io.File(it).name },
            audioState = when {
                pinned != null -> AudioState.PINNED
                audio?.absent == true -> AudioState.MISSING_ON_DRIVE
                audio?.verifiedAt != null -> AudioState.ON_DRIVE
                audio?.driveFileId != null -> AudioState.UPLOADING
                audio?.localPath != null -> AudioState.LOCAL_ONLY
                else -> AudioState.UNKNOWN
            }
        )
    }

    fun observeDetail(meetingId: String): Flow<MeetingDetail?> =
        combine(
            db.meetingDao().observe(meetingId),
            db.fileDao().observeForMeeting(meetingId),
            db.segmentDao().observe(meetingId),
            db.playbackDao().observe(meetingId),
            db.fileHistoryDao().observeForMeeting(meetingId)
        ) { meeting, files, segments, playback, history ->
            if (meeting == null) null
            else MeetingDetail(meeting, files, segments, playback, null, history)
        }

    suspend fun meeting(id: String): MeetingEntity? = db.meetingDao().byId(id)

    suspend fun observeDetailOnce(meetingId: String): MeetingDetail? {
        val meeting = db.meetingDao().byId(meetingId) ?: return null
        return MeetingDetail(
            meeting = meeting,
            files = db.fileDao().forMeeting(meetingId),
            segments = db.segmentDao().list(meetingId),
            playback = db.playbackDao().get(meetingId),
            suggestion = null,
            history = db.fileHistoryDao().forMeeting(meetingId)
        )
    }

    suspend fun setTopic(meetingId: String, topic: String?, mode: TopicMode, baseName: String?) {
        db.meetingDao().setTopic(meetingId, topic?.takeIf { it.isNotBlank() }, mode.name, baseName, System.currentTimeMillis())
    }

    suspend fun savePlayback(meetingId: String, positionMs: Long) {
        val existing = db.playbackDao().get(meetingId)
        // Samo otwarcie karty nie jest zmianą pozycji. Bez tego strażnika każde wejście
        // podbijało znacznik czasu, miejscowy zapis stawał się „nowszy” i blokował
        // pozycję z drugiego urządzenia.
        if (existing != null && kotlin.math.abs(existing.positionMs - positionMs) < 1_000L) return
        val now = System.currentTimeMillis()
        val deviceId = settings.deviceId
        val revision = (existing?.revision ?: 0L) + 1
        db.playbackDao().upsert(
            PlaybackEntity(
                meetingId = meetingId,
                positionMs = positionMs,
                updatedAtMs = now,
                deviceId = deviceId,
                revision = revision,
                syncedRevision = existing?.syncedRevision ?: 0L,
                conflictJson = existing?.conflictJson,
                remotePositionMs = existing?.remotePositionMs,
                remoteUpdatedAtMs = existing?.remoteUpdatedAtMs,
                remoteDeviceId = existing?.remoteDeviceId
            )
        )
    }

    suspend fun playback(meetingId: String): PlaybackEntity? = db.playbackDao().get(meetingId)

    /** Segments search used by both filters and the transcript tab. */
    suspend fun searchContent(query: String, from: String?, to: String?): List<SegmentEntity> {
        val normalized = pl.teczar.szuflada.text.TextNormalizer.searchForm(query)
        if (normalized.isBlank()) return emptyList()
        val raw = db.segmentDao().search("%$normalized%")
        if (from == null && to == null) return raw
        val allowed = db.meetingDao().all()
            .filter { pl.teczar.szuflada.text.DateFilter.inRange(it.localStartDate, from, to) }
            .map { it.id }
            .toSet()
        return raw.filter { it.meetingId in allowed }
    }

    suspend fun setSegments(meetingId: String, segments: List<SegmentEntity>) {
        db.segmentDao().replace(meetingId, segments)
    }

    suspend fun segments(meetingId: String): List<SegmentEntity> = db.segmentDao().list(meetingId)

    suspend fun updateTopicAndRebuild(meetingId: String, topic: String?) {
        val meeting = db.meetingDao().byId(meetingId) ?: return
        val base = pl.teczar.szuflada.text.NameBuilder.baseNameKeepingTime(
            meeting.baseName, meeting.startUtcMs, meeting.endUtcMs, meeting.zoneId, topic
        )
        setTopic(meetingId, topic, if (topic.isNullOrBlank()) TopicMode.NONE else TopicMode.USER, base)
    }

    fun dayFolderName(startUtcMs: Long, zoneId: String): String {
        val instant = Instant.ofEpochMilli(startUtcMs)
        return dateFmt.format(instant.atZone(ZoneId.of(zoneId)).toLocalDate())
    }
}
