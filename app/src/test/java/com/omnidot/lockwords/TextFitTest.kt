package com.omnidot.lockwords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFitTest {
    private val heightAt = { size: Float, lines: Int -> size * 1.25f * lines }

    @Test fun `fits at full size when room allows`() {
        assertEquals(LineFit(40f, 3, false), TextFit.dailyLine(heightAt, room = 200f, start = 40f, min = 20f))
    }

    @Test fun `shrinks before ellipsizing`() {
        // 3 lines at size s need 3.75 s; room 100 -> s <= 26.67, so 26
        assertEquals(LineFit(26f, 3, false), TextFit.dailyLine(heightAt, room = 100f, start = 40f, min = 20f))
    }

    @Test fun `ellipsizes at minimum size when still too tall`() {
        // at min 20: 3 lines = 75, 2 lines = 50
        assertEquals(LineFit(20f, 2, true), TextFit.dailyLine(heightAt, room = 60f, start = 40f, min = 20f))
        assertEquals(LineFit(20f, 1, true), TextFit.dailyLine(heightAt, room = 30f, start = 40f, min = 20f))
    }

    @Test fun `returns null when not even one line fits`() {
        assertNull(TextFit.dailyLine(heightAt, room = 20f, start = 40f, min = 20f))
    }

    @Test fun `watermark splits into balanced lines`() {
        assertEquals(listOf("DRINK", "MORE", "WATER"), TextFit.watermarkLines("drink more water"))
        assertEquals(listOf("NO", "SUGAR"), TextFit.watermarkLines("no sugar"))
        assertEquals(listOf("DRINKWATER"), TextFit.watermarkLines("drinkwater"))
    }

    @Test fun `blank watermark gives no lines`() {
        assertTrue(TextFit.watermarkLines("   ").isEmpty())
        assertTrue(TextFit.watermarkLines("").isEmpty())
    }

    @Test fun `unbroken watermark shrinks to fit`() {
        val text = "DRINKWATERDRINKWATER"
        val widthAt = { size: Float -> size * 0.6f * text.length }
        val size = TextFit.watermarkSize(widthAt, targetWidth = 918f, maxSize = 200f)
        assertTrue(widthAt(size) <= 918f)
        assertTrue(size > 70f)
        assertEquals(200f, TextFit.watermarkSize(widthAt, targetWidth = 1e6f, maxSize = 200f), 0f)
    }
}
