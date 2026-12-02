package com.omnidot.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.MainActivity
import com.omnidot.R
import com.omnidot.core.MatrixSyncPolicy
import com.omnidot.core.MatrixSyncWorker
import com.omnidot.core.WallpaperRefresher
import com.omnidot.data.OmniDotPreferences
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.GoalRepository
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import com.omnidot.vessel.bitmap
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val SMALL = DpSize(110.dp, 110.dp)
private val WIDE = DpSize(250.dp, 110.dp)
private val TALL = DpSize(250.dp, 180.dp)
private val SMALL_VESSEL = 64.dp
private val LARGE_VESSEL = 72.dp
private val PADDING = 12.dp
private val ROW_HEIGHT = 40.dp
private val CHECK = 22.dp

private val Background = Color(0xF0161412)
private val Ink = Color(0xFFF1ECE6)
private val InkDim = Color(0xB3F1ECE6)
private val InkDone = Color(0x80F1ECE6)

/** Today's vessel on the home screen, with a checklist of today's goals that checks them in for today. */
class DayVesselWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val goalsFlow = GoalRepository(context).goals
        val prefsFlow = PreferencesManager(context).preferences
        provideContent {
            val goals by goalsFlow.collectAsState(initial = null)
            val prefs by prefsFlow.collectAsState(initial = null)
            val loadedGoals = goals
            val loadedPrefs = prefs
            if (loadedGoals != null && loadedPrefs != null) {
                val model = WidgetModel.from(loadedGoals, LocalDate.now())
                Content(context, model, loadedPrefs)
            } else {
                Box(GlanceModifier.fillMaxSize().background(Background).cornerRadius(20.dp)) {}
            }
        }
    }

    @Composable
    private fun Content(context: Context, model: WidgetModel, prefs: OmniDotPreferences) {
        val size = LocalSize.current
        val wide = size.width >= WIDE.width
        val tall = wide && size.height >= TALL.height
        val openApp = actionStartActivity(
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "goals")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        val root = GlanceModifier.fillMaxSize().background(Background).cornerRadius(20.dp).padding(PADDING)
        val fill = model.fill
        if (fill == null) {
            EmptyLayout(root, model, openApp)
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

    /** No goal today: just the message, and a tap opens the app to add or plan one. */
    @Composable
    private fun EmptyLayout(root: GlanceModifier, model: WidgetModel, openApp: Action) {
        Box(modifier = root.clickable(openApp), contentAlignment = Alignment.Center) {
            Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp), maxLines = 2)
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

class DayVesselWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DayVesselWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        MatrixSyncWorker.scheduleNext(context)
    }

    /** The last widget is gone: stop the midnight chain unless the lock screen still needs it. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val automatic = PreferencesManager(context).current().automaticUpdates
                if (!MatrixSyncPolicy.shouldChain(automatic, widgetCount = 0)) MatrixSyncWorker.cancel(context)
            } finally {
                pending.finish()
            }
        }
    }
}
