package com.omnidot.widget

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Folds a burst of requests into one run of [action]. Each request waits ([wait], a short delay), then the first
 * one through runs [action] for every request made so far; the rest of the burst return without running it.
 * A request made while [action] runs gets a run of its own, since the data may have changed after that run read it.
 * Every caller returns only after a run that covers its request.
 */
class RefreshCoalescer(private val wait: suspend () -> Unit, private val action: suspend () -> Unit) {
    private val mutex = Mutex()
    private val requested = AtomicLong()
    private var served = 0L

    /** [now] skips the wait, for a change the user is watching; it still serves any requests already waiting. */
    suspend fun request(now: Boolean = false) {
        val ticket = requested.incrementAndGet()
        if (!now) wait()
        mutex.withLock {
            if (served >= ticket) return
            val covers = requested.get()
            action()
            served = covers
        }
    }
}
