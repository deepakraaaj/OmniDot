package com.omnidot.widget

import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.ProgressRange
import com.omnidot.goals.VesselCopy
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselShape
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

/** One checklist row: the goal's full title (the row ellipsizes it), its colour, whether it is done today and has a note today. */
data class WidgetGoal(val id: String, val title: String, val color: Int, val done: Boolean, val hasNote: Boolean = false)

/** What the home-screen widget shows for today: the vessel fill, its copy and one checklist row per active goal, in goal order. */
data class WidgetModel(val fill: DayFill?, val title: String, val line: String, val goals: List<WidgetGoal>) {
    companion object {
        fun from(goals: List<Goal>, today: LocalDate): WidgetModel {
            val fill = GoalDays.dayFill(today, goals, today)
                ?: return WidgetModel(null, VesselCopy.emptyState(goals.any { !it.archived }), "", emptyList())
            val rows = goals.withIndex()
                .filter { (_, g) -> g.activeOn(today) }
                .map { (i, g) -> WidgetGoal(g.id, g.title, GoalPalette.colorOf(g, i), today in g.checkIns, today in g.dayNotes) }
            return WidgetModel(fill, VesselCopy.count(fill), VesselCopy.line(fill), rows)
        }
    }
}

/** One day of the week or month widget; [fill] is null for future days and days with no goal. */
data class PeriodDay(val date: LocalDate, val fill: DayFill?)

/**
 * The week or month widget: [cells] in a Monday-first grid (null cells pad the month's first row),
 * [showedUp] days with at least one goal done, out of [withGoals] days that had a goal so far.
 */
data class PeriodModel(val cells: List<PeriodDay?>, val showedUp: Int, val withGoals: Int) {
    /** "5 of 7 days showed up", or [empty] when no day so far had a goal. */
    fun summary(empty: String): String = when (withGoals) {
        0 -> empty
        1 -> "$showedUp of 1 day showed up"
        else -> "$showedUp of $withGoals days showed up"
    }

    companion object {
        fun week(goals: List<Goal>, today: LocalDate): PeriodModel = of(ProgressRange.week(today), goals, today)

        fun month(goals: List<Goal>, today: LocalDate): PeriodModel = of(ProgressRange.month(today), goals, today)

        private fun of(dates: List<LocalDate?>, goals: List<Goal>, today: LocalDate): PeriodModel {
            val cells = dates.map { date -> date?.let { PeriodDay(it, GoalDays.dayFill(it, goals, today)) } }
            val fills = cells.mapNotNull { it?.fill }
            return PeriodModel(cells, fills.count { it.done > 0 }, fills.size)
        }

        /** "December 2026". */
        fun monthTitle(today: LocalDate, locale: Locale = Locale.getDefault()): String =
            "${today.month.getDisplayName(TextStyle.FULL, locale)} ${today.year}"
    }
}

/**
 * Pixels per dp for a [widthDp] x [heightDp] widget bitmap: the screen [density], lowered when the bitmap would
 * exceed [maxPixels] (widget bitmaps travel to the launcher, so they must stay small).
 */
fun bitmapScale(widthDp: Float, heightDp: Float, density: Float, maxPixels: Int = 250_000): Float {
    val area = widthDp * heightDp
    if (area <= 0f) return density
    return minOf(density, sqrt(maxPixels / area))
}

/** Below this width the checklist drops the vessel and keeps the count and the list. */
const val VESSEL_MIN_WIDTH_DP = 250f

fun checklistShowsVessel(widthDp: Float): Boolean = widthDp >= VESSEL_MIN_WIDTH_DP

data class VesselLook(val shape: VesselShape, val variant: ProfileVariant)

/** Everything the widgets draw from: the goals, the vessel look and the day. */
data class WidgetSnapshot(val goals: List<Goal>, val look: VesselLook, val today: LocalDate) {
    companion object {
        /** Widgets redraw only when what they would draw changes (or nothing has been drawn in this process yet). */
        fun needsRedraw(shown: WidgetSnapshot?, next: WidgetSnapshot): Boolean = shown != next
    }
}

/**
 * A list item id for each goal id, stable across redraws and distinct within [goalIds]: a UUID's high 64 bits,
 * otherwise a 64-bit FNV-1a hash of the id; a clash takes the next free number.
 */
fun checklistItemIds(goalIds: List<String>): List<Long> {
    val used = HashSet<Long>()
    return goalIds.map { id ->
        var n = uuidHigh(id) ?: fnv64(id)
        while (!used.add(n)) n++
        n
    }
}

private fun uuidHigh(id: String): Long? =
    if (id.length == 36) runCatching { UUID.fromString(id).mostSignificantBits }.getOrNull() else null

private fun fnv64(s: String): Long {
    var h = -0x340d631b7bdddcdbL
    for (c in s) {
        h = h xor c.code.toLong()
        h *= 0x100000001b3L
    }
    return h
}
