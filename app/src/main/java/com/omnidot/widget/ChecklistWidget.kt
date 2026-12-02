package com.omnidot.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.R
import com.omnidot.core.WallpaperRefresher
import com.omnidot.goals.GoalRepository
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import com.omnidot.vessel.bitmap
import java.time.LocalDate

private val VESSEL = 72.dp
private val ROW_HEIGHT = 40.dp
private val CHECK = 22.dp

private val InkDone = Color(0x80F1ECE6)

// Space above the rows in each layout: the padding plus the count line (and the vessel header when tall).
private val COUNT_LINE = 20.dp
private val TALL_HEADER = VESSEL + 6.dp

/**
 * Today's goals as a checklist; tapping a row checks it in (or out) for today. Every size shows the rows.
 * Rows are plain children, not a lazy list: Glance sends a tap inside a lazy list through an activity trampoline,
 * which flashes a window open and shut on some launchers; a plain child's tap is a direct broadcast.
 */
class ChecklistWidget : GlanceAppWidget() {
    // Exact: the real size decides how many rows fit.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideState(context, { goals, today -> WidgetModel.from(goals, today) }) { state ->
            Content(context, state)
        }
    }

    @Composable
    private fun Content(context: Context, state: WidgetState<WidgetModel>) {
        val model = state.data
        val openApp = openGoals(context)
        val fill = model.fill
        if (fill == null) {
            EmptyLayout(model.title, openApp)
            return
        }
        val size = LocalSize.current
        val layout = checklistLayout(size.width.value, size.height.value)
        if (layout == ChecklistLayout.COMPACT) {
            CompactLayout(model, rowsThatFit((size.height - WidgetPadding * 2 - COUNT_LINE).value), openApp)
            return
        }
        val px = (VESSEL.value * context.resources.displayMetrics.density).toInt()
        val image = remember(fill, state.look, px) {
            VesselPainter(state.look.shape, state.look.variant).bitmap(px, px, fill, VesselStyle(detailed = true))
        }
        if (layout == ChecklistLayout.TALL) {
            TallLayout(model, image, rowsThatFit((size.height - WidgetPadding * 2 - TALL_HEADER).value), openApp)
        } else {
            WideLayout(model, image, rowsThatFit((size.height - WidgetPadding * 2 - COUNT_LINE).value), openApp)
        }
    }

    /** Narrow: no vessel, just the count above the list. */
    @Composable
    private fun CompactLayout(model: WidgetModel, capacity: Int, openApp: Action) {
        Column(modifier = widgetRoot()) {
            Text(
                model.title,
                style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth().clickable(openApp),
            )
            Checklist(checklistRows(model.goals, capacity), openApp, GlanceModifier.fillMaxWidth().defaultWeight())
        }
    }

    /** Vessel on the left; the count above a scrollable checklist on the right. */
    @Composable
    private fun WideLayout(model: WidgetModel, image: Bitmap, capacity: Int, openApp: Action) {
        Row(modifier = widgetRoot()) {
            Image(
                ImageProvider(image),
                contentDescription = model.title,
                modifier = GlanceModifier.size(VESSEL).clickable(openApp),
            )
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                Text(
                    model.title,
                    style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    modifier = GlanceModifier.clickable(openApp),
                )
                Checklist(checklistRows(model.goals, capacity), openApp, GlanceModifier.fillMaxWidth().defaultWeight())
            }
        }
    }

    /** Vessel, count and line on top; the full-width scrollable checklist below. */
    @Composable
    private fun TallLayout(model: WidgetModel, image: Bitmap, capacity: Int, openApp: Action) {
        Column(modifier = widgetRoot()) {
            Row(modifier = GlanceModifier.fillMaxWidth().clickable(openApp), verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(image), contentDescription = model.title, modifier = GlanceModifier.size(VESSEL))
                Spacer(GlanceModifier.width(12.dp))
                Column {
                    Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    Text(model.line, style = TextStyle(color = ColorProvider(InkDim), fontSize = 12.sp), maxLines = 2)
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            Checklist(checklistRows(model.goals, capacity), openApp, GlanceModifier.fillMaxWidth().defaultWeight())
        }
    }

    /** The rows that fit, in goal order (ticking never moves a row); a last "+N more" row opens the app. */
    @Composable
    private fun Checklist(rows: List<ChecklistItem>, openApp: Action, modifier: GlanceModifier) {
        Column(modifier = modifier) {
            rows.forEach { row ->
                when (row) {
                    is ChecklistItem.Goal -> ChecklistRow(row.goal)
                    is ChecklistItem.More -> MoreRow(row.count, openApp)
                }
            }
        }
    }

    @Composable
    private fun MoreRow(count: Int, openApp: Action) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(ROW_HEIGHT).clickable(openApp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(GlanceModifier.width(CHECK + 10.dp))
            Text("+$count more", style = TextStyle(color = ColorProvider(InkDim), fontSize = 14.sp), maxLines = 1)
        }
    }

    @Composable
    private fun ChecklistRow(goal: WidgetGoal) {
        val tint = ColorFilter.tint(ColorProvider(Color(goal.color)))
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(ROW_HEIGHT)
                .clickable(actionRunCallback<ToggleGoalAction>(actionParametersOf(ToggleGoalAction.GoalId to goal.id))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = GlanceModifier.size(CHECK), contentAlignment = Alignment.Center) {
                if (goal.done) {
                    Image(ImageProvider(R.drawable.widget_check_on), contentDescription = null, modifier = GlanceModifier.size(CHECK), colorFilter = tint)
                    Image(ImageProvider(R.drawable.widget_check_tick), contentDescription = null, modifier = GlanceModifier.size(CHECK))
                } else {
                    Image(ImageProvider(R.drawable.widget_check_off), contentDescription = null, modifier = GlanceModifier.size(CHECK), colorFilter = tint)
                }
            }
            Spacer(GlanceModifier.width(10.dp))
            Text(
                goal.title,
                style = TextStyle(
                    color = ColorProvider(if (goal.done) InkDone else Ink),
                    fontSize = 14.sp,
                    textDecoration = if (goal.done) TextDecoration.LineThrough else TextDecoration.None,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
        }
    }
}

/** A checklist row tap: checks the goal in (or out) for today, then redraws the lock screen and the widgets. */
class ToggleGoalAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[GoalId] ?: return
        GoalRepository(context).toggle(id, LocalDate.now())
        // Widgets first and at once (the user is looking at this one); the slower lock-screen render follows.
        WidgetRefresher.refresh(context, now = true)
        runCatching { WallpaperRefresher.refreshIfEnabled(context) }
    }

    companion object {
        val GoalId = ActionParameters.Key<String>("goal_id")
    }
}

class ChecklistWidgetReceiver : OmniWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ChecklistWidget()
}
