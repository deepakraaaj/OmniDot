package com.omnidot.goals

import java.time.LocalDate

enum class GoalTier(val rank: Int, val label: String, val defaultEmoji: String) {
    SMALL(1, "Small", "🌱"),
    MEDIUM(2, "Medium", "🌊"),
    BIG(3, "Big", "⛰️");

    companion object {
        fun fromStored(value: String?): GoalTier = entries.firstOrNull { it.name == value } ?: SMALL
    }
}

data class Goal(
    val id: String,
    val title: String,
    val emoji: String,
    val tier: GoalTier,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val checkIns: Set<LocalDate>,
    val archived: Boolean = false,
    val color: Int? = null,
    val checkInAt: Map<LocalDate, Long> = emptyMap(),
    val icon: String? = null,
) {
    fun activeOn(date: LocalDate): Boolean =
        !archived && !date.isBefore(startDate) && (endDate == null || !date.isAfter(endDate))

    fun canCheckIn(date: LocalDate, today: LocalDate): Boolean = activeOn(date) && !date.isAfter(today)

    fun toggle(date: LocalDate, today: LocalDate, at: Long = System.currentTimeMillis()): Goal =
        withCheckIn(date, date !in checkIns, today, at)

    fun withCheckIn(date: LocalDate, done: Boolean, today: LocalDate, at: Long = System.currentTimeMillis()): Goal {
        if (!canCheckIn(date, today)) return this
        if (done && date in checkIns) return this
        return if (done) copy(checkIns = checkIns + date, checkInAt = checkInAt + (date to at))
        else copy(checkIns = checkIns - date, checkInAt = checkInAt - date)
    }
}
