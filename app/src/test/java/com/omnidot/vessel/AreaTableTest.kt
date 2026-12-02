package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AreaTableTest {
    @Test fun `circle half full is at the middle`() {
        assertEquals(.5f, AreaTable(VesselOutlines.of(VesselShape.CIRCLE)).levelY(.5f), .01f)
    }

    @Test fun `level is monotonic from bottom to top`() {
        for (s in VesselShape.entries - VesselShape.TARGET) for (v in ProfileVariant.entries) {
            val o = VesselOutlines.of(s, v)
            val t = AreaTable(o)
            val ys = (0..20).map { t.levelY(it / 20f) }
            assertTrue("$s $v", ys.zipWithNext().all { (a, b) -> b <= a })
            // The shape is centred in the unit box, so it spans its own height there, not 0..1.
            val h = minOf(1f, 1f / o.aspect)
            assertTrue("$s $v", ys.first() > .5f + h / 2 - .05f && ys.last() < .5f - h / 2 + .05f)
        }
    }

    @Test fun `twelve layers have increasing boundaries`() {
        for (s in VesselShape.entries - VesselShape.TARGET) for (v in ProfileVariant.entries) {
            val b = AreaTable(VesselOutlines.of(s, v)).boundaries(12, 12)
            assertTrue("$s $v", b.zipWithNext().all { (lower, upper) -> upper < lower })
        }
    }

    @Test fun `boundaries match levelY`() {
        val t = AreaTable(VesselOutlines.of(VesselShape.CIRCLE))
        val b = t.boundaries(3, 12)
        assertEquals(4, b.size)
        for (i in b.indices) assertEquals(t.levelY(i / 12f), b[i], 1e-6f)
    }
}
