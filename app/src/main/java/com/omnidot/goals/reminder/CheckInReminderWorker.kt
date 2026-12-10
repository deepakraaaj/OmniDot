package com.omnidot.goals.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalRepository
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class CheckInReminderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val preferences = PreferencesManager(applicationContext)
        val settings = preferences.current()
        if (!settings.reminderEnabled) return Result.success()
        val streakAlert = inputData.getBoolean(KEY_STREAK_ALERT, false)
        // The reminder run reschedules both the next reminder and the streak nudge; the nudge run only posts.
        if (!streakAlert) schedule(applicationContext, settings.reminderMinuteOfDay)
        val today = LocalDate.now()
        // A nudge deferred past midnight must not claim a streak "ends tonight" for the new day.
        if (streakAlert && !ReminderSchedule.isAlertDay(inputData.getLong(KEY_TARGET_DAY, NO_TARGET_DAY), today)) return Result.success()
        // A run a few seconds early (clock adjustments) reschedules for later today; never alert twice.
        if (!streakAlert && !ReminderSchedule.shouldNotify(settings.reminderLastNotifiedDay, today)) return Result.success()
        val goals = GoalRepository(applicationContext).current()
        val pending = ReminderSchedule.pendingToday(goals, today)
        if (pending.isNotEmpty()) {
            val streak = GoalDays.dayStreak(goals, today)
            val anyDoneToday = goals.any { it.activeOn(today) && today in it.checkIns }
            if (streakAlert) {
                if (StreakRisk.shouldNudge(streak, anyDoneToday, settings.reminderEnabled)) {
                    CheckInNotifier.show(applicationContext, goals, today, streak, anyDoneToday, streakAlert = true)
                }
            } else {
                CheckInNotifier.show(applicationContext, goals, today, streak, anyDoneToday)
                preferences.setReminderLastNotified(today)
            }
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK = "omnidot_checkin_reminder"
        private const val UNIQUE_STREAK_WORK = "omnidot_streak_alert"
        private const val KEY_STREAK_ALERT = "streak_alert"
        private const val KEY_TARGET_DAY = "target_epoch_day"
        private const val NO_TARGET_DAY = Long.MIN_VALUE

        fun schedule(context: Context, minuteOfDay: Int, now: ZonedDateTime = ZonedDateTime.now()) {
            val workManager = WorkManager.getInstance(context)
            val delay = ReminderSchedule.delayUntilNext(now, minuteOfDay)
            val request = OneTimeWorkRequestBuilder<CheckInReminderWorker>()
                .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.REPLACE, request)
            val alertDelay = ReminderSchedule.streakAlertDelay(now, minuteOfDay)
            if (alertDelay == null) {
                workManager.cancelUniqueWork(UNIQUE_STREAK_WORK)
            } else {
                val alert = OneTimeWorkRequestBuilder<CheckInReminderWorker>()
                    .setInitialDelay(alertDelay.toMillis(), TimeUnit.MILLISECONDS)
                    .setInputData(
                        Data.Builder().putBoolean(KEY_STREAK_ALERT, true)
                            .putLong(KEY_TARGET_DAY, now.plus(alertDelay).toLocalDate().toEpochDay()).build(),
                    )
                    .build()
                workManager.enqueueUniqueWork(UNIQUE_STREAK_WORK, ExistingWorkPolicy.REPLACE, alert)
            }
        }

        fun cancel(context: Context) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(UNIQUE_WORK)
            workManager.cancelUniqueWork(UNIQUE_STREAK_WORK)
        }
    }
}
