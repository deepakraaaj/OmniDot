package com.omnidot.data

import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatermarkPositionPrefsTest {
    private val x = floatPreferencesKey("watermark_x")
    private val y = floatPreferencesKey("watermark_y")

    @Test
    fun `absent keys read as null`() {
        val values = mutablePreferencesOf()
        assertNull(values[x])
        assertNull(values[y])
    }

    @Test
    fun `the setter coerces both into 0 to 1`() {
        val values = mutablePreferencesOf()
        writeWatermarkPosition(values, -.3f, 1.7f)
        assertEquals(0f, values[x]!!, 0f)
        assertEquals(1f, values[y]!!, 0f)
        writeWatermarkPosition(values, .25f, .75f)
        assertEquals(.25f, values[x]!!, 0f)
        assertEquals(.75f, values[y]!!, 0f)
    }

    @Test
    fun `reset clears both`() {
        val values = mutablePreferencesOf()
        writeWatermarkPosition(values, .4f, .6f)
        clearWatermarkPosition(values)
        assertNull(values[x])
        assertNull(values[y])
    }
}
