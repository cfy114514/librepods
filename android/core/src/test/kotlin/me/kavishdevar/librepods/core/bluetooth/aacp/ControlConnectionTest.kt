package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ControlConnectionTest {
    @Test fun simultaneousRequestsDoNotQueueAnotherOpenAfterFailure() = runBlocking {
        val attempts = ControlAttempts()
        val release = CompletableDeferred<Unit>()
        var opens = 0
        val jobs = List(512) {
            async(start = CoroutineStart.UNDISPATCHED) {
                attempts.open(7) {
                    opens++
                    release.await()
                    false
                }
            }
        }
        release.complete(Unit)
        for (job in jobs) assertFalse(job.await())
        assertEquals(1, opens)
        assertTrue(attempts.open(7) { true })
    }

    @Test fun newGenerationWaitsForTeardownButCancelledAndDuplicateWaitersDoNotOwnIt() = runBlocking {
        val attempts = ControlAttempts()
        val closed = CompletableDeferred<Unit>()
        val events = mutableListOf<Int>()
        val old = async(start = CoroutineStart.UNDISPATCHED) {
            attempts.open(1) {
                events += 1
                closed.await()
                events += 2
                false
            }
        }
        fun reconnect() = async(start = CoroutineStart.UNDISPATCHED) {
            attempts.open(2) { events += 3; true }
        }
        reconnect().cancelAndJoin()
        val next = reconnect()
        val duplicate = reconnect()
        assertEquals(listOf(1), events)
        closed.complete(Unit)
        assertFalse(old.await())
        assertTrue(next.await())
        assertFalse(duplicate.await())
        assertEquals(listOf(1, 2, 3), events)
    }

    @Test fun cancellationReleasesTheSocketClaim() = runBlocking {
        val attempts = ControlAttempts()
        val opening = launch(start = CoroutineStart.UNDISPATCHED) {
            attempts.open(10) { CompletableDeferred<Boolean>().await() }
        }
        opening.cancelAndJoin()
        assertTrue(attempts.open(10) { true })
    }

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
