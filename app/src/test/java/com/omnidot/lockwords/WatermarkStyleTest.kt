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
        listOf(.25f, .5f, .75f).forEach {
            val y = WatermarkStyle.placeY(top, bottom, it, block)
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

    @Test
    fun `placeCentre keeps the centre and clamps the edges to the margin`() {
        val (cx, cy) = WatermarkStyle.placeCentre(.5f, .5f, 200f, 100f, 1000, 2000, 40f)
        assertEquals(500f, cx, 0f)
        assertEquals(1000f, cy, 0f)
        val (left, top) = WatermarkStyle.placeCentre(0f, 0f, 200f, 100f, 1000, 2000, 40f)
        assertEquals(40f, left - 100f, 0f)
        assertEquals(40f, top - 50f, 0f)
        val (right, bottom) = WatermarkStyle.placeCentre(1f, 1f, 200f, 100f, 1000, 2000, 40f)
        assertEquals(1000f - 40f, right + 100f, 0f)
        assertEquals(2000f - 40f, bottom + 50f, 0f)
    }

    @Test
    fun `placeCentre centres a block wider or taller than the space`() {
        val (cx, cy) = WatermarkStyle.placeCentre(0f, 1f, 1000f, 3000f, 1000, 2000, 40f)
        assertEquals(500f, cx, 0f)
        assertEquals(1000f, cy, 0f)
    }

    @Test
    fun `the tilted box is larger than the block`() {
        val (w, h) = WatermarkStyle.tiltedBox(400f, 100f)
        assertTrue(w > 400f && h > 100f)
        assertEquals(400f * 0.9781476f + 100f * 0.2079117f, w, .01f)
        assertEquals(400f * 0.2079117f + 100f * 0.9781476f, h, .01f)
    }

    @Test
    fun `watermark labels and variations match the Apple-like trio`() {
        assertEquals(listOf("Bold", "Rounded", "Poster", "Elegant", "Handwritten", "Modern", "Serif", "Mono"), WatermarkFont.entries.map { it.label })
        assertEquals("'wght' 900, 'opsz' 32", variationFor(WatermarkFont.BOLD))
        assertEquals("'wght' 600, 'opsz' 32", variationFor(WatermarkFont.CLEAN))
        assertEquals("'wght' 700, 'opsz' 72", variationFor(WatermarkFont.CLASSIC))
        assertEquals("'wght' 800", variationFor(WatermarkFont.MONO))
        assertEquals("'wght' 900", variationFor(WatermarkFont.ROUNDED))
        assertEquals("'wght' 800", variationFor(WatermarkFont.ELEGANT))
        assertEquals("'wght' 700", variationFor(WatermarkFont.HANDWRITTEN))
        assertEquals(null, variationFor(WatermarkFont.POSTER))
    }
}
