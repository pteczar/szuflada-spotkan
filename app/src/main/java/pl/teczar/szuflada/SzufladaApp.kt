package pl.teczar.szuflada

import android.app.Application
import androidx.work.Configuration
import pl.teczar.szuflada.data.SzufladaDatabase
import pl.teczar.szuflada.data.ServiceLocator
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
        // Sondaż źródła dźwięku rozmowy: znacznik zakłada narzędzie diagnostyczne,
        // bo system nie pozwala wywołać odbiornika z powłoki. Do usunięcia po pomiarze.
        val marker = java.io.File(getExternalFilesDir(null), "probe_source")
        if (marker.exists()) {
            marker.delete()
            pl.teczar.szuflada.call.runCallSourceProbe(this)
        }
        // Sondaż etapu 0: połączenie TLS z własnym adbd bez komputera. Do usunięcia po pomiarze.
        val tlsMarker = java.io.File(getExternalFilesDir(null), "tls_probe")
        if (tlsMarker.exists()) {
            tlsMarker.delete()
            pl.teczar.szuflada.call.TlsProbe.run(this)
        }
        val scanMarker = java.io.File(getExternalFilesDir(null), "tls_scan")
        if (scanMarker.exists()) {
            scanMarker.delete()
            pl.teczar.szuflada.call.PortScanProbe.run(this)
        }
        val nsdMarker = java.io.File(getExternalFilesDir(null), "tls_discover")
        if (nsdMarker.exists()) {
            nsdMarker.delete()
            pl.teczar.szuflada.call.NsdProbe.run(this)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
