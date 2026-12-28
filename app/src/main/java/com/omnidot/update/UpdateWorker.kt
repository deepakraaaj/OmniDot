package com.omnidot.update

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnidot.BuildConfig
import com.omnidot.MainActivity
import com.omnidot.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val CHANNEL_ID = "app_updates"
private const val NOTIFICATION_ID = 4301
private const val TOLD = "told"

/** Looks for a new version every few hours, also with the app closed, and says so once per version. */
class UpdateWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val version = latestVersion()
            val told = updateNotes(applicationContext)
            if (version != null && isNewer(version, BuildConfig.VERSION_NAME) && told.getString(TOLD, null) != version) {
                val news = newsOf(version).joinToString("\n") { "• $it" }
                if (say(applicationContext, "New OmniDot version ready", news.ifEmpty { "Tap to update. Your goals stay." })) told.edit { putString(TOLD, version) }
            }
        } catch (_: IOException) {
            // Offline: next time.
        }
        Result.success()
    }

    companion object {
        fun ensurePeriodic(context: Context) {
            val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val work = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS).setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("omnidot_updates", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}

/** Just updated: Android closed the app for it, so offer the way back in. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        say(context, "OmniDot is updated", "Tap to open it and see what's new.")
    }
}

/** False when notifications are not allowed. */
@SuppressLint("MissingPermission")
private fun say(context: Context, title: String, text: String): Boolean {
    val notifications = NotificationManagerCompat.from(context)
    context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
    if (!notifications.areNotificationsEnabled()) return false
    // Its own request code: the reminders' intents differ only in extras, which Android does not compare.
    val open = PendingIntent.getActivity(
        context, NOTIFICATION_ID,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "goals")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    notifications.notify(
        NOTIFICATION_ID,
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_omnidot)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build(),
    )
    return true
}
