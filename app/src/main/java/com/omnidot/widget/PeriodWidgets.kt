package com.omnidot.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.vessel.VesselPainter

// Title line, gaps and the summary line around the calendar picture.
private val CHROME = 52.dp

/** This week, Monday to Sunday, as one strip of day shapes with a showed-up count. Read only; a tap opens the app. */
class WeekWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideState(context, { goals, today -> PeriodModel.week(goals, today) }) { state ->
            PeriodContent(context, "This week", state, "No goals this week", lettersOnTop = false)
        }
    }
}

class WeekWidgetReceiver : OmniWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeekWidget()
}

/** This month as a Monday-first calendar of day shapes with a showed-up count. Read only; a tap opens the app. */
class MonthWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideState(context, { goals, today -> PeriodModel.month(goals, today) }) { state ->
            PeriodContent(context, PeriodModel.monthTitle(state.today), state, "No goals this month", lettersOnTop = true)
        }
    }
}

class MonthWidgetReceiver : OmniWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonthWidget()
}

@Composable
private fun PeriodContent(
    context: Context,
    title: String,
    state: WidgetState<PeriodModel>,
    empty: String,
    lettersOnTop: Boolean,
) {
    val model = state.data
    val size = LocalSize.current
    val widthDp = (size.width - WidgetPadding * 2).value.coerceAtLeast(1f)
    val heightDp = (size.height - WidgetPadding * 2 - CHROME).value.coerceAtLeast(1f)
    val scale = bitmapScale(widthDp, heightDp, context.resources.displayMetrics.density)
    val w = (widthDp * scale).toInt()
    val h = (heightDp * scale).toInt()
    val picture = remember(state, w, h, lettersOnTop) {
        // One painter for every day in the picture.
        val painter = VesselPainter(state.look.shape, state.look.variant)
        WidgetRenderer.calendar(painter, model.cells, state.today, w, h, scale, lettersOnTop)
    }
    val summary = model.summary(empty)
    Column(modifier = widgetRoot().clickable(openGoals(context))) {
        Text(title, style = TextStyle(color = ColorProvider(Ink), fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        Spacer(GlanceModifier.height(6.dp))
        Image(
            ImageProvider(picture),
            contentDescription = "$title: $summary",
            contentScale = ContentScale.Fit,
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(summary, style = TextStyle(color = ColorProvider(InkDim), fontSize = 12.sp), maxLines = 1)
    }
}
