package com.omnidot.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import com.omnidot.data.OmniDotPreferences
import com.omnidot.goals.GoalRepository
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import com.omnidot.vessel.bitmap
import java.time.LocalDate

private val SMALL = DpSize(110.dp, 110.dp)
private val WIDE = DpSize(250.dp, 110.dp)
private val TALL = DpSize(250.dp, 180.dp)
private val SMALL_VESSEL = 64.dp
private val LARGE_VESSEL = 72.dp
private val ROW_HEIGHT = 40.dp
private val CHECK = 22.dp

private val InkDone = Color(0x80F1ECE6)

/** Today's vessel with a checklist of today's goals; tapping a row checks it in (or out) for today. */
class ChecklistWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideGoalsContent(context) { goals, prefs ->
            Content(context, WidgetModel.from(goals, LocalDate.now()), prefs)
        }
    }

    @Composable
    private fun Content(context: Context, model: WidgetModel, prefs: OmniDotPreferences) {
        val size = LocalSize.current
        val wide = size.width >= WIDE.width
        val tall = wide && size.height >= TALL.height
        val openApp = openGoals(context)
        val root = widgetRoot()
        val fill = model.fill
        if (fill == null) {
            EmptyLayout(model.title, openApp)
            return
        }
        val vessel = if (wide) LARGE_VESSEL else SMALL_VESSEL
        val px = (vessel.value * context.resources.displayMetrics.density).toInt()
        val image = remember(fill, prefs.vesselShape, prefs.profileVariant, px) {
            VesselPainter(prefs.vesselShape, prefs.profileVariant)
                .bitmap(px, px, fill, VesselStyle(detailed = true))
        }
        when {
            tall -> TallLayout(root, model, image, openApp)
            wide -> WideLayout(root, model, image, openApp)
            else -> SmallLayout(root, model, image, vessel, openApp)
        }
    }

    @Composable
    private fun SmallLayout(root: GlanceModifier, model: WidgetModel, image: Bitmap, vessel: Dp, openApp: Action) {
        Column(
            modifier = root.clickable(openApp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(ImageProvider(image), contentDescription = model.title, modifier = GlanceModifier.size(vessel))
            Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 12.sp), maxLines = 1)
        }
    }

    /** Vessel on the left; the count above a scrollable checklist on the right. */
    @Composable
    private fun WideLayout(root: GlanceModifier, model: WidgetModel, image: Bitmap, openApp: Action) {
        Row(modifier = root) {
            Image(
                ImageProvider(image),
                contentDescription = model.title,
                modifier = GlanceModifier.size(LARGE_VESSEL).clickable(openApp),
            )
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                Text(
                    model.title,
                    style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    modifier = GlanceModifier.clickable(openApp),
                )
                Checklist(model.goals, GlanceModifier.fillMaxWidth().defaultWeight())
            }
        }
    }

    /** Vessel, count and line on top; the full-width scrollable checklist below. */
    @Composable
    private fun TallLayout(root: GlanceModifier, model: WidgetModel, image: Bitmap, openApp: Action) {
        Column(modifier = root) {
            Row(modifier = GlanceModifier.fillMaxWidth().clickable(openApp), verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(image), contentDescription = model.title, modifier = GlanceModifier.size(LARGE_VESSEL))
                Spacer(GlanceModifier.width(12.dp))
                Column {
                    Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    Text(model.line, style = TextStyle(color = ColorProvider(InkDim), fontSize = 12.sp), maxLines = 2)
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            Checklist(model.goals, GlanceModifier.fillMaxWidth().defaultWeight())
        }
    }

    /** One row per goal, in goal order (ticking never moves a row); tapping a row toggles that goal for today. */
    @Composable
    private fun Checklist(goals: List<WidgetGoal>, modifier: GlanceModifier) {
        LazyColumn(modifier = modifier) {
            items(goals, itemId = { it.id.hashCode().toLong() }) { goal -> ChecklistRow(goal) }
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
        runCatching { WallpaperRefresher.refreshIfEnabled(context) }
        WidgetRefresher.refresh(context)
    }

    companion object {
        val GoalId = ActionParameters.Key<String>("goal_id")
    }
}

class ChecklistWidgetReceiver : OmniWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ChecklistWidget()
}
