package com.omnidot.goals

import java.time.LocalDate

data class Celebration(
    val goalId: String,
    val day: LocalDate,
    val dayComplete: Boolean,
    val streakBefore: Int,
    val streakAfter: Int,
)

object CelebrationRules {
    /** A celebration only when this check-in newly ticked [day] for [goalId]; undo and unknown goals give null. */
    fun after(before: List<Goal>, after: List<Goal>, goalId: String, day: LocalDate, today: LocalDate): Celebration? {
        val was = before.firstOrNull { it.id == goalId } ?: return null
        val now = after.firstOrNull { it.id == goalId } ?: return null
        if (day in was.checkIns || day !in now.checkIns) return null
        return Celebration(
            goalId = goalId,
            day = day,
            dayComplete = GoalDays.dayFill(day, after, today)?.isFull == true,
            streakBefore = GoalDays.dayStreak(before, today),
            streakAfter = GoalDays.dayStreak(after, today),
        )
    }
}
