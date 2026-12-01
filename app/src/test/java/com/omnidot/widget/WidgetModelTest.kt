package com.omnidot.widget

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.GoalTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetModelTest {
    private val today = LocalDate.of(2026, 12, 1)

    private fun goal(
        id: String,
        title: String = "Goal $id",
        start: LocalDate = today.minusDays(10),
        checkIns: Set<LocalDate> = emptySet(),
        archived: Boolean = false,
        end: LocalDate? = null,
    ) = Goal(id, title, "🌱", GoalTier.SMALL, start, end, checkIns, archived)

    @Test fun `model lists today's active goals with done state`() {
        val goals = listOf(goal("a", checkIns = setOf(today)), goal("b"), goal("c"), goal("x", archived = true))
        val m = WidgetModel.from(goals, today)
        assertEquals(1, m.fill?.done)
        assertEquals(3, m.fill?.active)
        assertEquals("1 of 3 today", m.title)
        assertEquals("A start. It counts", m.line)
        assertEquals(listOf("a", "b", "c"), m.goals.map { it.id })
        assertTrue(m.goals[0].done)
        assertFalse(m.goals[1].done)
        assertEquals(GoalPalette.colors[1], m.goals[1].color)
    }

    @Test fun `no goals shows add a goal`() {
        val m = WidgetModel.from(emptyList(), today)
        assertNull(m.fill)
        assertEquals("Add a goal", m.title)
        assertEquals("", m.line)
        assertTrue(m.goals.isEmpty())
    }

    @Test fun `goals but none today shows nothing planned`() {
        val m = WidgetModel.from(listOf(goal("a", start = today.plusDays(1))), today)
        assertNull(m.fill)
        assertEquals("Nothing planned today", m.title)
        assertEquals("", m.line)
        assertTrue(m.goals.isEmpty())
    }

    @Test fun `new day starts empty`() {
        val m = WidgetModel.from(listOf(goal("a", checkIns = setOf(today.minusDays(1)))), today)
        assertEquals(0, m.fill?.done)
        assertEquals("A fresh start. Tap a goal when it's done", m.line)
        assertFalse(m.goals.single().done)
    }

    @Test fun `long titles are shortened`() {
        val m = WidgetModel.from(listOf(goal("a", title = "Drink 2 litres of water"), goal("b", title = "Read")), today)
        assertEquals("Drink 2 litres…", m.goals[0].label)
        assertEquals("Read", m.goals[1].label)
    }

    @Test fun `only archived goals shows add a goal`() {
        val m = WidgetModel.from(listOf(goal("a", archived = true, checkIns = setOf(today))), today)
        assertNull(m.fill)
        assertEquals("Add a goal", m.title)
        assertTrue(m.goals.isEmpty())
    }

    @Test fun `goal that has ended shows nothing planned`() {
        val m = WidgetModel.from(listOf(goal("a", end = today.minusDays(1))), today)
        assertNull(m.fill)
        assertEquals("Nothing planned today", m.title)
        assertTrue(m.goals.isEmpty())
    }

    private fun chips(n: Int) = List(n) { WidgetGoal("g$it", "G$it", 0, false) }
    private fun shape(rows: List<List<ChipSlot>>) = rows.map { r -> r.map { if (it is ChipSlot.More) "+${it.count}" else (it as ChipSlot.Chip).goal.id } }

    @Test fun `chips fill rows of three`() {
        assertEquals(listOf(listOf("g0", "g1", "g2"), listOf("g3")), shape(chipRows(chips(4), maxRows = 3, perRow = 3)))
    }

    @Test fun `chips that do not fit end in a more chip`() {
        val rows = chipRows(chips(13), maxRows = 2, perRow = 3)
        assertEquals(listOf(listOf("g0", "g1", "g2"), listOf("g3", "g4", "+8")), shape(rows))
    }

    @Test fun `exactly full shows every chip`() {
        assertEquals(6, chipRows(chips(6), maxRows = 2, perRow = 3).flatten().count { it is ChipSlot.Chip })
    }

    @Test fun `no room shows no chips`() {
        assertTrue(chipRows(chips(3), maxRows = 0, perRow = 3).isEmpty())
    }
}
