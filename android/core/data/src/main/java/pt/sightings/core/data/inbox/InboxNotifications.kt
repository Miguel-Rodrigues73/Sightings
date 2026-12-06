package pt.sightings.core.data.inbox

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import pt.sightings.core.data.R
import pt.sightings.core.data.model.AppNotification
import pt.sightings.core.data.model.DeepLink
import pt.sightings.core.data.model.NotificationType
import pt.sightings.core.data.model.deepLink

/** System notifications for new activity; tapping one opens the right screen (deep link). */
object InboxNotifications {
    const val CHANNEL_ID = "activity"
    private const val SUMMARY_ID = 2000
    private const val MAX_SEPARATE = 3

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.inbox_channel_name),
            NotificationManager.IMPORTANCE_HIGH, // heads-up, like other social apps
        ).apply { description = context.getString(R.string.inbox_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // checked just below (Android 13+ runtime permission)
    fun show(context: Context, items: List<AppNotification>) {
        if (items.isEmpty() || !canNotify(context)) return
        val manager = NotificationManagerCompat.from(context)
        if (items.size > MAX_SEPARATE) {
            val summary = builder(context, DeepLink.OpenActivity, SUMMARY_ID)
                .setContentTitle(context.getString(R.string.inbox_many_title, items.size))
                .setContentText(items.first().text)
                .build()
            manager.notify(SUMMARY_ID, summary)
            return
        }
        items.forEach { item ->
            val id = SUMMARY_ID + 1 + (item.id % 100_000).toInt()
            val notification = builder(context, item.deepLink(), id)
                .setSmallIcon(
                    if (item.type == NotificationType.MESSAGE) android.R.drawable.stat_notify_chat
                    else android.R.drawable.star_on,
                )
                .setContentTitle(item.actorUsername)
                .setContentText(item.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.text))
                .setWhen(item.createdAtMillis)
                .build()
            manager.notify(id, notification)
        }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun builder(context: Context, link: DeepLink, requestCode: Int): NotificationCompat.Builder {
        val pending = DeepLinks.intent(context, link)?.let { intent ->
            PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.star_on)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
    }
}

/**
 * Deep links travel as Intent extras to the app's single activity. :core:data doesn't know the
 * activity class, so it reuses the launcher's component; CLEAR_TOP + SINGLE_TOP hand the intent
 * to the running activity (onNewIntent) instead of starting a second copy.
 */
object DeepLinks {
    private const val ACTION_OPEN = "pt.sightings.action.OPEN"
    private const val EXTRA_KIND = "deeplink_kind"
    private const val EXTRA_ID = "deeplink_id"
    private const val EXTRA_NAME = "deeplink_name"

    fun intent(context: Context, link: DeepLink): Intent? {
        val component = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return null
        val (kind, id, name) = when (link) {
            is DeepLink.OpenSighting -> Triple("sighting", link.sightingId, null)
            is DeepLink.OpenUser -> Triple("user", link.userId, null)
            is DeepLink.OpenChat -> Triple("chat", link.userId, link.username)
            DeepLink.OpenActivity -> Triple("activity", 0L, null)
        }
        return Intent(ACTION_OPEN)
            .setComponent(component)
            .setData(Uri.parse("sightings://$kind/$id")) // distinct PendingIntents per target
            .putExtra(EXTRA_KIND, kind)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_NAME, name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    fun parse(intent: Intent?): DeepLink? {
        if (intent?.action != ACTION_OPEN) return null
        val id = intent.getLongExtra(EXTRA_ID, -1)
        return when (intent.getStringExtra(EXTRA_KIND)) {
            "sighting" -> DeepLink.OpenSighting(id).takeIf { id > 0 }
            "user" -> DeepLink.OpenUser(id).takeIf { id > 0 }
            "chat" -> DeepLink.OpenChat(id, intent.getStringExtra(EXTRA_NAME).orEmpty()).takeIf { id > 0 }
            "activity" -> DeepLink.OpenActivity
            else -> null
        }
    }
}
