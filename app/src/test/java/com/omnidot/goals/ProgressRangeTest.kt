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

    @Test fun `week ending on a sunday today`() {
        val w = ProgressRange.week(LocalDate.of(2026, 12, 6)) // Sunday
        assertEquals(LocalDate.of(2026, 11, 30), w.first()); assertEquals(LocalDate.of(2026, 12, 6), w.last()); assertEquals(7, w.size)
    }

    @Test fun `month starting on a monday has no padding`() {
        val m = ProgressRange.month(LocalDate.of(2026, 6, 15)) // June 1 is a Monday
        assertEquals(LocalDate.of(2026, 6, 1), m[0]); assertEquals(30, m.size)
    }

    @Test fun `month starting on a sunday has six leading blanks`() {
        val m = ProgressRange.month(LocalDate.of(2026, 11, 20)) // Nov 1 is a Sunday
        (0 until 6).forEach { assertNull(m[it]) }
        assertEquals(LocalDate.of(2026, 11, 1), m[6]); assertEquals(6 + 30, m.size)
    }
}
