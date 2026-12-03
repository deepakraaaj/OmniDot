package com.omnidot.goals

import java.time.LocalDate

object GoalListOps {
    fun upsert(list: List<Goal>, goal: Goal): List<Goal> =
        if (list.any { it.id == goal.id }) list.map { if (it.id == goal.id) goal else it } else list + goal

    /**
     * Saves an edited goal without its check-ins: an editor holds a copy from when it opened, and a check-in made
     * since (widget, notification, script) must survive the save. Day notes are kept the same way. A goal not in
     * [list] is added as is.
     */
    fun mergeEdit(list: List<Goal>, edited: Goal): List<Goal> {
        val stored = list.firstOrNull { it.id == edited.id } ?: return list + edited
        return upsert(list, edited.copy(checkIns = stored.checkIns, checkInAt = stored.checkInAt, dayNotes = stored.dayNotes))
    }

    /** Moves the start of each goal in [ids] back to [date]; goals already started by then are left alone. */
    fun startFrom(list: List<Goal>, ids: Set<String>, date: LocalDate): List<Goal> =
        list.map { if (it.id in ids && date.isBefore(it.startDate)) it.copy(startDate = date) else it }

    fun setDayNote(list: List<Goal>, id: String, date: LocalDate, text: String, today: LocalDate): List<Goal> =
        list.map { if (it.id == id) it.withDayNote(date, text, today) else it }

    fun remove(list: List<Goal>, id: String): List<Goal> = list.filterNot { it.id == id }

    fun setCheckIn(list: List<Goal>, id: String, date: LocalDate, done: Boolean, today: LocalDate, at: Long = System.currentTimeMillis()): List<Goal> =
        list.map { if (it.id == id) it.withCheckIn(date, done, today, at) else it }

    fun toggle(list: List<Goal>, id: String, date: LocalDate, today: LocalDate, at: Long = System.currentTimeMillis()): List<Goal> =
        list.map { if (it.id == id) it.toggle(date, today, at) else it }
}
