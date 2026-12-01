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
