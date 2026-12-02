package com.omnidot.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshCoalescerTest {
    @Test fun `a burst of requests runs once`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val c = RefreshCoalescer(wait = { gate.await() }) { runs++ }
        val jobs = List(3) { launch { c.request() } }
        yield()
        gate.complete(Unit)
        jobs.forEach { it.join() }
        assertEquals(1, runs)
    }

    @Test fun `a later request runs again`() = runBlocking {
        var runs = 0
        val c = RefreshCoalescer(wait = {}) { runs++ }
        c.request()
        c.request()
        assertEquals(2, runs)
    }

    @Test fun `a request made while running gets its own run`() = runBlocking {
        val running = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var runs = 0
        val c = RefreshCoalescer(wait = {}) {
            runs++
            if (runs == 1) {
                running.complete(Unit)
                finish.await()
            }
        }
        val first = launch { c.request() }
        running.await()
        val second = launch { c.request() }
        yield()
        finish.complete(Unit)
        first.join()
        second.join()
        assertEquals(2, runs)
    }

    @Test fun `a request now skips the wait and serves the waiting ones`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val c = RefreshCoalescer(wait = { gate.await() }) { runs++ }
        val waiting = launch { c.request() }
        yield()
        c.request(now = true)
        assertEquals(1, runs)
        gate.complete(Unit)
        waiting.join()
        assertEquals(1, runs)
    }
}
