package pl.teczar.szuflada.data

import android.content.Context
import pl.teczar.szuflada.drive.DriveRepository
import pl.teczar.szuflada.drive.DriveSyncScheduler

/**
 * Jedno miejsce tworzenia zależności. Aplikacja jest mała i prywatna,
 * więc ręczny grafy zamiast frameworka DI wystarcza i ułatwia audyt.
 */
object ServiceLocator {

    @Volatile private var initialized = false
    lateinit var appContext: Context
        private set
    lateinit var db: SzufladaDatabase
        private set
    lateinit var settings: Settings
        private set
    lateinit var drive: DriveRepository
        private set
    lateinit var indexer: TranscriptIndexer
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            db = SzufladaDatabase.build(appContext)
            settings = Settings(appContext)
            TopicNotices.init(appContext)
            AudioCopies.init(appContext)
            FileCandidates.init(appContext)
            drive = DriveRepository(appContext, db, settings)
            indexer = TranscriptIndexer(db, settings) { meetingId -> drive.readTxt(meetingId) }
            initialized = true
        }
    }

    fun requireInitialized(): Boolean = initialized
}
