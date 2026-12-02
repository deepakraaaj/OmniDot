package com.omnidot.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.omnidot.data.OmniDotPreferences
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalRepository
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

/** Shows [content] once the goals and preferences have loaded; until then, the empty card. */
internal suspend fun GlanceAppWidget.provideGoalsContent(
    context: Context,
    content: @Composable (goals: List<Goal>, prefs: OmniDotPreferences) -> Unit,
) {
    val goalsFlow = GoalRepository(context).goals
    val prefsFlow = PreferencesManager(context).preferences
    provideContent {
        val goals by goalsFlow.collectAsState(initial = null)
        val prefs by prefsFlow.collectAsState(initial = null)
        val loadedGoals = goals
        val loadedPrefs = prefs
        if (loadedGoals != null && loadedPrefs != null) {
            content(loadedGoals, loadedPrefs)
        } else {
            Box(GlanceModifier.fillMaxSize().background(Background).cornerRadius(20.dp)) {}
        }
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
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val automatic = PreferencesManager(context).current().automaticUpdates
                if (!MatrixSyncPolicy.shouldChain(automatic, WidgetRefresher.placedCount(context))) MatrixSyncWorker.cancel(context)
            } finally {
                pending.finish()
            }
        }
    }
}
