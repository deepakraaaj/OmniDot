package com.omnidot.lockwords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class DailyLineTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private val mondays = LinePin.Weekdays(setOf(DayOfWeek.MONDAY))

    private fun text(lines: List<LockLine>, date: LocalDate = monday) = DailyLine.pick(lines, date)?.text

    @Test
    fun `date pin wins over weekday and any`() {
        val lines = listOf(
            LockLine("a", "Any"),
            LockLine("w", "Weekday", mondays),
            LockLine("d", "Dated", LinePin.OnDate(monday)),
        )
        assertEquals(Quote("Dated", null), DailyLine.pick(lines, monday))
    }

    @Test
    fun `two date pins on the same day - first in list order`() {
        val lines = listOf(
            LockLine("d1", "First", LinePin.OnDate(monday)),
            LockLine("d2", "Second", LinePin.OnDate(monday)),
        )
        assertEquals("First", text(lines))
    }

    @Test
    fun `weekday pin wins over any`() {
        val lines = listOf(LockLine("a", "Any"), LockLine("w", "Weekday", mondays))
        assertEquals("Weekday", text(lines))
    }

    @Test
    fun `two Monday pins rotate by week`() {
        val lines = listOf(LockLine("w1", "One", mondays), LockLine("w2", "Two", mondays))
        assertNotEquals(text(lines, monday), text(lines, monday.plusWeeks(1)))
        assertEquals(text(lines, monday), text(lines, monday.plusWeeks(2)))
    }

    @Test
    fun `past date pins are ignored`() {
        val lines = listOf(
            LockLine("d", "Old", LinePin.OnDate(LocalDate.of(2026, 12, 1))),
            LockLine("a", "Any"),
        )
        assertEquals("Any", text(lines))
    }

    @Test
    fun `unpinned lines rotate daily`() {
        val lines = listOf(LockLine("a", "A"), LockLine("b", "B"), LockLine("c", "C"))
        val picks = (0L..3L).map { text(lines, monday.plusDays(it)) }
        assertEquals(3, picks.take(3).toSet().size)
        assertEquals(picks[0], picks[3])
    }

    @Test
    fun `same date always gives the same line`() {
        val first = DailyLine.pick(emptyList(), monday)
        repeat(100) { assertEquals(first, DailyLine.pick(emptyList(), monday)) }
    }

    @Test
    fun `blank user lines are ignored`() {
        val lines = listOf(LockLine("d", " \n ", LinePin.OnDate(monday)), LockLine("a", "Any"))
        assertEquals("Any", text(lines))
    }

    @Test
    fun `empty list falls back to a built-in line with attribution`() {
        val picks = (0L until BuiltInLines.all.size).map { DailyLine.pick(emptyList(), monday.plusDays(it)) }
        picks.forEach { assertNotNull(it); assertTrue(it in BuiltInLines.all) }
        assertTrue(picks.any { it?.by == "Seneca" })
    }

    @Test
    fun `built-in lines don't repeat within one cycle`() {
        val size = BuiltInLines.all.size
        val picks = (0L until size).map { DailyLine.pick(emptyList(), monday.plusDays(it)) }
        assertEquals(size, picks.toSet().size)
    }

    @Test
    fun `built-in lines are short and emoji-free`() {
        BuiltInLines.all.forEach { q ->
            assertTrue(q.text, q.text.length <= 80)
            assertTrue(q.text, q.text.codePoints().noneMatch { it in 0x1F300..0x1FAFF || it in 0x2600..0x27BF })
        }
    }
}
