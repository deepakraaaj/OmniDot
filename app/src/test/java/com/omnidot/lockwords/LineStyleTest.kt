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
}
