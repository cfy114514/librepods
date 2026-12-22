package me.kavishdevar.librepods.core.bluetooth.aacp

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ControlConnectionTest {
    @Test fun openedSocketStaysWithCaller() = runBlocking {
        val closed = AtomicInteger()
        assertTrue(connectWithin(abort = { closed.incrementAndGet() }) { true })
        assertEquals(0, closed.get())
    }

    @Test fun refusesOrFailsToOpenWithoutLeakingTheSocket() = runBlocking {
        val closed = AtomicInteger()
        assertFalse(connectWithin(abort = { closed.incrementAndGet() }) { false })
        assertFalse(connectWithin(abort = { closed.incrementAndGet() }) { throw IOException() })
        assertEquals(2, closed.get())
    }

    @Test fun timeoutClosesBlockedSocketAndDiscardsItsLateSuccess() = runBlocking {
        val release = CountDownLatch(1)
        val closed = AtomicInteger()
        val result = connectWithin(250, abort = {
            closed.incrementAndGet()
            release.countDown()
        }) {
            check(release.await(3, TimeUnit.SECONDS))
            true
        }
        assertFalse(result)
        assertEquals(1, closed.get())
        assertTrue(connectWithin(abort = { closed.incrementAndGet() }) { true })
        assertEquals(1, closed.get())
    }

    @Test fun cancellationInterruptsAnInFlightConnectionExactlyOnce() = runBlocking {
        val release = CountDownLatch(1)
        val started = CompletableDeferred<Unit>()
        val closed = AtomicInteger()
        val opening = launch(Dispatchers.IO) {
            connectWithin(abort = {
                closed.incrementAndGet()
                release.countDown()
            }) {
                started.complete(Unit)
                check(release.await(3, TimeUnit.SECONDS))
                throw IOException()
            }
            fail("Parent cancellation must propagate")
        }
        withTimeout(2_000) {
            started.await()
            opening.cancelAndJoin()
        }
        assertTrue(opening.isCancelled)
        assertEquals(1, closed.get())
    }

    @Test fun replacedOwnersAndDevicesDoNotReusePendingActionIds() {
        val sessions = List(2048) { nextControlSession() }
        assertTrue(sessions.all { it > 0 })
        assertEquals(sessions.size, sessions.toSet().size)
    }
}
