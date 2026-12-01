package com.omnidot.widget

import android.content.Context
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
}
