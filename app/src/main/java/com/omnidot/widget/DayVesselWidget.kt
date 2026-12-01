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
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.MainActivity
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
private val LARGE = DpSize(250.dp, 180.dp)
// Taller buckets: Responsive mode reports the chosen bucket as LocalSize, so these give room for more chip rows.
private val TALL = DpSize(250.dp, 250.dp)
private val TALLER = DpSize(250.dp, 320.dp)
private val SMALL_VESSEL = 64.dp
private val LARGE_VESSEL = 72.dp
private val PADDING = 12.dp
private val CHIP_ROW = 34.dp // 28 dp chip plus 6 dp gap above it
private const val CHIPS_PER_ROW = 3
private const val MAX_CHIP_ROWS = 9 // a Glance Column holds at most 10 children; the header is one

private val Background = Color(0xF0161412)
private val Ink = Color(0xFFF1ECE6)
private val InkDim = Color(0xB3F1ECE6)
private val ChipInk = Color(0xFF161412)

/** Today's vessel on the home screen, with one chip per goal that checks it in for today. */
class DayVesselWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, LARGE, TALL, TALLER))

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
        val large = size.width >= LARGE.width && size.height >= LARGE.height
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
        val vessel = if (large) LARGE_VESSEL else SMALL_VESSEL
        val px = (vessel.value * context.resources.displayMetrics.density).toInt()
        val image = remember(fill, prefs.vesselShape, prefs.profileVariant, px) {
            VesselPainter(prefs.vesselShape, prefs.profileVariant)
                .bitmap(px, px, fill, VesselStyle(detailed = true))
        }
        if (large) {
            val maxRows = ((size.height - PADDING * 2 - vessel).value / CHIP_ROW.value).toInt().coerceIn(0, MAX_CHIP_ROWS)
            LargeLayout(root, model, image, vessel, openApp, chipRows(model.goals, maxRows, CHIPS_PER_ROW))
        } else {
            SmallLayout(root, model, image, vessel, openApp)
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

    @Composable
    private fun LargeLayout(root: GlanceModifier, model: WidgetModel, image: Bitmap, vessel: Dp, openApp: Action, rows: List<List<ChipSlot>>) {
        // One child per row (gaps are row padding) so the Column stays within Glance's 10-child limit.
        Column(modifier = root) {
            Row(modifier = GlanceModifier.fillMaxWidth().clickable(openApp), verticalAlignment = Alignment.CenterVertically) {
                Image(ImageProvider(image), contentDescription = model.title, modifier = GlanceModifier.size(vessel))
                Spacer(GlanceModifier.width(12.dp))
                Column {
                    Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    Text(model.line, style = TextStyle(color = ColorProvider(InkDim), fontSize = 12.sp), maxLines = 2)
                }
            }
            rows.forEach { row ->
                Row(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
                    row.forEachIndexed { i, slot ->
                        if (i > 0) Spacer(GlanceModifier.width(6.dp))
                        when (slot) {
                            is ChipSlot.Chip -> Chip(
                                slot.goal.label, Color(slot.goal.color), slot.goal.done,
                                actionRunCallback<ToggleGoalAction>(actionParametersOf(ToggleGoalAction.GoalId to slot.goal.id)),
                                GlanceModifier.defaultWeight(),
                            )
                            is ChipSlot.More -> Chip("+${slot.count} more", InkDim, false, openApp, GlanceModifier.defaultWeight())
                        }
                    }
                }
            }
        }
    }

    /** Done chips are filled with [color]; open ones are outlined in it (a 1.5 dp coloured rim around the background). */
    @Composable
    private fun Chip(label: String, color: Color, done: Boolean, onClick: Action, modifier: GlanceModifier) {
        Box(modifier = modifier.height(28.dp).background(color).cornerRadius(14.dp).clickable(onClick)) {
            Box(
                modifier = GlanceModifier.fillMaxSize().padding(if (done) 0.dp else 1.5.dp),
            ) {
                Box(
                    modifier = GlanceModifier.fillMaxSize().cornerRadius(13.dp)
                        .background(if (done) color else Background)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = TextStyle(color = ColorProvider(if (done) ChipInk else color), fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A chip tap: checks the goal in (or out) for today, then redraws the lock screen and the widgets. */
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
