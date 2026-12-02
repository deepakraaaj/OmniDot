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

    @Test fun `checklist layout always lists goals and adds the vessel only when wide`() {
        assertEquals(ChecklistLayout.COMPACT, checklistLayout(110f, 110f))
        assertEquals(ChecklistLayout.COMPACT, checklistLayout(170f, 300f))
        assertEquals(ChecklistLayout.WIDE, checklistLayout(250f, 110f))
        assertEquals(ChecklistLayout.WIDE, checklistLayout(320f, 170f))
        assertEquals(ChecklistLayout.TALL, checklistLayout(250f, 180f))
        assertEquals(ChecklistLayout.TALL, checklistLayout(340f, 400f))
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
}
