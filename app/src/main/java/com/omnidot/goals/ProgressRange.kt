package com.omnidot.goals

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class ProgressView { DAY, WEEK, MONTH }

object ProgressRange {
    /** Monday to Sunday of the week containing [today]. */
    fun week(today: LocalDate): List<LocalDate> {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0L until 7L).map { monday.plusDays(it) }
    }

    /** Every day of [today]'s month, with leading nulls so the first day lands under its weekday (Monday first). */
    fun month(today: LocalDate): List<LocalDate?> {
        val first = today.withDayOfMonth(1)
        val padding = List<LocalDate?>(first.dayOfWeek.value - 1) { null }
        return padding + (1..today.lengthOfMonth()).map { first.withDayOfMonth(it) }
    }
}
