package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VesselOutlinesTest {
    private val all = VesselShape.entries.flatMap { s -> ProfileVariant.entries.map { v -> VesselOutlines.of(s, v) } }

    @Test fun `every shape outline fits the unit box and is closed`() {
        for (o in all) {
            val poly = o.polygon().flatten()
            assertTrue(poly.all { (x, y) -> x in -1e-3f..1.001f && y in -1e-3f..1.001f })
            // Every subpath ends in Close before the next Move.
            val ends = o.body.indices.filter { i -> i == o.body.lastIndex || o.body[i + 1] is PathCmd.Move }
            assertTrue(ends.all { o.body[it] == PathCmd.Close })
        }
    }

    @Test fun `every shape has a non-degenerate polygon`() {
        for (o in all) {
            val pts = o.polygon().flatten()
            val w = pts.maxOf { it.first } - pts.minOf { it.first }
            val h = pts.maxOf { it.second } - pts.minOf { it.second }
            // Fills the box on its long side, and is no sliver on its short side.
            assertEquals(1f, maxOf(w, h), 1e-3f)
            assertTrue(minOf(w, h) > .25f)
        }
    }

    @Test fun `every shape has its own outline`() {
        val circle = VesselOutlines.of(VesselShape.CIRCLE).body
        // The target is drawn as rings over the circle's outline.
        for (s in VesselShape.entries - VesselShape.CIRCLE - VesselShape.TARGET) assertNotEquals(circle, VesselOutlines.of(s).body)
    }

    @Test fun `every shape fills from bottom to top`() {
        for (s in VesselShape.entries - VesselShape.TARGET) {
            val t = AreaTable(VesselOutlines.of(s))
            assertTrue(t.levelY(0f) > t.levelY(.5f) && t.levelY(.5f) > t.levelY(1f))
        }
    }

    @Test fun `footsteps are a sole and five toes`() {
        assertEquals(6, VesselOutlines.of(VesselShape.FOOTSTEPS).body.count { it is PathCmd.Move })
    }

    @Test fun `only the sunrise has rays`() {
        for (s in VesselShape.entries) assertEquals(s == VesselShape.SUNRISE, VesselOutlines.of(s).rays.isNotEmpty())
    }

    @Test fun `hands and seated carry detail strokes`() {
        assertTrue(VesselOutlines.of(VesselShape.HANDS).details.isNotEmpty())
        assertTrue(VesselOutlines.of(VesselShape.SEATED).details.isNotEmpty())
    }

    @Test fun `path parser fails loudly on bad input`() {
        assertEquals(2, VesselOutlines.parse("M0 0L1 1").size)
        assertThrows(IllegalStateException::class.java) { VesselOutlines.parse("M0 0Q1 1 2 2") }
        assertThrows(IllegalStateException::class.java) { VesselOutlines.parse("M0 0L1") }
    }

    @Test fun `fromStored falls back to defaults`() {
        assertEquals(VesselShape.CIRCLE, VesselShape.fromStored("nope"))
        assertEquals(ProfileVariant.NEUTRAL, ProfileVariant.fromStored(null))
    }

    @Test fun `profiles are taller than wide and carry an ear detail`() {
        for (v in ProfileVariant.entries) {
            val o = VesselOutlines.of(VesselShape.PROFILE, v)
            assertTrue(o.aspect < 1f)
            assertTrue(o.details.isNotEmpty())
        }
    }
}
