package com.omnidot.widget

import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.VesselCopy
import java.time.LocalDate

data class WidgetGoal(val id: String, val label: String, val color: Int, val done: Boolean)

/** What the home-screen widget shows for today: the vessel fill, its copy and one chip per active goal. */
data class WidgetModel(val fill: DayFill?, val title: String, val line: String, val goals: List<WidgetGoal>) {
    companion object {
        private const val LABEL_MAX = 14

        fun from(goals: List<Goal>, today: LocalDate): WidgetModel {
            val fill = GoalDays.dayFill(today, goals, today)
                ?: return WidgetModel(null, VesselCopy.emptyState(goals.any { !it.archived }), "", emptyList())
            val chips = goals.withIndex()
                .filter { (_, g) -> g.activeOn(today) }
                .map { (i, g) -> WidgetGoal(g.id, shorten(g.title), GoalPalette.colorOf(g, i), today in g.checkIns) }
            return WidgetModel(fill, VesselCopy.count(fill), VesselCopy.line(fill), chips)
        }

        private fun shorten(title: String): String =
            if (title.length <= LABEL_MAX) title else title.take(LABEL_MAX) + "…"
    }
}

sealed interface ChipSlot {
    data class Chip(val goal: WidgetGoal) : ChipSlot
    data class More(val count: Int) : ChipSlot
}

/** Lays [goals] out in rows of [perRow], at most [maxRows] rows. When they do not all fit, the last slot says how many are left. */
fun chipRows(goals: List<WidgetGoal>, maxRows: Int, perRow: Int): List<List<ChipSlot>> {
    val capacity = maxRows.coerceAtLeast(0) * perRow
    if (capacity == 0) return emptyList()
    val slots: List<ChipSlot> = if (goals.size <= capacity) goals.map { ChipSlot.Chip(it) }
    else goals.take(capacity - 1).map { ChipSlot.Chip(it) } + ChipSlot.More(goals.size - (capacity - 1))
    return slots.chunked(perRow)
}
