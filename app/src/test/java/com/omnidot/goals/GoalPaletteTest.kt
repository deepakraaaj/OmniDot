package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class GoalPaletteTest {
    private fun goal(color: Int?) =
        Goal("g", "G", "🌱", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, emptySet(), color = color)

    @Test fun `every palette colour has a spoken name`() {
        assertEquals(listOf("Green", "Blue", "Amber", "Violet", "Teal", "Pink", "Lime", "Orange"), GoalPalette.names)
        assertEquals(GoalPalette.colors.size, GoalPalette.names.size)
    }

    @Test fun `palette has eight colours in spec order`() {
        assertEquals(0xFF6ED48A.toInt(), GoalPalette.colors[0])
        assertEquals(0xFF5FA8F0.toInt(), GoalPalette.colors[1])
        assertEquals(0xFFF2B84B.toInt(), GoalPalette.colors[2])
        assertEquals(0xFFB58CF0.toInt(), GoalPalette.colors[3])
        assertEquals(0xFF4FD1C5.toInt(), GoalPalette.colors[4])
        assertEquals(0xFFF59BC8.toInt(), GoalPalette.colors[5])
        assertEquals(0xFFA3D977.toInt(), GoalPalette.colors[6])
        assertEquals(0xFFF0A46E.toInt(), GoalPalette.colors[7])
        assertEquals(8, GoalPalette.colors.size)
    }

    @Test fun `colorOf uses the stored colour or wraps the palette by position`() {
        assertEquals(0x11223344, GoalPalette.colorOf(goal(0x11223344), 0))
        assertEquals(GoalPalette.colors[0], GoalPalette.colorOf(goal(null), 8))
    }

    @Test fun `nextFree picks the first palette colour nobody uses`() {
        val used = listOf(goal(GoalPalette.colors[0]), goal(GoalPalette.colors[1]))
        assertEquals(GoalPalette.colors[2], GoalPalette.nextFree(used))
    }

    @Test fun `nextFree wraps by count when every colour is taken`() {
        val all = GoalPalette.colors.map { goal(it) }
        assertEquals(GoalPalette.colors[0], GoalPalette.nextFree(all))
    }
}
