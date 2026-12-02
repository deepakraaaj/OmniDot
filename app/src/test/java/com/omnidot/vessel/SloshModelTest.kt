package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SloshModelTest {
    private val g = 9.81f
    private val dt = 1f / 60f
    private val deg = (Math.PI / 180).toFloat()

    // Accelerometer reading for an upright phone rolled clockwise (right edge down) by [roll] radians.
    private fun rolled(roll: Float) = floatArrayOf(-g * sin(roll), g * cos(roll))

    private fun SloshModel.hold(ax: Float, ay: Float, seconds: Float): Slosh {
        var s = Slosh(0f, 0f)
        repeat((seconds / dt).toInt()) { s = step(dt, ax, ay, reducedMotion = false) }
        return s
    }

    @Test fun `zero input keeps the surface level`() {
        val s = SloshModel().hold(0f, 0f, 2f)
        assertEquals(0f, s.tilt, 1e-6f); assertEquals(0f, s.energy, 1e-6f)
    }

    @Test fun `upright and still keeps the surface level`() {
        val s = SloshModel().hold(0f, g, 2f)
        assertEquals(0f, s.tilt, 1e-6f); assertEquals(0f, s.energy, 1e-6f)
    }

    @Test fun `rolling the phone right makes the surface rise toward the right by the roll`() {
        val (ax, ay) = rolled(10 * deg)
        assertTrue(ax < 0f) // right edge down reads negative x
        val s = SloshModel().hold(ax, ay, 6f)
        assertEquals(10 * deg, s.tilt, 0.5f * deg)
    }

    @Test fun `rolling the phone left tilts the other way`() {
        val (ax, ay) = rolled(-10 * deg)
        assertEquals(-10 * deg, SloshModel().hold(ax, ay, 6f).tilt, 0.5f * deg)
    }

    @Test fun `steady tilt clamps at 25 degrees`() {
        val (ax, ay) = rolled(60 * deg)
        assertEquals(25 * deg, SloshModel().hold(ax, ay, 6f).tilt, 0.5f * deg)
        assertEquals(-25 * deg, SloshModel().hold(g, 0f, 6f).tilt, 0.5f * deg) // landscape, left edge down
    }

    @Test fun `a shove sloshes back and forth then settles`() {
        val m = SloshModel()
        m.hold(0f, g, 1f)
        // A sharp push to the right: the liquid lags, piling up on the left first.
        val first = m.step(dt, 15f, g, false)
        repeat(5) { m.step(dt, 15f, g, false) }
        val tilts = ArrayList<Float>()
        tilts += first.tilt
        repeat((4f / dt).toInt()) { tilts += m.step(dt, 0f, g, false).tilt }

        val peak = tilts.maxOf { abs(it) }
        assertTrue("peak $peak", peak > 5 * deg)
        assertTrue("liquid lags to the left first", tilts.first { abs(it) > 1 * deg } < 0f)
        var changes = 0
        var sign = 0f
        for (t in tilts) {
            if (abs(t) < 0.002f * peak) continue
            val s = Math.signum(t)
            if (sign != 0f && s != sign) changes++
            sign = s
        }
        assertTrue("sign changes $changes", changes >= 3)
        assertTrue("settled ${abs(tilts.last())} of $peak", abs(tilts.last()) < 0.05f * peak)
    }

    @Test fun `tilt never passes 28 degrees`() {
        val m = SloshModel()
        m.hold(0f, g, 1f)
        var max = 0f
        repeat(120) { i ->
            val a = if ((i / 6) % 2 == 0) 40f else -40f
            max = maxOf(max, abs(m.step(dt, a, g, false).tilt))
        }
        assertTrue(max <= 28 * deg + 1e-5f)
    }

    @Test fun `shaking raises energy and it fades after`() {
        val m = SloshModel()
        m.hold(0f, g, 1f)
        var e = 0f
        repeat(30) { i -> e = maxOf(e, m.step(dt, if ((i / 4) % 2 == 0) 20f else -20f, g, false).energy) }
        assertTrue("energy $e", e > 0.5f)
        assertTrue(e <= 1f)
        assertTrue(m.hold(0f, g, 4f).energy < 0.05f)
    }

    @Test fun `reduced motion is flat and calm`() {
        val m = SloshModel()
        m.hold(-5f, 8f, 1f)
        val s = m.step(dt, 30f, g, reducedMotion = true)
        assertEquals(0f, s.tilt); assertEquals(0f, s.energy)
    }

    @Test fun `tilted edge rises toward the right on screen`() {
        // Screen y grows downward, so rising means a smaller y.
        val slope = kotlin.math.tan(0.3f)
        assertEquals(100f, tiltedEdge(100f, 50f, 50f, slope), 1e-4f)
        assertTrue(tiltedEdge(100f, 80f, 50f, slope) < 100f)
        assertTrue(tiltedEdge(100f, 20f, 50f, slope) > 100f)
        assertEquals(100f - 30f * slope, tiltedEdge(100f, 80f, 50f, slope), 1e-4f)
        assertEquals(100f, tiltedEdge(100f, 80f, 50f, kotlin.math.tan(0f)), 0f)
    }

    // An upright-in-the-current-orientation phone must always read +g up the screen.
    @Test fun `remap keeps the device reading at rotation 0`() {
        assertEquals(Pair(1f, 2f), remapAccel(0, 1f, 2f))
    }

    @Test fun `remap at rotation 90 turns device x into screen up`() {
        assertEquals(Pair(-2f, 1f), remapAccel(1, 1f, 2f))
        assertEquals(Pair(-0f, g), remapAccel(1, g, 0f)) // left edge down: landscape upright
    }

    @Test fun `remap at rotation 180 negates both`() {
        assertEquals(Pair(-1f, -2f), remapAccel(2, 1f, 2f))
        assertEquals(Pair(-0f, g), remapAccel(2, 0f, -g))
    }

    @Test fun `remap at rotation 270 turns device minus x into screen up`() {
        assertEquals(Pair(2f, -1f), remapAccel(3, 1f, 2f))
        assertEquals(Pair(0f, g), remapAccel(3, -g, 0f))
    }

    @Test fun `calm when still, busy while shaken or swinging`() {
        val m = SloshModel()
        m.hold(0f, g, 2f)
        assertTrue(m.isCalm)
        repeat(20) { i -> m.step(dt, if ((i / 4) % 2 == 0) 20f else -20f, g, false) }
        assertTrue(!m.isCalm)
        m.hold(0f, g, 6f)
        assertTrue(m.isCalm)
        // A hand's small tremor (about 0.2 m/s²) does not need the full frame rate.
        repeat(120) { i -> m.step(dt, if (i % 6 < 3) .2f else -.2f, g, false) }
        assertTrue(m.isCalm)
    }
}
