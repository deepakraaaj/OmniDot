package com.omnidot.core

import com.omnidot.data.OmniDotPreferences
import com.omnidot.goals.GoalsMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `shorter height wraps the year into fewer, longer rows`() {
        val today = LocalDate.of(2026, 10, 12)
        val normal = engine.stateFor(OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS), today)
        val short = engine.stateFor(OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS, heightStretch = .5f), today)
        val tall = engine.stateFor(OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS, heightStretch = 2f), today)
        assertEquals(21 to 18, normal.columns to normal.rows)
        assertEquals(42 to 9, short.columns to short.rows)
        assertTrue(tall.columns < normal.columns && tall.rows > normal.rows)
        listOf(normal, short, tall).forEach { assertTrue(it.columns * it.rows >= it.total) }
    }

    @Test
    fun `life in weeks reflows too and never drops below five columns`() {
        val state = engine.stateFor(OmniDotPreferences(preset = MatrixPreset.LIFE_IN_WEEKS, heightStretch = .5f), LocalDate.of(2026, 1, 1))
        assertEquals(104 to 40, state.columns to state.rows)
        assertEquals(5, engine.reflowColumns(7, 365, 2f))
    }

    @Test
    fun `tallest reflow still spans the full width`() {
        val settings = OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS, heightStretch = 2f)
        val state = engine.fitToWidth(engine.stateFor(settings, LocalDate.of(2026, 10, 12)), 1080, 2400, settings)
        val g = engine.gridGeometry(1080, 2400, settings, state.columns, state.rows)
        assertEquals(1080 * .85f, state.columns * g.cell + (state.columns - 1) * g.gap, 1f)
        assertTrue(g.top + state.rows * g.cell + (state.rows - 1) * g.gap <= 2400 * .92f + 1f)
    }

    private fun goalsGeometry(
        period: LockPeriod,
        width: Int = 1080,
        height: Int = 2400,
        verticalOffset: Float = 0f,
        matrixScale: Float = 1f,
    ): Pair<AdaptiveMatrixEngine.GridGeometry, Int> {
        val matrix = GoalsMatrix.build(emptyList(), period, LocalDate.of(2026, 12, 1))
        val settings = OmniDotPreferences(
            preset = MatrixPreset.GOALS,
            lockPeriod = period,
            verticalOffset = verticalOffset,
            matrixScale = matrixScale,
        )
        return engine.gridGeometry(width, height, settings, matrix.columns, matrix.rows, .42f) to matrix.rows
    }

    @Test
    fun `today vessel sits under the grid on screen for month and 12 weeks`() {
        for (period in listOf(LockPeriod.THIS_MONTH, LockPeriod.LAST_12_WEEKS)) {
            val (g, rows) = goalsGeometry(period)
            val box = engine.todayVesselBox(1080, 2400, g, rows, period)!!
            assertTrue(box.top > g.top + rows * (g.cell + g.gap) - g.gap)
            assertTrue(box.bottom <= 2400f && box.left >= 0f && box.right <= 1080f)
            assertEquals(1080 * .11f, box.right - box.left, .01f)
            assertEquals(g.left, box.left, .01f)
        }
    }

    @Test
    fun `no today vessel for this year`() {
        val (g, rows) = goalsGeometry(LockPeriod.THIS_YEAR)
        assertNull(engine.todayVesselBox(1080, 2400, g, rows, LockPeriod.THIS_YEAR))
    }

    @Test
    fun `today vessel never overlaps the grid or leaves the screen at extreme settings`() {
        data class Case(val period: LockPeriod, val vo: Float, val scale: Float, val w: Int = 1080, val h: Int = 2400)
        val cases = listOf(
            Case(LockPeriod.LAST_12_WEEKS, .15f, 1f),
            Case(LockPeriod.THIS_MONTH, 0f, 1.6f),
            Case(LockPeriod.THIS_MONTH, .15f, 1.6f),
            Case(LockPeriod.LAST_12_WEEKS, .15f, 1.6f),
            Case(LockPeriod.THIS_MONTH, 0f, 1f, 1080, 1920),
            Case(LockPeriod.LAST_12_WEEKS, 0f, 1f, 1080, 1920),
        )
        for (c in cases) {
            val (g, rows) = goalsGeometry(c.period, c.w, c.h, c.vo, c.scale)
            val box = engine.todayVesselBox(c.w, c.h, g, rows, c.period) ?: continue
            val gridBottom = g.top + rows * (g.cell + g.gap) - g.gap
            assertTrue("$c top", box.top > gridBottom)
            assertTrue("$c left", box.left >= 0f)
            assertTrue("$c right", box.right <= c.w)
            assertTrue("$c bottom", box.bottom <= c.h)
        }
    }
}
