package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ProgressRangeTest {
    @Test fun `week runs monday to sunday`() {
        val w = ProgressRange.week(LocalDate.of(2026, 12, 1)) // Tuesday
        assertEquals(LocalDate.of(2026, 11, 30), w.first()); assertEquals(LocalDate.of(2026, 12, 6), w.last()); assertEquals(7, w.size)
    }

    @Test fun `month pads to monday`() {
        val m = ProgressRange.month(LocalDate.of(2026, 12, 1))
        assertNull(m[0]); assertEquals(LocalDate.of(2026, 12, 1), m[1]); assertEquals(1 + 31, m.size)
    }
}
