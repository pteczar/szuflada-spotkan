package pl.teczar.szuflada

import android.app.Application
import androidx.work.Configuration
import pl.teczar.szuflada.data.SzufladaDatabase
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.drive.DriveSyncScheduler
import pl.teczar.szuflada.rec.RecordingRepository

class SzufladaApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        DriveSyncScheduler.schedulePeriodic(this)
        RecordingRepository.recoverInterruptedSessions(this)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
