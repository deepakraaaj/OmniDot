package com.omnidot.goals

import java.time.LocalDate

object GoalListOps {
    fun upsert(list: List<Goal>, goal: Goal): List<Goal> =
        if (list.any { it.id == goal.id }) list.map { if (it.id == goal.id) goal else it } else list + goal

    /**
     * Saves an edited goal without its check-ins: an editor holds a copy from when it opened, and a check-in made
     * since (widget, notification, script) must survive the save. A goal not in [list] is added as is.
     */
    fun mergeEdit(list: List<Goal>, edited: Goal): List<Goal> {
        val stored = list.firstOrNull { it.id == edited.id } ?: return list + edited
        return upsert(list, edited.copy(checkIns = stored.checkIns, checkInAt = stored.checkInAt))
    }

    fun remove(list: List<Goal>, id: String): List<Goal> = list.filterNot { it.id == id }

    fun setCheckIn(list: List<Goal>, id: String, date: LocalDate, done: Boolean, today: LocalDate, at: Long = System.currentTimeMillis()): List<Goal> =
        list.map { if (it.id == id) it.withCheckIn(date, done, today, at) else it }

    fun toggle(list: List<Goal>, id: String, date: LocalDate, today: LocalDate, at: Long = System.currentTimeMillis()): List<Goal> =
        list.map { if (it.id == id) it.toggle(date, today, at) else it }
}
