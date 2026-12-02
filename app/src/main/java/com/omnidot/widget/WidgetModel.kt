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
import kotlin.math.sqrt

/** One checklist row: the goal's full title (the row ellipsizes it), its colour and whether it is done today. */
data class WidgetGoal(val id: String, val title: String, val color: Int, val done: Boolean)

/** What the home-screen widget shows for today: the vessel fill, its copy and one checklist row per active goal, in goal order. */
data class WidgetModel(val fill: DayFill?, val title: String, val line: String, val goals: List<WidgetGoal>) {
    companion object {
        fun from(goals: List<Goal>, today: LocalDate): WidgetModel {
            val fill = GoalDays.dayFill(today, goals, today)
                ?: return WidgetModel(null, VesselCopy.emptyState(goals.any { !it.archived }), "", emptyList())
            val rows = goals.withIndex()
                .filter { (_, g) -> g.activeOn(today) }
                .map { (i, g) -> WidgetGoal(g.id, g.title, GoalPalette.colorOf(g, i), today in g.checkIns) }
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

enum class ChecklistLayout { COMPACT, WIDE, TALL }

/** The checklist widget's layout for a [widthDp] x [heightDp] size. Every layout shows the list; only wide ones add the vessel. */
fun checklistLayout(widthDp: Float, heightDp: Float): ChecklistLayout = when {
    widthDp >= 250f && heightDp >= 180f -> ChecklistLayout.TALL
    widthDp >= 250f -> ChecklistLayout.WIDE
    else -> ChecklistLayout.COMPACT
}

data class VesselLook(val shape: VesselShape, val variant: ProfileVariant)

/** Everything the widgets draw from: the goals, the vessel look and the day. */
data class WidgetSnapshot(val goals: List<Goal>, val look: VesselLook, val today: LocalDate) {
    companion object {
        /** Widgets redraw only when what they would draw changes (or nothing has been drawn in this process yet). */
        fun needsRedraw(shown: WidgetSnapshot?, next: WidgetSnapshot): Boolean = shown != next
    }
}

/** One line of the checklist widget: a goal, or the last line saying how many more goals did not fit. */
sealed interface ChecklistItem {
    data class Goal(val goal: WidgetGoal) : ChecklistItem
    data class More(val count: Int) : ChecklistItem
}

/** A Glance Column holds at most 10 children. */
const val MAX_CHECKLIST_ROWS = 10

/** How many 40 dp rows fit in [heightDp], at most [MAX_CHECKLIST_ROWS]. */
fun rowsThatFit(heightDp: Float, rowDp: Float = 40f): Int =
    if (heightDp <= 0f) 0 else (heightDp / rowDp).toInt().coerceAtMost(MAX_CHECKLIST_ROWS)

/** [goals] in their order, fitted to [capacity] rows: all of them, or the first ones and a "+N more" last row. */
fun checklistRows(goals: List<WidgetGoal>, capacity: Int): List<ChecklistItem> = when {
    capacity <= 0 -> emptyList()
    goals.size <= capacity -> goals.map { ChecklistItem.Goal(it) }
    else -> goals.take(capacity - 1).map { ChecklistItem.Goal(it) } + ChecklistItem.More(goals.size - (capacity - 1))
}
