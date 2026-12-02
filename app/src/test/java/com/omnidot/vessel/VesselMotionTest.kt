package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VesselMotionTest {
    @Test fun `reduced motion jumps to target with no waves`() {
        val m = VesselMotion(0f); m.target(.5f, pouring = 0xFF00FF00.toInt())
        val f = m.step(.016f, reducedMotion = true)
        assertEquals(.5f, f.level, 1e-6f); assertEquals(0f, f.waveAmp); assertNull(f.pour)
    }

    @Test fun `pour delays the rise then settles near target`() {
        val m = VesselMotion(0f); m.target(.5f, pouring = 1)
        assertEquals(0f, m.step(.2f, false).level, 1e-3f)
        repeat(200) { m.step(.016f, false) }
        assertEquals(.5f, m.step(.016f, false).level, .01f)
    }

    @Test fun `glow rises only when full`() {
        val full = VesselMotion(0f); full.target(1f, pouring = null)
        repeat(188) { full.step(.016f, false) }
        assertTrue(full.step(.016f, false).glow > .9f)

        val part = VesselMotion(0f); part.target(.75f, pouring = null)
        repeat(188) { part.step(.016f, false) }
        assertTrue(part.step(.016f, false).glow < .05f)
    }

    @Test fun `pour lasts 0_8 s and splashes the surface`() {
        val m = VesselMotion(0f)
        assertEquals(.03f, m.step(.016f, false).waveAmp, 1e-4f)
        m.target(.25f, pouring = 7)
        val early = m.step(.1f, false)
        assertNotNull(early.pour); assertEquals(7, early.pour!!.color)
        val splash = m.step(.2f, false) // 0.3 s in: the level has started rising
        assertEquals(.06f, splash.waveAmp, 2e-3f)
        assertNull(m.step(.6f, false).pour)
    }

    @Test fun `wave decays by half every 0_6 s back to rest`() {
        val m = VesselMotion(0f); m.target(.25f, pouring = 7)
        val a = m.step(.25f, false).waveAmp // splash at 0.25 s
        val b = m.step(.6f, false).waveAmp
        assertEquals(.03f + (a - .03f) / 2f, b, 1e-4f)
    }

    @Test fun `surface always waves at rest and a splash dies back within 2 s`() {
        val m = VesselMotion(.5f)
        repeat(300) { m.step(.016f, false) }
        assertEquals(.03f, m.step(.016f, false).waveAmp, 1e-6f)
        m.target(.75f, pouring = 7)
        assertEquals(.06f, m.step(.3f, false).waveAmp, 2e-3f)
        assertEquals(.03f, m.step(2f, false).waveAmp, .004f)
    }

    @Test fun `a full shake raises the wave to 0_08`() {
        val m = VesselMotion(.5f)
        assertEquals(.08f, m.step(.016f, false, Slosh(0f, 1f)).waveAmp, 1e-4f)
        assertEquals(.055f, m.step(.016f, false, Slosh(0f, .5f)).waveAmp, 1e-4f)
    }

    @Test fun `pour lands when the level starts rising`() {
        val m = VesselMotion(0f); m.target(.25f, pouring = 7)
        val before = m.step(.2f, false)
        assertTrue(!before.pour!!.landed); assertEquals(0f, before.level, 1e-6f)
        val after = m.step(.1f, false)
        assertTrue(after.pour!!.landed); assertTrue(after.level > 0f)
    }

    @Test fun `slosh tilts the frame and its energy adds waves`() {
        val m = VesselMotion(.5f)
        val calm = m.step(.016f, false)
        assertEquals(0f, calm.tilt)
        val f = m.step(.016f, false, Slosh(tilt = .2f, energy = 1f))
        assertEquals(.2f, f.tilt, 0f)
        assertTrue(f.waveAmp > calm.waveAmp + .02f)
    }

    @Test fun `reduced motion ignores slosh`() {
        val f = VesselMotion(.5f).step(.016f, true, Slosh(tilt = .2f, energy = 1f))
        assertEquals(0f, f.tilt); assertEquals(0f, f.waveAmp)
    }

    @Test fun `calm only once a pour, its splash and the rise have settled`() {
        val m = VesselMotion(.5f)
        assertTrue(m.isCalm)
        m.target(.75f, pouring = 1)
        assertTrue(!m.isCalm)
        repeat(60) { m.step(.016f, false) } // ~1 s: pour done, splash and rise still going
        assertTrue(!m.isCalm)
        repeat(400) { m.step(.016f, false) }
        assertTrue(m.isCalm)
    }

    @Test fun `filling the last goal stays busy until the glow is up`() {
        val m = VesselMotion(.75f)
        m.target(1f, pouring = null)
        repeat(100) { m.step(.016f, false) }
        assertTrue(!m.isCalm)
        repeat(500) { m.step(.016f, false) }
        assertTrue(m.isCalm)
    }
}
