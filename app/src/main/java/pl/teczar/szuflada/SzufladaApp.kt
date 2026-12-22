package pl.teczar.szuflada

import android.app.Application
import androidx.work.Configuration
import pl.teczar.szuflada.data.SzufladaDatabase
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.call.CallArmer
import pl.teczar.szuflada.call.CallImporter
import pl.teczar.szuflada.drive.DriveSyncScheduler
import pl.teczar.szuflada.rec.RecordingRepository

class SzufladaApp : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        DriveSyncScheduler.schedulePeriodic(this)
        RecordingRepository.recoverInterruptedSessions(this)
        // Rozmowy nagrane przez demona leżą na pamięci współdzielonej — wciągamy je do biblioteki.
        CallImporter.importPending(this)
        // Po restarcie procesu powiadomienie o nagrywaniu musi wrócić: inaczej właściciel nie wie,
        // że demon nadal nasłuchuje.
        if (CallArmer.isArmed(this)) {
            CallArmer.armedSession(this)?.let { dir ->
                pl.teczar.szuflada.call.CallStatusNotifier.show(
                    this, dir.absolutePath, CallArmer.armedLive(this)
                )
            }
        } else {
            // Demon mógł zakończyć się sam (auto-stop po rozmowie) albo zginąć — powiadomienie
            // nie może wtedy obiecywać, że nagrywanie trwa.
            pl.teczar.szuflada.call.CallStatusNotifier.hide(this)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
