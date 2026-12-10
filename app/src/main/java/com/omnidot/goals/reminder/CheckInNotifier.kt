package com.omnidot.goals.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.omnidot.MainActivity
import com.omnidot.R
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import java.time.LocalDate

object CheckInNotifier {
    const val CHANNEL_ID = "goal_checkins_v2"
    const val ALERT_CHANNEL_ID = "streak_alerts"
    const val NOTIFICATION_ID = 4201
    const val ALERT_NOTIFICATION_ID = 4202
    private const val OLD_CHANNEL_ID = "goal_checkins"
    private const val ACCENT = 0xFF1FC7B2.toInt()
    private const val MAX_ACTIONS = 3
    private const val MAX_ROWS = 5
    private const val ACTION_TITLE_CHARS = 14

    /**
     * Posts today's check-in notification for [goals] (every goal, so colours and the "n of m" count match the app).
     * With [streakAlert] it goes out on the high-importance streak channel with the "streak ends tonight" copy.
     */
    fun show(
        context: Context,
        goals: List<Goal>,
        today: LocalDate,
        streak: Int,
        anyDoneToday: Boolean,
        streakAlert: Boolean = false,
        onlyAlertOnce: Boolean = false,
    ) {
        val pending = ReminderSchedule.pendingToday(goals, today)
        if (pending.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        createChannels(context, manager)

        val active = goals.filter { it.activeOn(today) }
        val doneCount = active.count { today in it.checkIns }
        val text = if (streakAlert) ReminderCopy.streakAlert(streak) else ReminderCopy.of(pending, streak, anyDoneToday)
        val progress = "$doneCount of ${active.size} done"
        val streakLine = if (streak >= 2) "$streak-day streak" else null

        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, "goals")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, if (streakAlert) ALERT_CHANNEL_ID else CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_omnidot)
            .setColor(ACCENT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setContentTitle(text.title)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(summaryView(context, R.layout.notification_checkin_small, text, progress, doneCount, active.size, streakLine))
            .setCustomBigContentView(
                summaryView(context, R.layout.notification_checkin_big, text, progress, doneCount, active.size, streakLine).also { big ->
                    fillPending(context, big, goals, pending)
                },
            )
        text.body?.let { builder.setContentText(it) }

        pending.take(MAX_ACTIONS).forEachIndexed { i, goal ->
            val label = if (goal.title.length > ACTION_TITLE_CHARS) goal.title.take(ACTION_TITLE_CHARS) + "…" else goal.title
            builder.addAction(0, label, action(context, CheckInReceiver.ACTION_DONE, goal.id, today, 10 + i, streakAlert))
        }
        if (pending.size == 1) {
            builder.addAction(0, "Not today", action(context, CheckInReceiver.ACTION_SKIP, pending.single().id, today, 2, streakAlert))
        }
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            manager.notify(if (streakAlert) ALERT_NOTIFICATION_ID else NOTIFICATION_ID, builder.build())
        }
    }

    private fun summaryView(
        context: Context, layout: Int, text: ReminderText, progress: String, done: Int, total: Int, streakLine: String?,
    ): RemoteViews = RemoteViews(context.packageName, layout).apply {
        // The collapsed layout has no title of its own (the notification header carries it).
        if (layout == R.layout.notification_checkin_big) setTextViewText(R.id.title, text.title)
        setTextViewText(R.id.progress_text, progress)
        setProgressBar(R.id.progress, total.coerceAtLeast(1), done, false)
        setViewVisibility(R.id.streak, if (streakLine != null) View.VISIBLE else View.GONE)
        if (streakLine != null) setTextViewText(R.id.streak_text, streakLine)
    }

    private fun fillPending(context: Context, big: RemoteViews, goals: List<Goal>, pending: List<Goal>) {
        pending.take(MAX_ROWS).forEach { goal ->
            val row = RemoteViews(context.packageName, R.layout.notification_checkin_row)
            row.setInt(R.id.dot, "setColorFilter", GoalPalette.colorOf(goal, goals.indexOf(goal)))
            row.setTextViewText(R.id.row_title, goal.title)
            big.addView(R.id.pending_list, row)
        }
        if (pending.size > MAX_ROWS) {
            big.setViewVisibility(R.id.more, View.VISIBLE)
            big.setTextViewText(R.id.more, "+${pending.size - MAX_ROWS} more")
        }
    }

    private fun createChannels(context: Context, manager: NotificationManager) {
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        val chime = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/raw/omnidot_chime")
        val audio = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Goal check-ins", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Evening reminder to mark today's goals"
                setSound(chime, audio)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Streak at risk", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A late nudge when your streak would end tonight"
                setSound(chime, audio)
            },
        )
    }

    internal fun actionUri(notificationId: Int, goalId: String, epochDay: Long): String =
        "omnidot://checkin/$notificationId/$goalId/$epochDay"

    private fun action(context: Context, action: String, goalId: String, day: LocalDate, code: Int, streakAlert: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, CheckInReceiver::class.java).setAction(action)
                // Extras don't count toward PendingIntent identity; the data URI keeps the reminder's and the alert's buttons apart.
                .setData(Uri.parse(actionUri(if (streakAlert) ALERT_NOTIFICATION_ID else NOTIFICATION_ID, goalId, day.toEpochDay())))
                .putExtra(CheckInReceiver.EXTRA_GOAL_ID, goalId)
                .putExtra(CheckInReceiver.EXTRA_EPOCH_DAY, day.toEpochDay())
                .putExtra(CheckInReceiver.EXTRA_STREAK_ALERT, streakAlert),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
