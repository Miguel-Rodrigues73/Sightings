package pt.sightings.core.data.inbox

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Implemented by the Application so the worker (created by WorkManager) can reach [InboxSync]. */
interface InboxDependencies {
    val inboxSync: InboxSync
}

/** Checks for new activity while the app is closed. Failures just wait for the next run. */
class InboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as InboxDependencies).inboxSync.refresh()
        return Result.success()
    }
}

object InboxScheduler {
    private const val WORK_NAME = "inbox-poll"

    /** 15 minutes is the shortest period Android allows for periodic background work. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<InboxWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
