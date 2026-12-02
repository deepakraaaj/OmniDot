package com.omnidot.goals

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

object VesselCopy {
    fun count(fill: DayFill): String =
        if (fill.isFull) "Full today" else "${fill.done} of ${fill.active} today"

    fun line(fill: DayFill): String {
        val done = fill.done
        val n = fill.active
        return when {
            done >= n -> "Every goal done today"
            done == 0 -> "A fresh start. Tap a goal when it's done"
            n - done == 1 -> "One more and you are full"
            done * 2 < n -> "A start. It counts"
            done * 2 == n -> "Halfway full. You showed up"
            else -> "Past halfway. Keep going"
        }
    }

    fun emptyState(hasAnyGoal: Boolean): String = if (hasAnyGoal) "Nothing planned today" else "Add a goal"

    /**
     * [done] days with a check-in, out of [of] days that had a goal, in a window of the last [days] days.
     * Days before any goal existed are not counted. Callers show nothing when [of] is 0.
     */
    fun showedUp(done: Int, of: Int, days: Int): String = when {
        of >= days -> "$done of the last $days days you showed up"
        of == 1 -> "$done of 1 day you showed up"
        else -> "$done of $of days you showed up"
    }

    /** Spoken label for one day in the week or month view, e.g. "Mon 30 Nov, 2 of 3". */
    fun dayCell(date: LocalDate, fill: DayFill?, today: LocalDate, locale: Locale = Locale.getDefault()): String {
        val day = "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, locale)}"
        val state = when {
            date.isAfter(today) -> "upcoming"
            fill == null -> "no goals"
            else -> "${fill.done} of ${fill.active}"
        }
        return "$day, $state"
    }
}
