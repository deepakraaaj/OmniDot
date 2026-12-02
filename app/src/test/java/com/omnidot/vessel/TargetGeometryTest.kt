package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TargetGeometryTest {
    @Test fun `rings are contiguous, equal and outermost first`() {
        for (n in listOf(1, 2, 5, 12)) {
            val rings = TargetGeometry.ringBounds(n)
            assertEquals(n, rings.size)
            assertEquals(1f, rings.first().second, 1e-6f)
            assertEquals(0f, rings.last().first, 1e-6f)
            assertEquals(1f / n, rings.last().second, 1e-6f) // the bullseye
            for ((inner, outer) in rings) {
                assertTrue(inner in 0f..1f && outer in 0f..1f)
                assertEquals(1f / n, outer - inner, 1e-6f)
            }
            for (i in 1 until n) assertEquals(rings[i - 1].first, rings[i].second, 1e-6f)
        }
    }

    @Test fun `the arrow is in the ring of the latest goal done`() {
        assertEquals(-1, TargetGeometry.ringIndexForDone(0))
        assertEquals(0, TargetGeometry.ringIndexForDone(1))
        assertEquals(4, TargetGeometry.ringIndexForDone(5))
    }

    @Test fun `arrow tip lies in its ring, up and to the right, and never moves`() {
        for (n in 1..12) {
            val rings = TargetGeometry.ringBounds(n)
            for (done in 1..n) {
                val i = TargetGeometry.ringIndexForDone(done)
                val a = TargetGeometry.tipAngle(i, n)
                val (x, y) = TargetGeometry.arrowTip(i, n, a)
                val d = hypot(x, y)
                assertTrue("$n $done", d > rings[i].first && d < rings[i].second)
                assertTrue("$n $done", x > 0f && y < 0f)
                assertEquals(x to y, TargetGeometry.arrowTip(i, n, TargetGeometry.tipAngle(i, n)))
            }
        }
    }

    @Test fun `reach stops at the box edge`() {
        val a = Math.toRadians(45.0).toFloat()
        assertEquals(Math.sqrt(2.0).toFloat(), TargetGeometry.reach(0f, 0f, a, -1f, -1f, 1f, 1f), 1e-4f)
        assertEquals(1f, TargetGeometry.reach(0f, 0f, 0f, -1f, -1f, 1f, 1f), 1e-4f)
    }

    @Test fun `the arrow flies in fastest at the end and lands on its tip`() {
        assertEquals(TargetGeometry.FLIGHT, TargetGeometry.flightOffset(0f), 1e-6f)
        assertEquals(0f, TargetGeometry.flightOffset(1f), 1e-6f)
        val firstHalf = TargetGeometry.flightOffset(0f) - TargetGeometry.flightOffset(.5f)
        assertTrue(firstHalf < TargetGeometry.flightOffset(.5f))
    }

    @Test fun `the thud dies away and a still phone does not quiver`() {
        assertEquals(0f, TargetGeometry.wobble(null, TargetGeometry.REST_WAVE, 3f), 1e-6f)
        assertTrue(TargetGeometry.thud(0.5f) < .05f)
        val swings = (0..40).map { TargetGeometry.wobble(it / 80f, TargetGeometry.REST_WAVE, 0f) }
        assertTrue(swings.all { kotlin.math.abs(it) <= TargetGeometry.WOBBLE_MAX })
        assertTrue(swings.maxOf { kotlin.math.abs(it) } > TargetGeometry.WOBBLE_MAX / 2)
        // A hard shake keeps it moving.
        val shaken = (0..40).map { TargetGeometry.wobble(null, TargetGeometry.SHAKE_WAVE, it / 40f) }
        assertTrue(shaken.maxOf { kotlin.math.abs(it) } > TargetGeometry.WOBBLE_MAX / 2)
    }

    @Test fun `wave constants match the motion`() {
        val m = VesselMotion(0f)
        val f = m.step(1f, reducedMotion = false)
        assertEquals(TargetGeometry.REST_WAVE, f.waveAmp, 1e-6f)
        assertEquals(TargetGeometry.WAVE_SPEED, f.wavePhase, 1e-5f)
    }

    @Test fun `pour fall and landing time`() {
        assertEquals(0f, Pour(0, 0f).fall, 1e-6f)
        assertEquals(1f, Pour(0, .3125f).fall, 1e-4f)
        assertEquals(0f, Pour(0, .2f).sinceLanding, 1e-6f)
        assertEquals(.55f, Pour(0, 1f).sinceLanding, 1e-4f)
    }

    @Test fun `target is stored and fitted as a circle`() {
        assertEquals(VesselShape.TARGET, VesselShape.fromStored("TARGET"))
        assertEquals(VesselOutlines.of(VesselShape.CIRCLE), VesselOutlines.of(VesselShape.TARGET))
    }
}
