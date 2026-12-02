package com.omnidot.widget

import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.VesselCopy
import java.time.LocalDate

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
