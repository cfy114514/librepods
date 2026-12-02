package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.QueuedTestDispatcher
import me.kavishdevar.librepods.VirtualTimeDispatcher
import org.junit.Assert.*
import org.junit.Test

class PacketLogHistoryTest {
    private val dispatcher = QueuedTestDispatcher(100)

    private val saved = mutableListOf<Set<String>>()

    @Test fun delayedLoadMergesOlderHistoryBeforeNewPacketsWithinCapacity() {
        val history = PacketLogHistory(dispatcher, { linkedSetOf("old-1", "old-2") }, saved::add, capacity = 3, windowMillis = 0)
        history.add("new-1"); history.add("new-2"); dispatcher.drain()
        assertEquals(linkedSetOf("old-2", "new-1", "new-2"), history.flow.value)
        assertEquals(listOf(history.flow.value), saved)
        history.close(); dispatcher.drain()
    }
    @Test fun clearingBeforeLoadDoesNotResurrectSavedHistory() {
        val history = PacketLogHistory(dispatcher, { setOf("old") }, saved::add, windowMillis = 0)
        history.add("pending"); history.clear(); history.add("after-clear"); dispatcher.drain()
        assertEquals(setOf("after-clear"), history.flow.value)
        assertEquals(listOf(setOf("after-clear")), saved)
        history.close(); dispatcher.drain()
    }
    @Test fun initialRestorationDoesNotRewriteOrDeleteHistory() {
        val history = PacketLogHistory(dispatcher, { setOf("old") }, saved::add, windowMillis = 0)
        dispatcher.drain(); assertEquals(setOf("old"), history.flow.value); assertTrue(saved.isEmpty())
        assertFalse(history.add("old")); dispatcher.drain(); assertTrue(saved.isEmpty())
        history.close(); dispatcher.drain()
    }
    @Test fun aHundredThousandPacketsPublishOneBoundedLatestSnapshot() {
        val history = PacketLogHistory(dispatcher, { emptySet() }, saved::add, capacity = 1000, windowMillis = 0)
        repeat(100_000) { history.add("packet-$it") }; dispatcher.drain()
        assertEquals(1, saved.size); assertEquals(1000, saved.single().size)
        assertEquals("packet-99000", saved.single().first()); assertEquals("packet-99999", saved.single().last())
        history.close(); dispatcher.drain()
    }
    @Test fun clearDuringAnEnteredWriteIsImmediateAndPersistsAfterIt() {
        lateinit var history: PacketLogHistory
        history = PacketLogHistory(dispatcher, { emptySet() }, { value ->
            assertFalse(Thread.holdsLock(history.buffer))
            saved += value
            if (saved.size == 1) { history.clear(); assertTrue(history.flow.value.isEmpty()) }
        }, windowMillis = 0)
        history.add("entered"); dispatcher.drain()
        assertEquals(listOf(setOf("entered"), emptySet<String>()), saved)
        assertTrue(history.flow.value.isEmpty()); history.close(); dispatcher.drain()
    }
    @Test fun newPacketsDuringAnEnteredWriteRemainPendingAndSaveNext() {
        lateinit var history: PacketLogHistory
        history = PacketLogHistory(dispatcher, { emptySet() }, { value ->
            saved += value
            if (saved.size == 1) repeat(500) { history.add("new-$it") }
        }, windowMillis = 0)
        history.add("first"); dispatcher.drain()
        assertEquals(2, saved.size); assertEquals(501, saved.last().size); assertTrue(saved.last().contains("new-499"))
        history.close(); dispatcher.drain()
    }
    @Test fun failedSaveDoesNotKillFuturePersistence() {
        var errors = 0; var writes = 0
        val history = PacketLogHistory(dispatcher, { emptySet() }, { if (++writes == 1) error("disk failure") else saved += it }, windowMillis = 0, onError = { errors++ })
        history.add("first"); dispatcher.drain(); assertEquals(1, errors)
        history.add("next"); dispatcher.drain(); assertEquals(listOf(setOf("first", "next")), saved)
        history.close(); dispatcher.drain()
    }
    @Test fun packetsInsideTheWindowArePublishedAtTheOriginalDeadline() {
        val time = VirtualTimeDispatcher()
        PacketLogHistory(time, { setOf("restored") }, saved::add).use { history ->
            time.drain()
            history.add("first")
            time.advanceTo(999)
            history.add("last")
            assertEquals(setOf("restored"), history.flow.value)
            assertTrue(saved.isEmpty())
            time.advanceTo(1000)
            assertEquals(listOf(linkedSetOf("restored", "first", "last")), saved)
            assertEquals(saved.single(), history.flow.value)
            time.advanceTo(2000)
            assertEquals(1, saved.size)
        }
        time.drain()
    }
    @Test fun loadAndSaveNeverHoldTheProducerMonitor() {
        lateinit var history: PacketLogHistory
        history = PacketLogHistory(dispatcher, { assertFalse(Thread.holdsLock(history.buffer)); setOf("old") }, { assertFalse(Thread.holdsLock(history.buffer)) }, windowMillis = 0)
        history.add("new"); dispatcher.drain(); assertEquals(setOf("old", "new"), history.flow.value)
        history.close(); dispatcher.drain()
    }
}
