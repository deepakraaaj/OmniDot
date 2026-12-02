package com.omnidot.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.GlanceModifier
import androidx.glance.layout.size
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.omnidot.data.OmniDotPreferences
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselStyle
import com.omnidot.vessel.bitmap
import java.time.LocalDate
import kotlin.math.min

private val TEXT_LINE = 20.dp

/** Today's vessel in the user's shape with the count; a tap opens the app. */
class TodayShapeWidget : GlanceAppWidget() {
    // Exact: the vessel grows with the widget.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideGoalsContent(context) { goals, prefs ->
            Content(context, WidgetModel.from(goals, LocalDate.now()), prefs)
        }
    }

    @Composable
    private fun Content(context: Context, model: WidgetModel, prefs: OmniDotPreferences) {
        val openApp = openGoals(context)
        val fill = model.fill
        if (fill == null) {
            EmptyLayout(model.title, openApp)
            return
        }
        val size = LocalSize.current
        val vessel = min(size.width.value, (size.height - TEXT_LINE).value) - WidgetPadding.value * 2
        val vesselDp = vessel.coerceIn(40f, 220f)
        val px = (vesselDp * bitmapScale(vesselDp, vesselDp, context.resources.displayMetrics.density)).toInt()
        val image = remember(fill, prefs.vesselShape, prefs.profileVariant, px) {
            VesselPainter(prefs.vesselShape, prefs.profileVariant).bitmap(px, px, fill, VesselStyle(detailed = true))
        }
        Column(
            modifier = widgetRoot().clickable(openApp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(ImageProvider(image), contentDescription = model.title, modifier = GlanceModifier.size(vesselDp.dp))
            Text(model.title, style = TextStyle(color = ColorProvider(Ink), fontSize = 13.sp), maxLines = 1)
        }
    }
}

class TodayShapeWidgetReceiver : OmniWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayShapeWidget()
}
