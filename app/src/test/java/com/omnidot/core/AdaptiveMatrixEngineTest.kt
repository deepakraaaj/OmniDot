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
        val g = engine.gridGeometry(1080, 2400, OmniDotPreferences(dailyLineEnabled = false), columns = 7, rows = 6)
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
        val tight = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .2f, dailyLineEnabled = false), columns = 15, rows = 25)
        val loose = engine.gridGeometry(1080, 2400, OmniDotPreferences(dotSpacing = .8f, dailyLineEnabled = false), columns = 15, rows = 25)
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
        val settings = OmniDotPreferences(preset = MatrixPreset.YEAR_PROGRESS, heightStretch = 2f, dailyLineEnabled = false)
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
        dailyLine: Boolean = false,
    ): Pair<AdaptiveMatrixEngine.GridGeometry, Int> {
        val matrix = GoalsMatrix.build(emptyList(), period, LocalDate.of(2026, 12, 1))
        val settings = OmniDotPreferences(
            preset = MatrixPreset.GOALS,
            lockPeriod = period,
            verticalOffset = verticalOffset,
            matrixScale = matrixScale,
            dailyLineEnabled = dailyLine,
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

    private val lineOff = OmniDotPreferences(dailyLineEnabled = false)
    private val wordsLimit = WordsBlock.SAFE_BOTTOM - WordsBlock.HEIGHT

    private fun gridBottom(g: AdaptiveMatrixEngine.GridGeometry, rows: Int) = g.top + rows * g.cell + (rows - 1) * g.gap

    /** Bottom of a time matrix as drawn: the grid, or the label under it (baseline plus descent) when it sits below. */
    private fun contentBottom(g: AdaptiveMatrixEngine.GridGeometry, rows: Int, label: LabelPosition, width: Int = 1080): Float {
        val bottom = gridBottom(g, rows)
        if (label != LabelPosition.BELOW) return bottom
        return bottom + engine.labelBaselineOffset(width, g.cell) + engine.labelTextSize(width) * AdaptiveMatrixEngine.LABEL_DESCENT
    }

    @Test
    fun `daily line is on by default and its words block reserves room only when on`() {
        assertTrue(OmniDotPreferences().dailyLineEnabled)
        assertEquals(.075f, WordsBlock.fraction(OmniDotPreferences()), 0f)
        assertEquals(0f, WordsBlock.fraction(lineOff), 0f)
    }

    @Test
    fun `line off leaves every layout unchanged`() {
        // Values pinned from the layout before the words block existed.
        fun geometry(preset: MatrixPreset, period: LockPeriod, h: Int, vo: Float, scale: Float, cols: Int, rows: Int, gap: Float? = null) =
            lineOff.copy(preset = preset, lockPeriod = period, verticalOffset = vo, matrixScale = scale).let {
                if (gap == null) engine.gridGeometry(1080, h, it, cols, rows) else engine.gridGeometry(1080, h, it, cols, rows, gap)
            }
        val year = geometry(MatrixPreset.YEAR_PROGRESS, LockPeriod.THIS_MONTH, 2400, 0f, 1f, 21, 18)
        assertEquals(81f, year.left, .01f); assertEquals(1008f, year.top, .01f); assertEquals(28.6875f, year.cell, .001f)
        val life = geometry(MatrixPreset.LIFE_IN_WEEKS, LockPeriod.THIS_MONTH, 1920, .15f, 1.6f, 72, 58)
        assertEquals(1017.6f, life.top, .01f); assertEquals(13.226474f, life.cell, .001f); assertEquals(-194.39996f, life.left, .01f)
        val month = geometry(MatrixPreset.GOALS, LockPeriod.THIS_MONTH, 2400, 0f, 1f, 7, 5, .42f)
        assertEquals(1165.9286f, month.top, .01f); assertEquals(96.428566f, month.cell, .001f)
        val weeks = geometry(MatrixPreset.GOALS, LockPeriod.LAST_12_WEEKS, 2400, .15f, 1.6f, 7, 12, .42f)
        assertEquals(100.08658f, weeks.left, .01f); assertEquals(1080f, weeks.top, .01f); assertEquals(92.418785f, weeks.cell, .001f)

        for (period in listOf(LockPeriod.THIS_MONTH, LockPeriod.LAST_12_WEEKS)) for (h in listOf(2400, 1920)) {
            val (g, rows) = goalsGeometry(period, height = h)
            assertEquals(engine.todayVesselBox(1080, h, g, rows, period), engine.todayVesselBox(1080, h, g, rows, period, WordsBlock.fraction(lineOff)))
        }
        val box = engine.todayVesselBox(1080, 2400, month, 5, LockPeriod.THIS_MONTH, WordsBlock.fraction(lineOff))!!
        assertEquals(81.00006f, box.left, .01f); assertEquals(1858.0714f, box.top, .01f)
        assertEquals(199.80006f, box.right, .01f); assertEquals(2006.5714f, box.bottom, .01f)

        assertEquals(1008f to 1980f, FootstepPath.band(1080, 2400, 0f, 1f, WordsBlock.fraction(lineOff)))
        for ((w, h) in listOf(1080 to 2400, 1080 to 1920)) for (vo in listOf(-.15f, 0f, .15f)) for (scale in listOf(.6f, 1f, 1.6f)) {
            assertEquals(FootstepPath.band(w, h, vo, scale), FootstepPath.band(w, h, vo, scale, WordsBlock.fraction(lineOff)))
            assertEquals(FootstepPath.layout(w, h, 28, vo, scale), FootstepPath.layout(w, h, 28, vo, scale, WordsBlock.fraction(lineOff)))
        }
    }

    @Test
    fun `goals grid and vessel end above the words block`() {
        val settings = OmniDotPreferences()
        for (period in listOf(LockPeriod.THIS_MONTH, LockPeriod.LAST_12_WEEKS)) {
            val (g, rows) = goalsGeometry(period, dailyLine = true)
            val box = engine.todayVesselBox(1080, 2400, g, rows, period, WordsBlock.fraction(settings))
            assertTrue("$period has a vessel", box != null)
            assertTrue("$period box ${box!!.bottom}", box.bottom <= 2400 * wordsLimit + .5f)
            assertTrue("$period grid", gridBottom(g, rows) < box.top)
        }
    }

    @Test
    fun `time matrices end above the words block`() {
        for (preset in listOf(MatrixPreset.YEAR_PROGRESS, MatrixPreset.LIFE_IN_WEEKS)) for (label in LabelPosition.values()) for (h in listOf(2400, 1920)) {
            val settings = OmniDotPreferences(preset = preset, labelPosition = label)
            val state = engine.fitToWidth(engine.stateFor(settings, LocalDate.of(2026, 10, 12)), 1080, h, settings)
            val g = engine.gridGeometry(1080, h, settings, state.columns, state.rows)
            assertTrue("$preset $label $h", contentBottom(g, state.rows, label) <= h * wordsLimit + .5f)
        }
    }

    @Test
    fun `extreme offset never puts words below the safe line`() {
        val today = LocalDate.of(2026, 12, 1)
        for (h in listOf(2400, 1920)) {
            val limit = h * wordsLimit + .5f
            for (period in LockPeriod.values()) {
                val (g, rows) = goalsGeometry(period, height = h, verticalOffset = .15f, matrixScale = 1.6f, dailyLine = true)
                assertTrue("$period $h grid", gridBottom(g, rows) <= limit)
                val box = engine.todayVesselBox(1080, h, g, rows, period, WordsBlock.HEIGHT) ?: continue
                assertTrue("$period $h vessel", box.bottom <= limit)
            }
            for (preset in listOf(MatrixPreset.YEAR_PROGRESS, MatrixPreset.LIFE_IN_WEEKS)) for (label in LabelPosition.values()) {
                val settings = OmniDotPreferences(preset = preset, labelPosition = label, verticalOffset = .15f, matrixScale = 1.6f)
                val state = engine.fitToWidth(engine.stateFor(settings, today), 1080, h, settings)
                val g = engine.gridGeometry(1080, h, settings, state.columns, state.rows)
                assertTrue("$preset $label $h", contentBottom(g, state.rows, label) <= limit)
            }
            val walk = FootstepPath.layout(1080, h, 28, .15f, 1.6f, WordsBlock.HEIGHT)
            assertTrue("walk $h", walk.maxOf { it.cy + it.reach } + h * FootstepPath.COPY_ROOM <= limit)
        }
    }

    @Test
    fun `the label under a time matrix ends above the words block at any spacing and height`() {
        for (h in listOf(2400, 1920)) for (preset in listOf(MatrixPreset.YEAR_PROGRESS, MatrixPreset.LIFE_IN_WEEKS))
            for (spacing in listOf(.1f, .3f)) for (stretch in listOf(.5f, 1f, 2f)) for (offset in listOf(-.15f, .15f)) {
                val settings = OmniDotPreferences(
                    preset = preset, labelPosition = LabelPosition.BELOW, dotSpacing = spacing,
                    heightStretch = stretch, verticalOffset = offset, matrixScale = 1.6f,
                )
                val state = engine.fitToWidth(engine.stateFor(settings, LocalDate.of(2026, 10, 12)), 1080, h, settings)
                val g = engine.gridGeometry(1080, h, settings, state.columns, state.rows)
                val baseline = gridBottom(g, state.rows) + engine.labelBaselineOffset(1080, g.cell)
                val case = "$preset $h spacing=$spacing stretch=$stretch offset=$offset"
                assertTrue("$case baseline ${baseline / h}", baseline <= h * wordsLimit)
                assertTrue("$case descent", contentBottom(g, state.rows, LabelPosition.BELOW) <= h * wordsLimit + .5f)
            }
    }

    @Test
    fun `words start below content and leave room`() {
        val top = engine.wordsTop(2400 * (WordsBlock.SAFE_BOTTOM - WordsBlock.HEIGHT), 2400)
        assertEquals(2400 * (WordsBlock.SAFE_BOTTOM - WordsBlock.HEIGHT) + 48f, top, .01f)
        assertTrue(WordsBlock.SAFE_BOTTOM * 2400 - top >= 0f)
    }

    @Test
    fun `large size still ends above the safe line`() {
        val width = 1080
        val height = 2400
        val settings = OmniDotPreferences()
        val views = listOf(
            settings.copy(preset = MatrixPreset.YEAR_PROGRESS),
            settings.copy(preset = MatrixPreset.LIFE_IN_WEEKS),
            settings.copy(preset = MatrixPreset.GOALS),
            settings.copy(preset = MatrixPreset.GOALS, vesselShape = com.omnidot.vessel.VesselShape.FOOTSTEPS),
        )
        // A 90-char line at 0.5 em per character, wrapped to the text width, plus a 0.8x attribution line.
        val charsPerLine = { size: Float -> (width * (1f - 2 * .075f) / (size * .5f)).toInt() }
        val heightAt = { size: Float, maxLines: Int ->
            val lines = minOf(maxLines, (90 + charsPerLine(size) - 1) / charsPerLine(size))
            lines * size * 1.2f + size * .4f + size * .8f * 1.2f
        }
        views.forEach { view ->
            val contentBottom = (WordsBlock.SAFE_BOTTOM - WordsBlock.fraction(view)) * height
            val top = engine.wordsTop(contentBottom, height)
            val room = WordsBlock.SAFE_BOTTOM * height - top
            val fit = engine.fitDailyLine(width, com.omnidot.lockwords.LineSize.L.scale, room, heightAt)
            assertTrue(fit != null)
            assertTrue(top + heightAt(fit!!.size, fit.maxLines) <= WordsBlock.SAFE_BOTTOM * height)
        }
    }

    @Test
    fun `default watermark style keeps the old colour`() {
        assertEquals(0x2EFFFFFF, engine.watermarkColor(OmniDotPreferences()))
    }
}
