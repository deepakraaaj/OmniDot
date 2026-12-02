package com.omnidot.ui.vessel

import android.content.Context
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import android.view.Display
import android.view.Surface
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.omnidot.goals.DayFill
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.SloshModel
import com.omnidot.vessel.remapAccel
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
    val tilt = remember { Tilt() }
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // The accelerometer runs only for a big animated vessel while the app is started (visible).
    if (animated && !reducedMotion) {
        LifecycleStartEffect(tilt) {
            val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accel = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            tilt.model = SloshModel() // a fresh gravity estimate, so a stale one does not read as a shake
            tilt.display = view.display
            if (sensors != null && accel != null) sensors.registerListener(tilt, accel, SensorManager.SENSOR_DELAY_GAME)
            onStopOrDispose {
                sensors?.unregisterListener(tilt)
                tilt.reading = false
            }
        }
    }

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
        // Frames run only while the app is started; the vessel leaving the screen cancels this effect.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = -1L
            while (true) {
                withFrameNanos { now ->
                    // At rest only the slow wave and bubbles move: 60 fps is enough for them, so on a
                    // 120 Hz screen every other frame is skipped. A pour, splash, swing or shake runs at the full rate.
                    val calm = motion.isCalm && (!tilt.reading || tilt.model.isCalm)
                    if (last >= 0 && calm && now - last < IDLE_FRAME_NANOS) return@withFrameNanos
                    val dt = if (last < 0) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
                    last = now
                    val slosh = if (tilt.reading) tilt.model.step(dt, tilt.x, tilt.y, reducedMotion = false) else null
                    frame = motion.step(dt, reducedMotion = false, slosh = slosh)
                }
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

// Just under 1/60 s, so a 120 Hz screen draws every other frame and a 60 Hz one every frame.
private const val IDLE_FRAME_NANOS = 14_000_000L

/** The latest accelerometer reading in screen axes, fed to [model] once per frame. */
private class Tilt : SensorEventListener {
    var model = SloshModel()
    // Read on every reading: a 90 to 270 (or 0 to 180) flip does not restart the activity.
    var display: Display? = null
    @Volatile var x = 0f
    @Volatile var y = 0f
    @Volatile var reading = false

    override fun onSensorChanged(event: SensorEvent) {
        // Sensor axes are fixed to the device; turn them into the screen's axes when the app is rotated.
        val (sx, sy) = remapAccel(display?.rotation ?: Surface.ROTATION_0, event.values[0], event.values[1])
        x = sx
        y = sy
        reading = true
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** The day and colours last handed to the motion, to tell a new check-in from any other change. */
private class ShownColors(var date: LocalDate?, var colors: List<Int>)
