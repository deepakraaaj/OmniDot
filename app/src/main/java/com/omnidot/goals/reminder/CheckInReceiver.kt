package com.omnidot.goals.reminder

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.omnidot.core.WallpaperRefresher
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalRepository
import com.omnidot.widget.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        val fromAlert = intent.getBooleanExtra(EXTRA_STREAK_ALERT, false)
        // The streak alert has done its job once anything is checked in or skipped.
        manager.cancel(CheckInNotifier.ALERT_NOTIFICATION_ID)
        if (action != ACTION_DONE) {
            manager.cancel(CheckInNotifier.NOTIFICATION_ID)
            return
        }
        val goalId = intent.getStringExtra(EXTRA_GOAL_ID) ?: return
        val day = LocalDate.ofEpochDay(intent.getLongExtra(EXTRA_EPOCH_DAY, LocalDate.now().toEpochDay()))
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = GoalRepository(context)
                repository.setCheckIn(goalId, day, done = true)
                val goals = repository.current()
                if (fromAlert || ReminderSchedule.pendingToday(goals, day).isEmpty()) {
                    manager.cancel(CheckInNotifier.NOTIFICATION_ID)
                } else {
                    CheckInNotifier.show(context, goals, day, GoalDays.dayStreak(goals, day), anyDoneToday = true, onlyAlertOnce = true)
                }
                WidgetRefresher.refresh(context)
                runCatching { WallpaperRefresher.refreshIfEnabled(context) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.omnidot.CHECKIN_DONE"
        const val ACTION_SKIP = "com.omnidot.CHECKIN_SKIP"
        const val EXTRA_GOAL_ID = "goal_id"
        const val EXTRA_EPOCH_DAY = "epoch_day"
        const val EXTRA_STREAK_ALERT = "streak_alert"
    }
}
