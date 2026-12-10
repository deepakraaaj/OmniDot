package com.omnidot.lockwords

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineStyleTest {
    @Test
    fun `unknown stored values fall back to defaults`() {
        assertEquals(LineFont.CLEAN, LineFont.fromStored(null))
        assertEquals(LineFont.CLEAN, LineFont.fromStored("X"))
        assertEquals(LineFont.MONO, LineFont.fromStored("MONO"))
        assertEquals(LineSize.M, LineSize.fromStored(null))
        assertEquals(LineSize.M, LineSize.fromStored("X"))
        assertEquals(LineSize.L, LineSize.fromStored("L"))
    }

    @Test
    fun `sizes scale in order`() {
        assertTrue(LineSize.S.scale < LineSize.M.scale)
        assertTrue(LineSize.M.scale < LineSize.L.scale)
        assertEquals(1f, LineSize.M.scale, 0f)
    }

    @Test
    fun `labels and variations match the Apple-like trio and old names still map`() {
        assertEquals(listOf("Modern", "Serif", "Mono"), LineFont.entries.map { it.label })
        assertEquals(listOf("CLEAN", "CLASSIC", "MONO"), LineFont.entries.map { it.name })
        assertEquals("'wght' 500, 'opsz' 20", variationFor(LineFont.CLEAN))
        assertEquals("'wght' 500, 'opsz' 24", variationFor(LineFont.CLASSIC))
        assertEquals("'wght' 500", variationFor(LineFont.MONO))
        assertEquals("'wght' 400, 'opsz' 20", variationFor(LineFont.CLEAN, attribution = true))
        assertEquals("'wght' 400, 'opsz' 24", variationFor(LineFont.CLASSIC, attribution = true))
        assertEquals("'wght' 400", variationFor(LineFont.MONO, attribution = true))
    }
}
