package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.QueuedTestDispatcher
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SessionWritesTest {
    private val dispatcher = QueuedTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private val queue = SessionWrites(scope, 41)
    private val sent = mutableListOf<Int>()

    @After fun close() {
        scope.cancel()
        dispatcher.drain()
    }

    @Test fun discreteCommandsKeepTheirOrderBetweenSliderEdits() {
        repeat(1000) { i -> assertTrue(queue.offer(41, "level") { sent += i }) }
        assertTrue(queue.offer(41) { sent += 1 })
        assertTrue(queue.offer(41) { sent += 2 })
        assertTrue(queue.offer(41, "level") { sent += 3 })
        assertTrue(queue.offer(41, "eq") { sent += 4 })
        assertTrue(queue.offer(41, "level") { sent += 5 })
        assertTrue(sent.isEmpty())
        dispatcher.drain()
        assertEquals(listOf(999, 1, 2, 3, 4, 5), sent)
    }

    @Test fun arrivingWhileTheWriterIsBlockedStillMergesOnlyAdjacentEdits() {
        queue.offer(41, "tone") {
            assertTrue(queue.canFinish("tone"))
            queue.offer(41, "tone") {
                queue.offer(41) { sent += 3 }
                queue.offer(41, "tone") { sent += 4 }
                if (queue.canFinish("tone")) sent += 2
            }
            if (queue.canFinish("tone")) sent += 1
        }
        dispatcher.drain()
        assertEquals(listOf(2, 3, 4), sent)
        scope.cancel()
        assertFalse(queue.canFinish("tone"))
    }

    @Test fun aDisconnectDuringAWriteDiscardsTheRest() {
        queue.offer(41) { sent += 1; scope.cancel() }
        queue.offer(41) { sent += 2 }
        dispatcher.drain()
        assertFalse(queue.offer(41) { sent += 3 })
        assertEquals(listOf(1), sent)
    }

    @Test fun aReconnectionRejectsEventsFromTheOldScreen() {
        val next = SessionWrites(scope, 42)
        assertFalse(next.offer(41) { sent += 1 })
        assertFalse(queue.offer(42) { sent += 2 })
        assertTrue(next.offer(42) { sent += 3 })
        dispatcher.drain()
        assertEquals(listOf(3), sent)
    }

    @Test fun aBlockedDeviceCannotAccumulateUnboundedWork() {
        repeat(64) { i -> assertTrue(queue.offer(41) { sent += i }) }
        assertFalse(queue.offer(41) { fail() })
        dispatcher.drain()
        assertEquals((0 until 64).toList(), sent)
        assertTrue(queue.offer(41) { sent += 64 })
        dispatcher.drain()
        assertEquals(64, sent.last())
    }
}
