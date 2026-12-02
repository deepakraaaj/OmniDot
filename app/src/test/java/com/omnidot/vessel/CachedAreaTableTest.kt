package com.omnidot.vessel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CachedAreaTableTest {
    private val table = AreaTable(VesselOutlines.of(VesselShape.HEART))

    @Test fun `shared table is built once per outline`() {
        val o = VesselOutlines.of(VesselShape.SEATED, ProfileVariant.FEMALE)
        assertSame(AreaTable.of(o), AreaTable.of(o))
    }

    @Test fun `levelY matches the table for each new level`() {
        val c = CachedAreaTable(table)
        for (f in listOf(0f, .3f, .3f, .7f, 1f, .3f)) assertEquals(table.levelY(f), c.levelY(f), 0f)
    }

    @Test fun `boundaries are reused for the same layers and recomputed when they change`() {
        val c = CachedAreaTable(table)
        val first = c.boundaries(2, 4)
        assertSame(first, c.boundaries(2, 4))
        assertEquals(table.boundaries(2, 4), first)
        assertEquals(table.boundaries(3, 4), c.boundaries(3, 4))
        assertEquals(table.boundaries(3, 5), c.boundaries(3, 5))
    }
}
