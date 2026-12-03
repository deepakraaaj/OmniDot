package com.omnidot.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.widget.RemoteViewsCompat
import com.omnidot.MainActivity
import com.omnidot.R
import com.omnidot.core.MatrixSyncWorker
import com.omnidot.core.WallpaperRefresher
import com.omnidot.goals.GoalRepository
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import com.omnidot.vessel.bitmap
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val INK = 0xFFF1ECE6.toInt()
private const val INK_DONE = 0x80F1ECE6.toInt()
private const val INK_FAINT = 0x59F1ECE6
private const val VESSEL_DP = 56f

/**
 * Today's goals as a scrolling checklist; tapping a row checks it in (or out) for today, and its note icon opens
 * today's note in [WidgetNoteActivity].
 * Plain RemoteViews, not Glance: a collection row's tap reaches [ChecklistToggleReceiver] as a broadcast (a pending
 * intent template plus a fill-in intent per row), so no activity opens and the launcher does not flicker.
 */
class ChecklistWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = render(context, appWidgetIds)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        render(context, intArrayOf(appWidgetId))

    override fun onEnabled(context: Context) {
        MatrixSyncWorker.scheduleNext(context)
    }

    override fun onDisabled(context: Context) = stopMidnightChainIfUnused(context, goAsync())

    private fun render(context: Context, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                update(context, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val REQ_TOGGLE = 1
        private const val REQ_OPEN = 2

        // Renders run one at a time and read the goals inside the lock, so a later render never draws older data.
        private val lock = Mutex()

        fun placedIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, ChecklistWidgetReceiver::class.java))

        /** Redraws every placed checklist from one fresh read of the goals. Never throws. */
        suspend fun updateAll(context: Context) = update(context, placedIds(context))

        private suspend fun update(context: Context, ids: IntArray) {
            if (ids.isEmpty()) return
            runCatching {
                lock.withLock {
                    val snapshot = WidgetRefresher.load(context)
                    val model = WidgetModel.from(snapshot.goals, snapshot.today)
                    val manager = AppWidgetManager.getInstance(context)
                    for (id in ids) {
                        runCatching { manager.updateAppWidget(id, views(context, manager, id, model, snapshot.look)) }
                    }
                }
            }
        }

        private fun views(context: Context, manager: AppWidgetManager, id: Int, model: WidgetModel, look: VesselLook): RemoteViews {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // The launcher picks the layout for the current size itself, so a resize needs no new update.
                return RemoteViews(
                    mapOf(
                        SizeF(110f, 110f) to layout(context, id, model, look, vessel = false),
                        SizeF(VESSEL_MIN_WIDTH_DP, 110f) to layout(context, id, model, look, vessel = true),
                    ),
                )
            }
            // Before Android 12 the launcher reports the size in the options; portrait width is the minimum width.
            val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            return layout(context, id, model, look, vessel = width == 0 || checklistShowsVessel(width.toFloat()))
        }

        private fun layout(context: Context, id: Int, model: WidgetModel, look: VesselLook, vessel: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_checklist)
            val openApp = PendingIntent.getActivity(
                context,
                REQ_OPEN,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN_TAB, "goals")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.header, openApp)
            views.setOnClickPendingIntent(R.id.empty, openApp)
            views.setEmptyView(R.id.list, R.id.empty)

            val fill = model.fill
            if (fill == null) {
                views.setViewVisibility(R.id.header, View.GONE)
                views.setTextViewText(R.id.empty, model.title)
            } else {
                views.setViewVisibility(R.id.header, View.VISIBLE)
                views.setTextViewText(R.id.count, model.title)
                views.setTextViewText(R.id.line, model.line)
                if (vessel) {
                    val px = (VESSEL_DP * context.resources.displayMetrics.density).toInt()
                    views.setImageViewBitmap(R.id.vessel, VesselPainter(look.shape, look.variant).bitmap(px, px, fill, VesselStyle(detailed = true)))
                    views.setContentDescription(R.id.vessel, model.title)
                    views.setViewVisibility(R.id.vessel, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.vessel, View.GONE)
                }
            }

            // Fill-in intents need a mutable template (the row adds its goal id to it).
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            views.setPendingIntentTemplate(
                R.id.list,
                PendingIntent.getBroadcast(
                    context,
                    REQ_TOGGLE,
                    Intent(context, ChecklistToggleReceiver::class.java).setAction(ChecklistToggleReceiver.ACTION_TOGGLE),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                ),
            )
            val items = RemoteViewsCompat.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            val itemIds = checklistItemIds(model.goals.map { it.id })
            model.goals.forEachIndexed { i, goal -> items.addItem(itemIds[i], row(context, goal)) }
            RemoteViewsCompat.setRemoteAdapter(context, views, id, R.id.list, items.build())
            return views
        }

        private fun row(context: Context, goal: WidgetGoal): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_checklist_row)
            row.setImageViewResource(R.id.check, if (goal.done) R.drawable.widget_check_on else R.drawable.widget_check_off)
            row.setInt(R.id.check, "setColorFilter", goal.color)
            row.setViewVisibility(R.id.tick, if (goal.done) View.VISIBLE else View.GONE)
            val title = SpannableString(goal.title)
            if (goal.done) title.setSpan(StrikethroughSpan(), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            row.setTextViewText(R.id.title, title)
            row.setTextColor(R.id.title, if (goal.done) INK_DONE else INK)
            row.setContentDescription(R.id.row, if (goal.done) "${goal.title}, done today" else goal.title)
            row.setOnClickFillInIntent(R.id.row, Intent().putExtra(ChecklistToggleReceiver.EXTRA_GOAL_ID, goal.id))
            // The note icon shares the list's one broadcast template; the receiver opens the pop-up for it.
            row.setInt(R.id.note, "setColorFilter", if (goal.hasNote) goal.color else INK_FAINT)
            row.setContentDescription(R.id.note, if (goal.hasNote) "Edit today's note on ${goal.title}" else "Add a note to ${goal.title}")
            row.setOnClickFillInIntent(
                R.id.note,
                Intent().putExtra(ChecklistToggleReceiver.EXTRA_GOAL_ID, goal.id).putExtra(ChecklistToggleReceiver.EXTRA_NOTE, true),
            )
            return row
        }
    }
}

/**
 * A checklist row tap: checks the goal in (or out) for today, redraws every widget at once (the user is looking at
 * this one), then the slower lock screen. A note icon tap opens [WidgetNoteActivity] instead, straight from
 * [onReceive]: the user's widget tap lets the app start an activity for a short while, and a tick never opens one, so
 * ticking cannot flicker. Not exported: only the widget's own pending intent reaches it.
 */
class ChecklistToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return
        val goalId = intent.getStringExtra(EXTRA_GOAL_ID) ?: return
        if (intent.getBooleanExtra(EXTRA_NOTE, false)) {
            context.startActivity(WidgetNoteActivity.intent(context, goalId))
            return
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                GoalRepository(context).toggle(goalId, LocalDate.now())
                // The checklist is redrawn first within this refresh, without the burst wait.
                WidgetRefresher.refresh(context, now = true)
                runCatching { WallpaperRefresher.refreshIfEnabled(context) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.omnidot.widget.CHECKLIST_TOGGLE"
        const val EXTRA_GOAL_ID = "goal_id"
        const val EXTRA_NOTE = "note"
    }
}
