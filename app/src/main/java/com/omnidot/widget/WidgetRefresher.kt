package com.omnidot.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException

object WidgetRefresher {
    private fun widgets(): List<GlanceAppWidget> = listOf(ChecklistWidget(), TodayShapeWidget(), WeekWidget(), MonthWidget())

    /** Redraws every placed OmniDot widget, of every kind. Never throws: a widget failure must not break the caller's change. */
    suspend fun refresh(context: Context) {
        for (widget in widgets()) {
            try {
                widget.updateAll(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
    }

    /** How many OmniDot widgets, of any kind, are on the home screen; a kind that cannot be read counts 0. */
    suspend fun placedCount(context: Context): Int {
        val manager = GlanceAppWidgetManager(context)
        return widgets().sumOf { widget ->
            try {
                manager.getGlanceIds(widget.javaClass).size
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                0
            }
        }
    }
}
