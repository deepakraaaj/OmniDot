package com.omnidot.ui.vessel

import android.graphics.RectF
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omnidot.goals.DayFill
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselFrame
import com.omnidot.vessel.VesselMotion
import com.omnidot.vessel.VesselPainter
import com.omnidot.vessel.VesselShape
import com.omnidot.vessel.VesselStyle
import java.time.LocalDate

/** A day drawn as [shape] filling with its goal colours. A colour added to the end of [fill] pours in. */
@Composable
fun DayVessel(
    fill: DayFill?,
    shape: VesselShape,
    variant: ProfileVariant,
    modifier: Modifier,
    animated: Boolean = true,
) {
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val painter = remember(shape, variant) { VesselPainter(shape, variant) }
    val motion = remember { VesselMotion(fill?.fraction ?: 0f) }
    val shown = remember { ShownColors(fill?.date, fill?.colors.orEmpty()) }
    var frame by remember { mutableStateOf(VesselFrame(level = fill?.fraction ?: 0f)) }

    LaunchedEffect(fill, animated, reducedMotion) {
        val colors = fill?.colors.orEmpty()
        val previous = shown.colors
        val poured = colors.lastOrNull()?.takeIf {
            fill?.date == shown.date && colors.size == previous.size + 1 && colors.subList(0, previous.size) == previous
        }
        shown.date = fill?.date
        shown.colors = colors
        motion.target(fill?.fraction ?: 0f, poured)
        if (!animated || reducedMotion) {
            frame = motion.step(0f, reducedMotion = true)
            return@LaunchedEffect
        }
        var last = -1L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last < 0) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                frame = motion.step(dt, reducedMotion = false)
            }
        }
    }

    val box = remember { RectF() }
    Canvas(modifier) {
        box.set(0f, 0f, size.width, size.height)
        val style = VesselStyle(detailed = size.width > 48.dp.toPx())
        drawIntoCanvas {
            painter.draw(it.nativeCanvas, box, fill?.colors.orEmpty(), fill?.active ?: 0, frame, style)
        }
    }
}

/** The day and colours last handed to the motion, to tell a new check-in from any other change. */
private class ShownColors(var date: LocalDate?, var colors: List<Int>)
