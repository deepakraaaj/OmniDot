package com.omnidot.goals

import java.time.LocalDate
import java.time.temporal.ChronoUnit

sealed interface DayState {
    data class Achieved(val tier: GoalTier) : DayState
    data object Missed : DayState
    data object NoGoal : DayState
    data object TodayPending : DayState
    data object Future : DayState
}

data class DayFill(val date: LocalDate, val active: Int, val colors: List<Int>) {
    val done: Int get() = colors.size
    val fraction: Float get() = if (active == 0) 0f else done.toFloat() / active
    val isFull: Boolean get() = active > 0 && done >= active
}

object GoalDays {
    /** How full [date] is: goals checked in over goals in range. Null for future days and days with no goal. */
    fun dayFill(date: LocalDate, goals: List<Goal>, today: LocalDate): DayFill? {
        if (date.isAfter(today)) return null
        val past = date.isBefore(today)
        val inRange = goals.withIndex().filter { (_, g) ->
            (past || !g.archived) && !date.isBefore(g.startDate) && (g.endDate == null || !date.isAfter(g.endDate))
        }
        if (inRange.isEmpty()) return null
        val colors = inRange.filter { (_, g) -> date in g.checkIns }
            .sortedBy { (_, g) -> g.checkInAt[date] ?: Long.MIN_VALUE }
            .map { (i, g) -> GoalPalette.colorOf(g, i) }
        return DayFill(date, inRange.size, colors)
    }

    /** (days with at least one goal done, days with at least one goal) over the last [days] days, including today. */
    fun showedUp(goals: List<Goal>, today: LocalDate, days: Int = 21): Pair<Int, Int> {
        val fills = (0 until days).mapNotNull { dayFill(today.minusDays(it.toLong()), goals, today) }
        return fills.count { it.done > 0 } to fills.size
    }

    fun dayState(date: LocalDate, goals: List<Goal>, today: LocalDate): DayState {
        if (date.isAfter(today)) return DayState.Future
        val active = goals.filter { it.activeOn(date) }
        if (active.isEmpty()) return DayState.NoGoal
        val best = active.filter { date in it.checkIns }.maxByOrNull { it.tier.rank }
        return when {
            best != null -> DayState.Achieved(best.tier)
            date == today -> DayState.TodayPending
            else -> DayState.Missed
        }
    }

    fun currentStreak(goal: Goal, today: LocalDate): Int {
        var day = if (today in goal.checkIns) today else today.minusDays(1)
        var count = 0
        while (day in goal.checkIns && goal.activeOn(day)) {
            count++
            day = day.minusDays(1)
        }
        return count
    }

    /** (achieved days, elapsed active days) up to and including today. */
    fun progress(goal: Goal, today: LocalDate): Pair<Int, Int> {
        if (today.isBefore(goal.startDate)) return 0 to 0
        val last = goal.endDate?.takeIf { it.isBefore(today) } ?: today
        val elapsed = ChronoUnit.DAYS.between(goal.startDate, last).toInt() + 1
        val achieved = goal.checkIns.count { !it.isBefore(goal.startDate) && !it.isAfter(last) }
        return achieved to elapsed
    }
}
