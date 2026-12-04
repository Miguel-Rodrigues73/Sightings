package pt.sightings.core.data.upload

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pt.sightings.core.data.R
import java.util.concurrent.TimeUnit

/** Implemented by the Application so the worker (created by WorkManager) can reach the repository. */
interface UploadDependencies {
    val uploadRepository: UploadRepository
}

/**
 * Uploads queued sightings. Runs only with a network connection (WorkManager constraint), survives
 * the app being closed or the phone restarting, and retries with exponential backoff.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repository = (applicationContext as UploadDependencies).uploadRepository
        val outcome = repository.uploadPending()
        if (outcome.publishedTitles.isNotEmpty()) {
            UploadNotifications.notifyPublished(applicationContext, outcome.publishedTitles)
        }
        return if (outcome.retryLater) Result.retry() else Result.success()
    }
}

object UploadScheduler {
    private const val WORK_NAME = "upload-sightings"

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // APPEND_OR_REPLACE: if an upload pass is already running, run another one after it, so a
        // sighting queued mid-upload is never skipped.
        WorkManager.getInstance(context)
            .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

object UploadNotifications {
    const val CHANNEL_ID = "uploads"
    private const val NOTIFICATION_ID = 1001

    /** Called once at app start. Channels are required from Android 8 (our minSdk is 26). */
    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.upload_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.upload_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // checked just below (Android 13+ runtime permission)
    fun notifyPublished(context: Context, titles: List<String>) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return // the user said no: publishing still works, just silently

        val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val text = if (titles.size == 1) {
            context.getString(R.string.upload_published_one, titles.first())
        } else {
            context.getString(R.string.upload_published_many, titles.size)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(context.getString(R.string.upload_published_title))
            .setContentText(text)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}
