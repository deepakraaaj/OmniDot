package com.omnidot.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.MainActivity
import com.omnidot.core.MatrixSyncPolicy
import com.omnidot.core.MatrixSyncWorker
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.Goal
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal val WidgetPadding = 12.dp
internal val Background = Color(0xF0161412)
internal val Ink = Color(0xFFF1ECE6)
internal val InkDim = Color(0xB3F1ECE6)

/** The dark rounded card every OmniDot widget draws on. */
internal fun widgetRoot(): GlanceModifier =
    GlanceModifier.fillMaxSize().background(Background).cornerRadius(20.dp).padding(WidgetPadding)

/** Opens the app on the Goals tab. */
internal fun openGoals(context: Context): Action = actionStartActivity(
    Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_OPEN_TAB, "goals")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
)

/** What a widget draws: its data for [today] and the vessel look. */
data class WidgetState<T>(val data: T, val look: VesselLook, val today: LocalDate)

/**
 * Draws [content] from the latest widget snapshot (read fresh when the widget starts). A running widget redraws only
 * when [WidgetRefresher] bumps its revision, so one change gives one frame, straight to the new state: no loading
 * frame and no second frame from a store emission.
 */
internal suspend fun <T> GlanceAppWidget.provideState(
    context: Context,
    build: (goals: List<Goal>, today: LocalDate) -> T,
    content: @Composable (WidgetState<T>) -> Unit,
) {
    val first = WidgetRefresher.load(context)
    val startedAfter = WidgetRefresher.drawn?.first ?: Long.MIN_VALUE
    provideContent {
        // Reading the revision ties this frame to the refresher's redraw; a redraw newer than this start wins.
        val revision = currentState(WidgetRefresher.Revision)
        val snapshot = remember(revision) {
            WidgetRefresher.drawn?.takeIf { it.first > startedAfter }?.second ?: first
        }
        val state = remember(snapshot) { WidgetState(build(snapshot.goals, snapshot.today), snapshot.look, snapshot.today) }
        content(state)
    }
}

/** No goal today: just the message, and a tap opens the app to add or plan one. */
@Composable
internal fun EmptyLayout(message: String, openApp: Action) {
    Box(modifier = widgetRoot().clickable(openApp), contentAlignment = Alignment.Center) {
        Text(message, style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp), maxLines = 2)
    }
}

/** Every OmniDot widget keeps the midnight chain running while it is placed, so it rolls over to the new day. */
abstract class OmniWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        MatrixSyncWorker.scheduleNext(context)
    }

    /** The last widget of this kind is gone: stop the midnight chain unless the lock screen or another widget still needs it. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        stopMidnightChainIfUnused(context, goAsync())
    }
}

/** Cancels the midnight chain when neither the lock screen nor any placed widget needs it, then finishes [pending]. */
internal fun stopMidnightChainIfUnused(context: Context, pending: BroadcastReceiver.PendingResult) {
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            val automatic = PreferencesManager(context).current().automaticUpdates
            if (!MatrixSyncPolicy.shouldChain(automatic, WidgetRefresher.placedCount(context))) MatrixSyncWorker.cancel(context)
        } finally {
            pending.finish()
        }
    }
}
