package com.omnidot.goals

import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
        val inRange = goals.withIndex().filter { (_, g) -> g.countsOn(date, past) }
        if (inRange.isEmpty()) return null
        val colors = inRange.filter { (_, g) -> date in g.checkIns }
            .sortedBy { (_, g) -> g.checkInAt[date] ?: Long.MIN_VALUE }
            .map { (i, g) -> GoalPalette.colorOf(g, i) }
        return DayFill(date, inRange.size, colors)
    }

    /** (days with at least one goal done, days with at least one goal) over the last [days] days, including today. */
    fun showedUp(goals: List<Goal>, today: LocalDate, days: Int = 21): Pair<Int, Int> {
        var withGoals = 0
        var withCheckIns = 0
        for (offset in 0 until days) {
            val date = today.minusDays(offset.toLong())
            var hasGoal = false
            for (goal in goals) {
                if (!goal.countsOn(date, offset > 0)) continue
                hasGoal = true
                if (date in goal.checkIns) {
                    withCheckIns++
                    break
                }
            }
            if (hasGoal) withGoals++
        }
        return withCheckIns to withGoals
    }

    /**
     * Consecutive days, ending today or yesterday, on which at least one goal was checked in. A day with no goal in
     * range neither counts nor breaks the streak; a day with goals and no check-in does. An empty today is not a break.
     */
    fun dayStreak(goals: List<Goal>, today: LocalDate): Int {
        val earliest = goals.minOfOrNull { it.startDate } ?: return 0
        var count = 0
        var date = today
        while (!date.isBefore(earliest)) {
            val counted = goals.filter { it.countsOn(date, date.isBefore(today)) }
            if (counted.isNotEmpty()) {
                if (counted.any { date in it.checkIns }) count++
                else if (date != today) break
            }
            date = date.minusDays(1)
        }
        return count
    }

    /**
     * Whether [this] goal is part of [date]'s fill. An archived goal only counts on past days, and only up to its
     * last check-in (or its end date, if earlier): archiving must not leave every later day looking unfinished.
     */
    private fun Goal.countsOn(date: LocalDate, past: Boolean): Boolean {
        if (date.isBefore(startDate)) return false
        val end = if (archived) {
            if (!past) return false
            val last = checkIns.maxOrNull() ?: return false
            if (endDate != null && endDate.isBefore(last)) endDate else last
        } else endDate
        return end == null || !date.isAfter(end)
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
