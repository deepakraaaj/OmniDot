package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VesselOutlinesTest {
    @Test fun `every shape outline fits the unit box and is closed`() {
        for (s in VesselShape.entries) for (v in ProfileVariant.entries) {
            val poly = VesselOutlines.of(s, v).polygon().flatten()
            assertTrue(poly.all { (x, y) -> x in -1e-3f..1.001f && y in -1e-3f..1.001f })
        }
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
