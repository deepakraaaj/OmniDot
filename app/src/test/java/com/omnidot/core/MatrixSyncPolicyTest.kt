package com.omnidot.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixSyncPolicyTest {
    @Test fun `chains when lock updates are on`() = assertTrue(MatrixSyncPolicy.shouldChain(automaticUpdates = true, widgetCount = 0))
    @Test fun `chains for a placed widget with lock updates off`() = assertTrue(MatrixSyncPolicy.shouldChain(automaticUpdates = false, widgetCount = 1))
    @Test fun `stops with lock updates off and no widget`() = assertFalse(MatrixSyncPolicy.shouldChain(automaticUpdates = false, widgetCount = 0))
    @Test fun `chains while widgets of several kinds are placed`() = assertTrue(MatrixSyncPolicy.shouldChain(automaticUpdates = false, widgetCount = 3))
}
