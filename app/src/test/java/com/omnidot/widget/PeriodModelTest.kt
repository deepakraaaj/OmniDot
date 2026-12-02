package com.omnidot.widget

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

class PeriodModelTest {
    private val today = LocalDate.of(2026, 12, 2) // a Wednesday

    private fun goal(id: String, start: LocalDate = today.minusDays(30), checkIns: Set<LocalDate> = emptySet()) =
        Goal(id, "Goal $id", "🌱", GoalTier.SMALL, start, null, checkIns, false)

    @Test fun `week runs Monday to Sunday with today's fills`() {
        val m = PeriodModel.week(listOf(goal("a", checkIns = setOf(today.minusDays(1), today))), today)
        assertEquals(7, m.cells.size)
        assertEquals(DayOfWeek.MONDAY, m.cells.first()!!.date.dayOfWeek)
        assertEquals(today, m.cells[2]!!.date)
        assertEquals(1, m.cells[2]!!.fill?.done)
        assertNull(m.cells[3]!!.fill) // future
        assertEquals(2, m.showedUp)
        assertEquals(3, m.withGoals)
        assertEquals("2 of 3 days showed up", m.summary("No goals this week"))
    }

    @Test fun `days before any goal are not counted`() {
        val m = PeriodModel.week(listOf(goal("a", start = today, checkIns = setOf(today))), today)
        assertEquals(1, m.withGoals)
        assertEquals("1 of 1 day showed up", m.summary("No goals this week"))
    }

    @Test fun `no goals uses the empty line`() {
        val m = PeriodModel.week(emptyList(), today)
        assertEquals(0, m.withGoals)
        assertEquals("No goals this week", m.summary("No goals this week"))
    }

    @Test fun `month pads to Monday and lists every day`() {
        val m = PeriodModel.month(listOf(goal("a")), today)
        // 1 Dec 2026 is a Tuesday: one padding cell, then 31 days.
        assertNull(m.cells[0])
        assertEquals(LocalDate.of(2026, 12, 1), m.cells[1]!!.date)
        assertEquals(32, m.cells.size)
        assertEquals(2, m.withGoals)
        assertEquals(0, m.showedUp)
    }

    @Test fun `month title`() = assertEquals("December 2026", PeriodModel.monthTitle(today, Locale.ENGLISH))

    @Test fun `bitmap keeps the screen density when small`() = assertEquals(3f, bitmapScale(100f, 100f, 3f))

    @Test fun `bitmap scale drops for large pictures`() {
        val scale = bitmapScale(300f, 300f, 3f)
        assertTrue(scale < 3f)
        assertTrue(300f * scale * 300f * scale <= 250_000f + 1f)
    }
}
