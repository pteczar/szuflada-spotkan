package pl.teczar.szuflada.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library ORDER BY createdAt LIMIT 1")
    fun observe(): Flow<LibraryEntity?>

    @Query("SELECT * FROM library WHERE accountId = :accountId")
    suspend fun byAccount(accountId: String): LibraryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(library: LibraryEntity)

    @Query("DELETE FROM library WHERE accountId = :accountId")
    suspend fun delete(accountId: String)
}

@Dao
interface MeetingDao {
    @Query("SELECT * FROM meeting WHERE hiddenAt IS NULL ORDER BY startUtcMs DESC")
    fun observeAll(): Flow<List<MeetingEntity>>

    @Query("SELECT * FROM meeting WHERE id = :id")
    fun observe(id: String): Flow<MeetingEntity?>

    @Query("SELECT * FROM meeting WHERE id = :id")
    suspend fun byId(id: String): MeetingEntity?

    @Query("SELECT * FROM meeting ORDER BY startUtcMs DESC LIMIT 1")
    suspend fun latest(): MeetingEntity?

    @Query("SELECT * FROM meeting ORDER BY startUtcMs DESC")
    suspend fun all(): List<MeetingEntity>

    @Query("SELECT * FROM meeting WHERE accountId = :accountId ORDER BY startUtcMs DESC")
    suspend fun forAccount(accountId: String): List<MeetingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meeting: MeetingEntity)

    @Update
    suspend fun update(meeting: MeetingEntity)

    @Query("UPDATE meeting SET topic = :topic, topicMode = :mode, baseName = :baseName, updatedAt = :now WHERE id = :id")
    suspend fun setTopic(id: String, topic: String?, mode: String, baseName: String?, now: Long)

    @Query("UPDATE meeting SET summaryFileId = :fileId WHERE id = :id")
    suspend fun setSummaryFileId(id: String, fileId: String?)

    @Query("DELETE FROM meeting WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface FileDao {
    @Query("SELECT * FROM meeting_file WHERE meetingId = :meetingId")
    fun observeForMeeting(meetingId: String): Flow<List<MeetingFileEntity>>

    @Query("SELECT * FROM meeting_file")
    fun observeAll(): Flow<List<MeetingFileEntity>>

    @Query("SELECT * FROM meeting_file WHERE meetingId = :meetingId")
    suspend fun forMeeting(meetingId: String): List<MeetingFileEntity>

    @Query("SELECT * FROM meeting_file WHERE meetingId = :meetingId AND role = :role")
    suspend fun one(meetingId: String, role: String): MeetingFileEntity?

    @Query("SELECT * FROM meeting_file WHERE role = :role")
    suspend fun allByRole(role: String): List<MeetingFileEntity>

    @Query("SELECT * FROM meeting_file WHERE driveFileId = :fileId")
    suspend fun byDriveId(fileId: String): List<MeetingFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: MeetingFileEntity)

    @Query("DELETE FROM meeting_file WHERE meetingId = :meetingId AND role = :role")
    suspend fun delete(meetingId: String, role: String)

    @Query("DELETE FROM meeting_file WHERE meetingId = :meetingId")
    suspend fun deleteForMeeting(meetingId: String)
}

@Dao
interface FileHistoryDao {
    @Query("SELECT * FROM meeting_file_history WHERE meetingId = :meetingId ORDER BY replacedAt DESC, id DESC")
    fun observeForMeeting(meetingId: String): Flow<List<MeetingFileHistoryEntity>>

    @Query("SELECT * FROM meeting_file_history WHERE meetingId = :meetingId ORDER BY replacedAt DESC, id DESC")
    suspend fun forMeeting(meetingId: String): List<MeetingFileHistoryEntity>

    @Query("SELECT * FROM meeting_file_history WHERE id = :id")
    suspend fun byId(id: Long): MeetingFileHistoryEntity?

    @Insert
    suspend fun insert(entry: MeetingFileHistoryEntity): Long

    @Query("DELETE FROM meeting_file_history WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SegmentDao {
    @Query("SELECT * FROM segment WHERE meetingId = :meetingId ORDER BY ordinal")
    fun observe(meetingId: String): Flow<List<SegmentEntity>>

    @Query("SELECT * FROM segment WHERE meetingId = :meetingId ORDER BY ordinal")
    suspend fun list(meetingId: String): List<SegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(segments: List<SegmentEntity>)

    @Query("DELETE FROM segment WHERE meetingId = :meetingId")
    suspend fun clear(meetingId: String)

    @Transaction
    suspend fun replace(meetingId: String, segments: List<SegmentEntity>) {
        clear(meetingId)
        insertAll(segments)
    }

    @Query("SELECT * FROM segment WHERE searchText LIKE :pattern ORDER BY meetingId, ordinal LIMIT 200")
    suspend fun search(pattern: String): List<SegmentEntity>
}

@Dao
interface OperationDao {
    @Query("SELECT * FROM operation ORDER BY createdAt")
    fun observeAll(): Flow<List<OperationEntity>>

    @Query("SELECT * FROM operation WHERE operationId = :id")
    suspend fun byId(id: String): OperationEntity?

    // Nazwa i stan idą pierwsze: przy zaległości samych wysyłek limit 20 sprawiał,
    // że przemianowanie pliku nigdy nie trafiało do partii.
    @Query(
        "SELECT * FROM operation WHERE stage != 'DONE' AND nextAttemptAtMs <= :now " +
            "ORDER BY CASE type WHEN 'APPLY_TOPIC' THEN 0 WHEN 'SYNC_PLAYBACK' THEN 1 " +
            "WHEN 'MOVE_FILE' THEN 2 ELSE 3 END, createdAt LIMIT 20"
    )
    suspend fun due(now: Long): List<OperationEntity>

    // Zaległa zmiana nazwy = miejscowy temat zmieniony, ale jeszcze nieuzgodniony z Dyskiem.
    // To niezależny dowód „tu zmieniano” — nie trzeba ufać punktowi odniesienia.
    @Query(
        "SELECT COUNT(*) FROM operation WHERE meetingId = :meetingId " +
            "AND type = 'APPLY_TOPIC' AND stage != 'DONE'"
    )
    suspend fun pendingTopicRenames(meetingId: String): Int

    @Query("SELECT * FROM operation WHERE stage != 'DONE' ORDER BY createdAt")
    suspend fun pending(): List<OperationEntity>

    @Query("SELECT COUNT(*) FROM operation WHERE stage != 'DONE'")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(operation: OperationEntity)

    @Query("UPDATE operation SET stage = :stage, attempts = :attempts, nextAttemptAtMs = :next, lastError = :error, updatedAt = :now WHERE operationId = :id")
    suspend fun setStage(id: String, stage: String, attempts: Int, next: Long, error: String?, now: Long)

    @Query("DELETE FROM operation WHERE operationId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM operation WHERE meetingId = :meetingId")
    suspend fun deleteForMeeting(meetingId: String)
}

@Dao
interface PlaybackDao {
    @Query("SELECT * FROM playback WHERE meetingId = :meetingId")
    suspend fun get(meetingId: String): PlaybackEntity?

    @Query("SELECT * FROM playback WHERE meetingId = :meetingId")
    fun observe(meetingId: String): Flow<PlaybackEntity?>

    @Query("SELECT * FROM playback")
    suspend fun all(): List<PlaybackEntity>

    @Query("SELECT * FROM playback")
    fun observeAll(): Flow<List<PlaybackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PlaybackEntity)

    @Query("DELETE FROM playback WHERE meetingId = :meetingId")
    suspend fun delete(meetingId: String)
}

@Dao
interface PdfSuggestionDao {
    @Query("SELECT * FROM pdf_suggestion WHERE meetingId = :meetingId AND pdfFileId = :pdfFileId")
    suspend fun get(meetingId: String, pdfFileId: String): PdfSuggestionEntity?

    @Query("SELECT * FROM pdf_suggestion WHERE meetingId = :meetingId")
    suspend fun forMeeting(meetingId: String): List<PdfSuggestionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PdfSuggestionEntity)
}

@Dao
interface PendingImportDao {
    @Query("SELECT * FROM pending_import ORDER BY createdAt")
    fun observeAll(): Flow<List<PendingImportEntity>>

    @Query("SELECT * FROM pending_import WHERE state = 'WAITING' ORDER BY createdAt")
    suspend fun waiting(): List<PendingImportEntity>

    @Insert
    suspend fun insert(item: PendingImportEntity): Long

    @Update
    suspend fun update(item: PendingImportEntity)

    @Query("DELETE FROM pending_import WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface TombstoneDao {
    @Query("SELECT * FROM tombstone")
    suspend fun all(): List<TombstoneEntity>

    @Query("SELECT * FROM tombstone WHERE mid = :mid")
    suspend fun byMid(mid: String): TombstoneEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TombstoneEntity)

    @Query("DELETE FROM tombstone WHERE mid = :mid")
    suspend fun delete(mid: String)
}
