package com.omnidot.lockwords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkStyleTest {
    @Test
    fun `unknown stored values fall back to defaults`() {
        assertEquals(WatermarkFont.BOLD, WatermarkFont.fromStored("nope"))
        assertEquals(WatermarkFont.BOLD, WatermarkFont.fromStored(null))
        assertEquals(WatermarkSize.M, WatermarkSize.fromStored("nope"))
        assertEquals(WatermarkColor.WHITE, WatermarkColor.fromStored(null))
        assertEquals(WatermarkPlace.CENTRE, WatermarkPlace.fromStored("nope"))
        assertEquals(WatermarkFont.MONO, WatermarkFont.fromStored("MONO"))
    }

    @Test
    fun `all eight fonts round-trip and the old values still map`() {
        assertEquals(8, WatermarkFont.entries.size)
        WatermarkFont.entries.forEach { assertEquals(it, WatermarkFont.fromStored(it.name)) }
        listOf("BOLD", "CLEAN", "CLASSIC", "MONO").forEach { assertEquals(it, WatermarkFont.fromStored(it).name) }
        assertEquals(WatermarkFont.BOLD, WatermarkFont.fromStored("Poster"))
    }

    @Test
    fun `opacity is clamped`() {
        assertEquals(.06f, WatermarkStyle.clampOpacity(0f), 0f)
        assertEquals(.40f, WatermarkStyle.clampOpacity(.9f), 0f)
        assertEquals(.18f, WatermarkStyle.clampOpacity(.18f), 0f)
    }

    @Test
    fun `size M keeps the previous constants`() {
        assertEquals(.85f, WatermarkSize.M.width, 0f)
        assertEquals(.22f, WatermarkSize.M.maxSize, 0f)
    }

    @Test
    fun `placeY keeps the block inside the dot area`() {
        val top = 200f
        val bottom = 1000f
        val block = 100f
        WatermarkPlace.entries.forEach {
            val y = WatermarkStyle.placeY(top, bottom, it.fraction, block)
            assertTrue(y - block / 2 >= top && y + block / 2 <= bottom)
        }
        assertEquals(600f, WatermarkStyle.placeY(top, bottom, .5f, block), 0f)
        assertEquals(400f, WatermarkStyle.placeY(top, bottom, .25f, block), 0f)
        // A tall block near the edge is pushed back in.
        assertEquals(top + 350f, WatermarkStyle.placeY(top, bottom, .25f, 700f), 0f)
    }

    @Test
    fun `placeY centres a block taller than the area`() {
        assertEquals(600f, WatermarkStyle.placeY(200f, 1000f, .25f, 900f), 0f)
    }
}
