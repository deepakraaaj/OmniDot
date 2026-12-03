package com.omnidot.widget

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.GoalTier
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselShape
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

    @Test fun `rows flag a note written today only`() {
        val goals = listOf(
            goal("a").copy(dayNotes = mapOf(today to "Rainy")),
            goal("b").copy(dayNotes = mapOf(today.minusDays(1) to "Old")),
        )
        assertEquals(listOf(true, false), WidgetModel.from(goals, today).goals.map { it.hasNote })
    }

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

    @Test fun `rows keep the full title`() {
        val m = WidgetModel.from(listOf(goal("a", title = "Drink 2 litres of water"), goal("b", title = "Read")), today)
        assertEquals(listOf("Drink 2 litres of water", "Read"), m.goals.map { it.title })
    }

    @Test fun `ticked goals keep their place in the list`() {
        val goals = listOf(goal("a"), goal("b", checkIns = setOf(today)), goal("c"))
        val m = WidgetModel.from(goals, today)
        assertEquals(listOf("a", "b", "c"), m.goals.map { it.id })
        assertEquals(listOf(false, true, false), m.goals.map { it.done })
    }

    @Test fun `all done still lists every goal ticked`() {
        val goals = listOf(goal("a", checkIns = setOf(today)), goal("b", checkIns = setOf(today)))
        val m = WidgetModel.from(goals, today)
        assertEquals("Full today", m.title)
        assertEquals(listOf("a", "b"), m.goals.map { it.id })
        assertTrue(m.goals.all { it.done })
    }

    @Test fun `any number of goals is listed`() {
        val m = WidgetModel.from(List(15) { goal("g$it") }, today)
        assertEquals(15, m.goals.size)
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

    @Test fun `checklist shows the vessel only when wide`() {
        assertFalse(checklistShowsVessel(110f))
        assertFalse(checklistShowsVessel(249f))
        assertTrue(checklistShowsVessel(250f))
        assertTrue(checklistShowsVessel(400f))
    }

    @Test fun `each row takes its goal's palette colour by position among all goals`() {
        val goals = listOf(goal("a"), goal("x", archived = true), goal("b"), goal("c", start = today.plusDays(1)), goal("d"))
        val m = WidgetModel.from(goals, today)
        assertEquals(listOf("a", "b", "d"), m.goals.map { it.id })
        assertEquals(listOf(0, 2, 4).map { GoalPalette.colors[it] }, m.goals.map { it.color })
    }

    private fun snapshot(goals: List<Goal> = listOf(goal("a")), shape: VesselShape = VesselShape.CIRCLE, day: LocalDate = today) =
        WidgetSnapshot(goals, VesselLook(shape, ProfileVariant.NEUTRAL), day)

    @Test fun `first refresh always redraws`() = assertTrue(WidgetSnapshot.needsRedraw(null, snapshot()))

    @Test fun `an unchanged snapshot skips the redraw`() = assertFalse(WidgetSnapshot.needsRedraw(snapshot(), snapshot()))

    @Test fun `a tick, a new shape or a new day redraws`() {
        assertTrue(WidgetSnapshot.needsRedraw(snapshot(), snapshot(goals = listOf(goal("a", checkIns = setOf(today))))))
        assertTrue(WidgetSnapshot.needsRedraw(snapshot(), snapshot(shape = VesselShape.TARGET)))
        assertTrue(WidgetSnapshot.needsRedraw(snapshot(), snapshot(day = today.plusDays(1))))
    }

    @Test fun `item ids come from the goal id, not its position`() {
        val a = "123e4567-e89b-42d3-a456-426614174000"
        val b = "00000000-0000-4000-8000-000000000001"
        assertEquals(listOf(0x123e4567e89b42d3L, 0x0000000000004000L), checklistItemIds(listOf(a, b)))
        assertEquals(checklistItemIds(listOf(a, b)).reversed(), checklistItemIds(listOf(b, a)))
        assertEquals(checklistItemIds(listOf("water")), checklistItemIds(listOf("read", "water")).drop(1))
    }

    @Test fun `item ids are distinct even when the ids clash`() {
        val sameHigh = listOf("123e4567-e89b-42d3-a456-426614174000", "123e4567-e89b-42d3-b456-426614174999")
        assertEquals(2, checklistItemIds(sameHigh).toSet().size)
        assertEquals(3, checklistItemIds(listOf("a", "a", "a")).toSet().size)
        val many = List(500) { "goal-$it" }
        assertEquals(500, checklistItemIds(many).toSet().size)
    }
}
