package com.omnidot.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException

object WidgetRefresher {
    /** Redraws every placed day-vessel widget. Never throws: a widget failure must not break the caller's change. */
    suspend fun refresh(context: Context) {
        try {
            DayVesselWidget().updateAll(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    /** How many day-vessel widgets are on the home screen; 0 when that cannot be read. */
    suspend fun placedCount(context: Context): Int =
        try {
            GlanceAppWidgetManager(context).getGlanceIds(DayVesselWidget::class.java).size
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            0
        }
}
