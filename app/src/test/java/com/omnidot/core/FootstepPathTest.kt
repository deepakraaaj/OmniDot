package com.omnidot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.min

class FootstepPathTest {
    private val screens = listOf(1080 to 2400, 1080 to 1920)
    private val settings = listOf(0f to 1f, -0.15f to 1f, 0.15f to 1f, 0f to 0.6f, 0f to 1.6f, -0.15f to 1.6f, 0.15f to 1.6f, 0.15f to 0.6f)

    private fun everyLayout(count: Int, check: (w: Int, h: Int, prints: List<FootstepPath.Print>) -> Unit) {
        for ((w, h) in screens) for ((offset, scale) in settings) {
            check(w, h, FootstepPath.layout(w, h, count, offset, scale))
        }
    }

    @Test
    fun `one print per day, today last and largest`() {
        for (count in listOf(1, 2, 7, 28)) everyLayout(count) { _, _, prints ->
            assertEquals(count, prints.size)
            assertTrue(prints.last().isToday)
            assertTrue(prints.dropLast(1).none { it.isToday })
            prints.dropLast(1).forEach { assertTrue(it.size < prints.last().size) }
        }
    }

    @Test
    fun `the walk descends from the oldest day at the top to today at the bottom`() {
        everyLayout(28) { _, _, prints ->
            prints.zipWithNext { a, b -> assertTrue("${a.cy} -> ${b.cy}", b.cy > a.cy) }
        }
    }

    @Test
    fun `left and right feet alternate, today is a right foot`() {
        everyLayout(28) { _, _, prints ->
            assertTrue(!prints.last().mirrored)
            prints.zipWithNext { a, b -> assertTrue(a.mirrored != b.mirrored) }
        }
    }

    @Test
    fun `every print stays on screen with a margin`() {
        for (count in listOf(1, 28)) everyLayout(count) { w, h, prints ->
            val margin = w * 0.02f
            prints.forEach {
                assertTrue("x $it", it.cx - it.reach >= margin && it.cx + it.reach <= w - margin)
                assertTrue("y $it", it.cy - it.reach >= margin && it.cy + it.reach <= h - margin)
            }
        }
    }

    @Test
    fun `the walk stays below the clock and leaves room for the copy under it`() {
        everyLayout(28) { _, h, prints ->
            assertTrue(prints.minOf { it.cy - it.reach } >= h * 0.18f)
            assertTrue(prints.maxOf { it.cy + it.reach } <= h * (0.96f - FootstepPath.COPY_ROOM) + 0.5f)
        }
        // At default settings the walk starts where the goals grid does, clear of the clock.
        assertTrue(FootstepPath.layout(1080, 2400, 28, 0f, 1f).minOf { it.cy - it.reach } >= 2400 * 0.42f - 0.5f)
    }

    @Test
    fun `prints sit inside the band for their settings`() {
        for ((w, h) in screens) for ((offset, scale) in settings) {
            val (top, bottom) = FootstepPath.band(w, h, offset, scale)
            FootstepPath.layout(w, h, 28, offset, scale).forEach {
                assertTrue("$it in $top..$bottom", it.cy - it.reach >= top - 0.5f && it.cy + it.reach <= bottom + 0.5f)
            }
        }
    }

    @Test
    fun `consecutive prints keep a stride apart`() {
        everyLayout(28) { _, _, prints ->
            prints.zipWithNext { a, b ->
                val d = hypot(a.cx - b.cx, a.cy - b.cy)
                assertTrue("$d between $a and $b", d >= 0.75f * min(a.size, b.size))
            }
        }
    }

    @Test
    fun `prints lean along the walk and the walk winds both ways`() {
        val prints = FootstepPath.layout(1080, 2400, 28, 0f, 1f)
        assertTrue(prints.all { it.angleDeg in -60f..60f })
        assertTrue(prints.any { it.angleDeg > 20f } && prints.any { it.angleDeg < -20f })
        assertTrue(prints.any { it.cx > 540f + 100f } && prints.any { it.cx < 540f - 100f })
    }

    @Test
    fun `walk and its copy end above the words block`() {
        for ((w, h) in screens) for ((offset, scale) in settings) {
            val prints = FootstepPath.layout(w, h, 28, offset, scale, WordsBlock.HEIGHT)
            val limit = h * (WordsBlock.SAFE_BOTTOM - WordsBlock.HEIGHT - FootstepPath.COPY_ROOM) + 0.5f
            assertTrue("$w x $h $offset $scale", prints.maxOf { it.cy + it.reach } <= limit)
        }
    }
}
