package pl.teczar.szuflada.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object DriveSyncScheduler {

    const val PERIODIC_WORK = "drive-sync-periodic"
    const val ONE_SHOT_WORK = "drive-sync-now"

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<DriveSyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                androidx.work.workDataOf(DriveSyncWorker.KEY_REFRESH_LIBRARY to true)
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Wysyłka „teraz”: po Stop, po powrocie do aplikacji i po zmianie tematu.
     * [refreshLibrary] dodaje skan folderów dni do tego samego przebiegu.
     */
    fun syncNow(context: Context, refreshLibrary: Boolean = true) {
        val request = androidx.work.OneTimeWorkRequestBuilder<DriveSyncWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                androidx.work.workDataOf(DriveSyncWorker.KEY_REFRESH_LIBRARY to refreshLibrary)
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(ONE_SHOT_WORK, androidx.work.ExistingWorkPolicy.REPLACE, request)
    }
}
