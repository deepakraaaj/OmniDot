package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AreaTableTest {
    @Test fun `circle half full is at the middle`() {
        assertEquals(.5f, AreaTable(VesselOutlines.of(VesselShape.CIRCLE)).levelY(.5f), .01f)
    }

    @Test fun `level is monotonic from bottom to top`() {
        val t = AreaTable(VesselOutlines.of(VesselShape.PROFILE, ProfileVariant.MALE))
        val ys = (0..20).map { t.levelY(it / 20f) }
        assertTrue(ys.zipWithNext().all { (a, b) -> b <= a })
        assertTrue(ys.first() > .95f && ys.last() < .05f)
    }

    @Test fun `twelve layers have increasing boundaries`() {
        val b = AreaTable(VesselOutlines.of(VesselShape.PROFILE)).boundaries(12, 12)
        assertTrue(b.zipWithNext().all { (lower, upper) -> upper < lower })
    }

    @Test fun `boundaries match levelY`() {
        val t = AreaTable(VesselOutlines.of(VesselShape.CIRCLE))
        val b = t.boundaries(3, 12)
        assertEquals(4, b.size)
        for (i in b.indices) assertEquals(t.levelY(i / 12f), b[i], 1e-6f)
    }
}
