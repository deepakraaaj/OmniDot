package com.omnidot.core

object MatrixSyncPolicy {
    /** The midnight chain runs while the lock screen updates itself or a home-screen widget needs to roll over. */
    fun shouldChain(automaticUpdates: Boolean, widgetCount: Int): Boolean = automaticUpdates || widgetCount > 0
}
