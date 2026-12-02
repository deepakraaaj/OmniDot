package com.omnidot.widget

import android.content.Context
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.GoalRepository
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

object WidgetRefresher {
    private const val BURST_MS = 150L

    /** Written to each widget's Glance state on every redraw, so the widget recomposes exactly once from [drawn]. */
    internal val Revision = longPreferencesKey("omnidot_revision")

    /** The last redraw: its revision (unique, increasing) and the snapshot every placed widget was told to draw. */
    @Volatile
    internal var drawn: Pair<Long, WidgetSnapshot>? = null
        private set

    private fun widgets(): List<GlanceAppWidget> = listOf(TodayShapeWidget(), WeekWidget(), MonthWidget())

    // Several callers often refresh for one change (the tap, the app, the lock screen path): one redraw serves them all.
    @Volatile
    private var appContext: Context? = null
    private val coalescer = RefreshCoalescer(wait = { delay(BURST_MS) }) { appContext?.let { redraw(it) } }

    /**
     * Redraws every placed OmniDot widget, of every kind, once, from a fresh snapshot read after the caller's write.
     * Skipped when that snapshot is what the widgets already show. Never throws: a widget failure must not break the
     * caller's change. [now] redraws without waiting for other requests (a tick on the widget itself).
     */
    suspend fun refresh(context: Context, now: Boolean = false) {
        appContext = context.applicationContext
        coalescer.request(now)
    }

    /** Reads the goals, the vessel look and today, as they are now. */
    internal suspend fun load(context: Context): WidgetSnapshot {
        val prefs = PreferencesManager(context).current()
        return WidgetSnapshot(
            GoalRepository(context).current(),
            VesselLook(prefs.vesselShape, prefs.profileVariant),
            LocalDate.now(),
        )
    }

    private suspend fun redraw(context: Context) {
        try {
            val snapshot = load(context)
            val before = drawn
            if (!WidgetSnapshot.needsRedraw(before?.second, snapshot)) return
            // Unique across process restarts too, so a widget's stored revision always changes.
            val rev = maxOf((before?.first ?: 0L) + 1, System.currentTimeMillis())
            drawn = rev to snapshot
            // The checklist (plain RemoteViews) first: it is the widget a tick usually comes from.
            ChecklistWidgetReceiver.updateAll(context)
            val manager = GlanceAppWidgetManager(context)
            for (widget in widgets()) {
                try {
                    for (id in manager.getGlanceIds(widget.javaClass)) {
                        updateAppWidgetState(context, id) { it[Revision] = rev }
                        widget.update(context, id)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    /** How many OmniDot widgets, of any kind, are on the home screen; a kind that cannot be read counts 0. */
    suspend fun placedCount(context: Context): Int {
        val manager = GlanceAppWidgetManager(context)
        val checklists = runCatching { ChecklistWidgetReceiver.placedIds(context).size }.getOrDefault(0)
        return checklists + widgets().sumOf { widget ->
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
