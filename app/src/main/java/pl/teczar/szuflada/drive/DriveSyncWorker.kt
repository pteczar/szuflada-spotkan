package pl.teczar.szuflada.drive

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import pl.teczar.szuflada.data.ServiceLocator

/**
 * Worker kolejki wysyłki i skanowania biblioteki.
 *
 * Uruchamiany cyklicznie i na żądanie (po Stop, po powrocie do aplikacji).
 * Praca jest dzielona: worker robi jedną porcję operacji, a stan każdej z nich
 * jest w `OperationEntity`, więc zabicie procesu nic nie gubi.
 */
class DriveSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        ServiceLocator.init(applicationContext)
        val drive = ServiceLocator.drive
        if (!drive.isConfigured || !drive.hasToken) {
            // Brak konta nie jest błędem — nagrania czekają lokalnie.
            return Result.success()
        }
        val wantsRefresh = inputData.getBoolean(KEY_REFRESH_LIBRARY, false)
        return try {
            drive.uploadPending()
            if (wantsRefresh) {
                drive.refreshLibrary()
            }
            // Nowe albo zmienione TXT (także dodane z komputera) wchodzą do indeksu.
            ServiceLocator.indexer.refreshMissing()
            if (drive.authState.value is AuthState.NeedsReconnect) {
                // Ponawianie bez zgody nic nie da; użytkownik zobaczy „Połącz ponownie”.
                Result.success()
            } else {
                Result.success()
            }
        } catch (t: Throwable) {
            // Błąd przejściowy (sieć, limit czasu): WorkManager ponowi z backoffem.
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
        }
    }

    companion object {
        const val KEY_REFRESH_LIBRARY = "refresh_library"
        private const val MAX_ATTEMPTS = 5
    }
}
