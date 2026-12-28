package com.omnidot.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Syncs with every paired computer while the app is closed. Not reaching one is normal and is left for next time. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val store = ComputerStore.get(applicationContext)
        val client = syncClient(applicationContext)
        store.computers.value.forEach { computer ->
            when (val result = client.syncOnce(computer)) {
                is SyncResult.Synced -> store.update(result.computer)
                SyncResult.Forgotten -> { store.remove(computer.id); Nearby.turnOff(applicationContext, computer) }
                else -> Unit
            }
        }
        if (store.computers.value.isEmpty()) cancelAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NOW = "omnidot_sync_now"
        private const val PERIODIC = "omnidot_sync"
        private val wifi = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()

        /** Replacing a running sync is safe: merging the same goals again changes nothing. */
        fun enqueueNow(context: Context) {
            if (ComputerStore.get(context).computers.value.isEmpty()) return
            val work = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(wifi).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, work)
            Nearby.enqueueNow(context)
        }

        fun ensurePeriodic(context: Context) {
            val work = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(wifi).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NOW)
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }
    }
}
