package com.omnidot.core

import com.omnidot.data.OmniDotPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AdaptiveMatrixEngineTest {
    private val engine = AdaptiveMatrixEngine()

    @Test
    fun `year progress handles leap years`() {
        val state = engine.stateFor(
            OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS),
            LocalDate.of(2024, 12, 31),
        )
        assertEquals(366, state.total)
        assertEquals(366, state.completed)
        assertEquals(18, state.rows)
        assertEquals(365, state.currentIndex)
    }

    @Test
    fun `life weeks is capped at 4160`() {
        val state = engine.stateFor(
            OmniDotPreferences(
                preset = MatrixPreset.LIFE_IN_WEEKS,
                birthDate = LocalDate.of(1900, 1, 1),
            ),
            LocalDate.of(2026, 1, 1),
        )
        assertEquals(4_160, state.total)
        assertEquals(4_160, state.completed)
        assertEquals(null, state.currentIndex)
    }

    @Test
    fun `life matrix marks the current week separately from completed weeks`() {
        val state = engine.stateFor(
            OmniDotPreferences(
                preset = MatrixPreset.LIFE_IN_WEEKS,
                birthDate = LocalDate.of(2000, 1, 1),
            ),
            LocalDate.of(2000, 1, 3),
        )
        assertEquals(0, state.completed)
        assertEquals(0, state.currentIndex)
    }

    @Test
    fun `grid geometry centres the grid and fits inside the screen`() {
        val g = engine.gridGeometry(1080, 2400, OmniDotPreferences(), columns = 7, rows = 6)
        val gridWidth = 7 * g.cell + 6 * g.gap
        assertEquals(1080f, g.left * 2 + gridWidth, 0.5f)
        assertTrue(g.top > 2400 * 0.3f)
        assertTrue(g.top + 6 * g.cell + 5 * g.gap < 2400f)
    }

    @Test
    fun `lock screen bitmap is always portrait`() {
        assertEquals(1080 to 2400, engine.portraitSize(2400, 1080))
        assertEquals(1080 to 2400, engine.portraitSize(1080, 2400))
    }

    @Test
    fun `year progress has a short label with days left and percent`() {
        val state = engine.stateFor(OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS), LocalDate.of(2026, 10, 12))
        assertEquals("80d left", state.shortLabel)
        assertEquals(78, state.percent)
    }

    @Test
    fun `life in weeks has a short label with weeks left`() {
        val state = engine.stateFor(
            OmniDotPreferences(preset = MatrixPreset.LIFE_IN_WEEKS, birthDate = LocalDate.of(2000, 1, 1)),
            LocalDate.of(2000, 1, 15),
        )
        assertEquals("4158w left", state.shortLabel)
        assertEquals(0, state.percent)
    }

    @Test
    fun `dot spacing setting widens the gap between dots`() {
        val tight = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .2f), columns = 15, rows = 25)
        val loose = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .8f), columns = 15, rows = 25)
        assertEquals(.2f, tight.gap / tight.cell, 0.001f)
        assertEquals(.8f, loose.gap / loose.cell, 0.001f)
    }

    @Test
    fun `new installs default to the round dot look`() {
        val defaults = OmniDotPreferences()
        assertEquals(DotShape.CIRCLE, defaults.dotShape)
        assertEquals(LabelPosition.BELOW, defaults.labelPosition)
        assertEquals(0xFFFFFFFF.toInt(), defaults.accentColor)
    }

    @Test
    fun `height stretch spreads rows apart without changing column spacing`() {
        val normal = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .5f), columns = 15, rows = 25)
        val tall = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .5f, heightStretch = 1.6f), columns = 15, rows = 25)
        assertEquals(normal.gap, normal.rowGap, 0.001f)
        assertEquals(.5f, tall.gap / tall.cell, 0.001f)
        assertTrue(tall.gridHeight(25) > normal.gridHeight(25))
        assertTrue(tall.top + tall.gridHeight(25) < 2400f)
    }

    @Test
    fun `squashing height never overlaps rows`() {
        val g = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .2f, heightStretch = .5f), columns = 15, rows = 25)
        assertEquals(0f, g.rowGap, 0.001f)
    }

    @Test
    fun `maximum height stretch keeps the grid on screen`() {
        val g = engine.gridGeometry(1080, 2400, OmniDotPreferences(heightStretch = 2f, matrixScale = 1.6f), columns = 52, rows = 80)
        assertTrue(g.top >= 0f)
        assertTrue(g.top + g.gridHeight(80) <= 2400f)
    }

    @Test
    fun `every dot digit is a 5x7 glyph`() {
        ('0'..'9').forEach { digit ->
            val glyph = DotDigits.glyph(digit)
            assertEquals(DotDigits.ROWS, glyph.size)
            glyph.forEach { assertEquals(DotDigits.COLUMNS, it.length) }
        }
    }

    @Test
    fun `only the leading day count is drawn in dots`() {
        assertEquals("80" to "d left", DotDigits.splitLeadingNumber("80d left"))
        assertEquals("1" to " DAY LEFT", DotDigits.splitLeadingNumber("1 DAY LEFT"))
        assertEquals("" to "no number", DotDigits.splitLeadingNumber("no number"))
        assertEquals(11, DotDigits.widthInPitches("80"))
    }
}
