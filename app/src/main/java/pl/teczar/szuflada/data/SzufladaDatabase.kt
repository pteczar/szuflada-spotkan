package pl.teczar.szuflada.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LibraryEntity::class,
        MeetingEntity::class,
        MeetingFileEntity::class,
        MeetingFileHistoryEntity::class,
        SegmentEntity::class,
        OperationEntity::class,
        PlaybackEntity::class,
        PdfSuggestionEntity::class,
        PendingImportEntity::class,
        TombstoneEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class SzufladaDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun meetingDao(): MeetingDao
    abstract fun fileDao(): FileDao
    abstract fun fileHistoryDao(): FileHistoryDao
    abstract fun segmentDao(): SegmentDao
    abstract fun operationDao(): OperationDao
    abstract fun playbackDao(): PlaybackDao
    abstract fun pdfSuggestionDao(): PdfSuggestionDao
    abstract fun pendingImportDao(): PendingImportDao
    abstract fun tombstoneDao(): TombstoneDao

    companion object {
        const val NAME = "szuflada.db"

        /** v2: tombstone — ślad usuniętych spotkań, blokuje wskrzeszanie przy imporcie. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tombstone` (" +
                        "`mid` TEXT NOT NULL, " +
                        "`driveFileId` TEXT, " +
                        "`scope` TEXT NOT NULL, " +
                        "`baseName` TEXT, " +
                        "`deletedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`mid`))"
                )
            }
        }

        /** v3: `meeting.hiddenAt` — wpisy bez żadnej kopii chowamy, ale zachowujemy rekord. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `meeting` ADD COLUMN `hiddenAt` INTEGER")
            }
        }

        /** v7: `meeting_file_history` — wcześniejsze pliki roli (#23 etap 2), tylko referencje. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `meeting_file_history` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`meetingId` TEXT NOT NULL, " +
                        "`role` TEXT NOT NULL, " +
                        "`driveFileId` TEXT NOT NULL, " +
                        "`name` TEXT, " +
                        "`version` TEXT, " +
                        "`sizeBytes` INTEGER NOT NULL, " +
                        "`replacedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_meeting_file_history_meetingId_role` " +
                        "ON `meeting_file_history` (`meetingId`, `role`)"
                )
            }
        }

        /** v5: `meeting.voip` — nagranie z komunikatora; brak wartości = nie. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meeting ADD COLUMN voip INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v4: `meeting.kind` — MEETING albo CALL; brak wartości czytamy jako MEETING. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meeting ADD COLUMN captureSource INTEGER")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `meeting` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'MEETING'"
                )
            }
        }

        fun build(context: Context): SzufladaDatabase =
            Room.databaseBuilder(context, SzufladaDatabase::class.java, NAME)
                .fallbackToDestructiveMigrationOnDowngrade()
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
    }
}
