package com.omnidot.goals.reminder

import java.time.LocalTime

object StreakRisk {
    private val LATEST = LocalTime.of(22, 30)

    fun shouldNudge(streak: Int, anyDoneToday: Boolean, reminderEnabled: Boolean): Boolean =
        streak >= 2 && !anyDoneToday && reminderEnabled

    /** Two hours after the reminder, or null if that is later than 22:30 or wraps past midnight. */
    fun time(reminder: LocalTime): LocalTime? {
        val t = reminder.plusHours(2)
        return if (t.isBefore(reminder) || t.isAfter(LATEST)) null else t
    }
}
