package com.omnidot.goals.reminder

import com.omnidot.goals.Goal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object ReminderSchedule {
    fun delayUntilNext(now: ZonedDateTime, minuteOfDay: Int): Duration {
        val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
        var next = now.toLocalDate().atTime(time).atZone(now.zone)
        if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
        return Duration.between(now, next)
    }

    /** Delay until the streak-at-risk nudge (two hours after the reminder), or null when it would be too late. */
    fun streakAlertDelay(now: ZonedDateTime, minuteOfDay: Int): Duration? {
        val at = StreakRisk.time(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)) ?: return null
        return delayUntilNext(now, at.hour * 60 + at.minute)
    }

    fun pendingToday(goals: List<Goal>, today: LocalDate): List<Goal> =
        goals.filter { it.activeOn(today) && today !in it.checkIns }

    /** The nudge only fires on the day it was scheduled for; [targetEpochDay] is absent (Long.MIN_VALUE) for old work. */
    fun isAlertDay(targetEpochDay: Long, today: LocalDate): Boolean =
        targetEpochDay == Long.MIN_VALUE || targetEpochDay == today.toEpochDay()

    fun shouldNotify(lastNotifiedEpochDay: Long?, today: LocalDate): Boolean =
        lastNotifiedEpochDay != today.toEpochDay()
}
