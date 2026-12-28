package com.omnidot.update

import com.omnidot.BuildConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdatesTest {
    @Test fun `only a higher number is newer`() {
        for ((a, b) in listOf("1.10.0" to "1.9.9", "1.1" to "1.0.9", "2" to "1.9")) assertTrue("$a over $b", isNewer(a, b))
        for ((a, b) in listOf("1.1.0" to "1.1.0", "1.1" to "1.1.0", "1.0.9" to "1.1.0", "beta" to "1.0", "" to "1.0", "1.x" to "1.0")) {
            assertFalse("$a over $b", isNewer(a, b))
        }
    }

    @Test fun `the version comes from where the latest page leads`() {
        assertEquals("1.4.0", versionIn("https://github.com/a/b/releases/tag/v1.4.0"))
        assertNull(versionIn("https://github.com/a/b/releases"))
        assertNull(versionIn("https://github.com/login?to=/tag/v1/x"))
        assertNull(versionIn(null))
    }

    @Test fun `what is new is written for this version`() {
        val json = File("src/main/assets/whats-new.json").readText()
        assertEquals(BuildConfig.VERSION_NAME, JSONObject(json).getString("version"))
        assertTrue(readNews(json).size in 1..6)
    }

    @Test fun `unreadable news is no news`() {
        assertEquals(emptyList<String>(), readNews("<html>"))
        assertEquals(emptyList<String>(), readNews("{}"))
    }
}
