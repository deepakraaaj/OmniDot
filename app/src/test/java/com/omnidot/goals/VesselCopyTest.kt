package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class VesselCopyTest {
    private fun fill(done: Int, n: Int) = DayFill(LocalDate.of(2026, 12, 1), n, List(done) { it })

    @Test fun `zero done`() {
        assertEquals("0 of 4 today", VesselCopy.count(fill(0, 4)))
        assertEquals("A fresh start. Tap a goal when it's done", VesselCopy.line(fill(0, 4)))
    }
    @Test fun `under half`() {
        assertEquals("1 of 5 today", VesselCopy.count(fill(1, 5)))
        assertEquals("A start. It counts", VesselCopy.line(fill(1, 5)))
    }
    @Test fun `exactly half`() {
        assertEquals("2 of 4 today", VesselCopy.count(fill(2, 4)))
        assertEquals("Halfway full. You showed up", VesselCopy.line(fill(2, 4)))
    }
    @Test fun `past half with two or more left`() {
        assertEquals("3 of 5 today", VesselCopy.count(fill(3, 5)))
        assertEquals("Past halfway. Keep going", VesselCopy.line(fill(3, 5)))
    }
    @Test fun `one more`() {
        assertEquals("3 of 4 today", VesselCopy.count(fill(3, 4)))
        assertEquals("One more and you are full", VesselCopy.line(fill(3, 4)))
    }
    @Test fun `full`() {
        assertEquals("Full today", VesselCopy.count(fill(4, 4)))
        assertEquals("Every goal done today", VesselCopy.line(fill(4, 4)))
    }
    @Test fun `empty state and showed up`() {
        assertEquals("Nothing planned today", VesselCopy.emptyState(true))
        assertEquals("Add a goal", VesselCopy.emptyState(false))
        assertEquals("18 of the last 21 days you showed up", VesselCopy.showedUp(18, 21, 21))
    }
    @Test fun `showed up only counts days that had a goal`() {
        assertEquals("3 of 5 days you showed up", VesselCopy.showedUp(3, 5, 21))
        assertEquals("1 of 1 day you showed up", VesselCopy.showedUp(1, 1, 21))
        assertEquals("0 of 1 day you showed up", VesselCopy.showedUp(0, 1, 335))
    }
    @Test fun `day cell labels`() {
        val today = LocalDate.of(2026, 12, 2)
        val nov30 = LocalDate.of(2026, 11, 30)
        assertEquals("Mon 30 Nov, 2 of 3", VesselCopy.dayCell(nov30, DayFill(nov30, 3, listOf(1, 2)), today, Locale.UK))
        assertEquals("Mon 30 Nov, no goals", VesselCopy.dayCell(nov30, null, today, Locale.UK))
        assertEquals("Thu 3 Dec, upcoming", VesselCopy.dayCell(today.plusDays(1), null, today, Locale.UK))
    }
}
