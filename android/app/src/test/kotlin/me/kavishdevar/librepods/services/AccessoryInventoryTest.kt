package me.kavishdevar.librepods.services

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AccessoryInventoryTest {
    private val a = MacAddress("02:00:00:00:00:01")
    private val b = MacAddress("02:00:00:00:00:02")
    private val c = MacAddress("02:00:00:00:00:03")
    private val main = TestScope(StandardTestDispatcher())
    private val jobs = ArrayDeque<Runnable>()
    private val io = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) { jobs.addLast(block) }
    }
    private var allowed = true
    private val busy = mutableListOf<Boolean>()
    private val tracked = mutableSetOf<MacAddress>()
    private val calls = mutableListOf<String>()
    private val errors = mutableListOf<RuntimeException>()
    private val screens = mutableListOf<Set<MacAddress>>()
    private val inventory = AccessoryInventory(
        main, { allowed }, { if (busy.lastOrNull() != it) busy += it }, tracked::contains,
        read = { name: String, confirmed ->
            calls += "read $name $confirmed"
            when (name) {
                "inaccessible" -> throw SecurityException()
                "unpaired" -> null
                else -> ControlReport.AVAILABLE
            }
        },
        deliver = { name, profile, result, cached ->
            if (name == "retired") throw IllegalStateException()
            calls += "deliver $name $profile $result $cached"
        },
        failed = { errors.add(it) }, io = io
    )

    private fun refresh(vararg devices: Pair<MacAddress, String>) {
        inventory.refresh({ mapOf(*devices) }) { screens += it }
        main.runCurrent()
    }

    private fun drain() {
        main.runCurrent()
        while (jobs.isNotEmpty()) {
            jobs.removeFirst().run()
            main.runCurrent()
        }
    }

    @After fun finish() {
        inventory.reset()
        main.cancel()
    }

    @Test fun newerBroadcastsWinOverTheSlowInitialSnapshot() {
        refresh(a to "old", c to "headphones")
        assertEquals(listOf(true), busy)
        inventory.forget(a)
        inventory.discover(b, "new", fromProfile = true)
        drain()
        // The old address can only be protected from reconciliation, never read or recreated.
        assertTrue(screens.single().containsAll(listOf(b, c)))
        assertEquals(listOf("read new false", "read headphones false",
            "deliver new true null AVAILABLE", "deliver headphones false null AVAILABLE").sorted(), calls.sorted())
        assertEquals(listOf(true, false), busy)
    }

    @Test fun duplicateReportsKeepBothTheRealProfileAndTheStrongestReply() {
        inventory.discover(a, "buds")
        main.runCurrent()
        repeat(100) {
            inventory.discover(a, "buds", fromProfile = it == 1)
            inventory.discover(a, "buds", result = if (it == 3) ControlReport.AVAILABLE else ControlReport.UNKNOWN)
        }
        drain()
        assertEquals(listOf("read buds false", "deliver buds true AVAILABLE AVAILABLE"), calls)
        tracked += a
        inventory.discover(a, "buds")
        assertEquals("deliver buds false null AVAILABLE", calls.last())
        assertEquals(1, calls.count { it.startsWith("read") })
    }

    @Test fun detachInvalidatesAReplyAndRetractsTheProfileBeforeDelivery() {
        inventory.discover(a, "first", true, ControlReport.AVAILABLE)
        inventory.discover(b, "second", true)
        main.runCurrent()
        jobs.removeFirst().run()
        jobs.removeFirst().run()
        inventory.detached(a)
        inventory.detached(b)
        drain()
        assertEquals(listOf("read first true", "read second false", "deliver second false null AVAILABLE"), calls)
    }

    @Test fun unpairingAndRepairingTheSameAddressDiscardsOnlyTheOldOwner() {
        inventory.discover(a, "before", true)
        main.runCurrent()
        jobs.removeFirst().run()
        inventory.forget(a)
        inventory.discover(a, "after")
        drain()
        assertEquals(listOf("read before false", "read after false", "deliver after false null AVAILABLE"), calls)
    }

    @Test fun aNewBondSupersedesThePrePairReadAndRetainsAnAttachedProfile() {
        inventory.discover(a, "unpaired", fromProfile = true)
        main.runCurrent()
        jobs.removeFirst().run()
        inventory.paired(a, "paired")
        drain()
        assertEquals(listOf("read unpaired false", "read paired false", "deliver paired true null AVAILABLE"), calls)
        assertEquals(listOf(true, false), busy)
    }

    @Test fun newerEmptySnapshotRetiresAnEarlierDeviceReadEvenWithoutAnUnpairBroadcast() {
        inventory.discover(a, "ghost", fromProfile = true)
        main.runCurrent()
        refresh()
        // The second (inventory) worker returns before the per-device reader.
        jobs.removeLast().run()
        drain()
        assertTrue(screens.single().isEmpty())
        assertFalse(calls.any { it.startsWith("deliver") })
        assertFalse(busy.last())
    }

    @Test fun radioResetServiceReplacementAndRevocationRejectLateReturns() {
        refresh(a to "radio")
        jobs.removeFirst().run()
        inventory.reset()
        drain()
        assertTrue(screens.isEmpty())
        refresh(b to "discarded")
        jobs.removeFirst().run()
        refresh(c to "only")
        drain()
        assertEquals(listOf(setOf(c)), screens)
        inventory.discover(a, "revoked")
        main.runCurrent()
        jobs.removeFirst().run()
        allowed = false
        drain()
        assertEquals(listOf("deliver only false null AVAILABLE"), calls.filter { it.startsWith("deliver") })
        assertFalse(busy.last())
    }

    @Test fun aFailedReadNeverLooksLikeAnEmptyAdapterAndDoesNotStopOtherAddresses() {
        inventory.refresh({ throw SecurityException() }) { screens += it }
        drain()
        assertTrue(inventory.incomplete.value)
        inventory.refresh({ null }) { screens += it }
        assertFalse(inventory.incomplete.value)
        drain()
        assertTrue(inventory.incomplete.value)
        assertTrue(screens.isEmpty())
        refresh(a to "inaccessible", b to "unpaired", c to "available")
        drain()
        assertEquals(2, errors.size)
        assertTrue(inventory.incomplete.value)
        assertEquals(listOf("deliver available false null AVAILABLE"), calls.filter { it.startsWith("deliver") })
        assertFalse(busy.last())
        refresh()
        drain()
        assertFalse(inventory.incomplete.value)
        assertTrue(screens.last().isEmpty())
    }

    @Test fun retryKeepsExistingOwnersAndOnlyRecoversTheMissingPair() {
        tracked += a
        refresh(a to "unchanged", b to "retired")
        drain()
        assertTrue(inventory.incomplete.value)
        assertFalse(busy.last())
        assertEquals(1, errors.size)
        refresh(a to "unchanged", b to "restored")
        drain()
        assertFalse(inventory.incomplete.value)
        assertEquals(listOf("read retired false", "read restored false", "deliver restored false null AVAILABLE"), calls)
        inventory.discover(c, "inaccessible")
        drain()
        assertTrue(inventory.incomplete.value)
        inventory.reset()
        assertFalse(inventory.incomplete.value)
    }

    @Test fun anExceptionFromARetiredReadDoesNotPutTheNewSessionInAnErrorState() {
        inventory.discover(a, "inaccessible")
        main.runCurrent()
        jobs.removeFirst().run()
        inventory.reset()
        refresh(b to "new")
        drain()
        assertFalse(inventory.incomplete.value)
        assertTrue(errors.isEmpty())
        assertEquals("deliver new false null AVAILABLE", calls.last())
    }

    @Test fun aFailedSupersededSnapshotCannotReopenTheRetryPrompt() {
        inventory.refresh({ throw SecurityException() }) { screens += it }
        main.runCurrent()
        jobs.removeFirst().run()
        refresh(b to "new")
        drain()
        assertFalse(inventory.incomplete.value)
        assertTrue(errors.isEmpty())
        assertEquals(listOf(setOf(b)), screens)
    }

    @Test fun verifiedCacheSkipsASecondBinderTripAndRetiresAnAlreadyRunningRead() {
        inventory.discover(a, "buds")
        main.runCurrent()
        jobs.removeFirst().run()
        inventory.discover(a, "buds", fromProfile = true, verifiedCache = true)
        drain()
        assertEquals(listOf("read buds false", "deliver buds true null AVAILABLE"), calls)
        assertFalse(busy.last())
    }

    @Test fun twentyBlockedReadsUseAtMostFourWorkersWhileMainCanKeepServingActions() = runBlocking {
        val ui = Thread.currentThread()
        val start = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val finished = CompletableDeferred<Unit>()
        val concurrent = AtomicInteger()
        val peak = AtomicInteger()
        val delivered = mutableListOf<Int>()
        val peers = (0 until 20).associateBy { MacAddress("02:00:00:00:01:" + it.toString(16).padStart(2, '0')) }
        val source = AccessoryInventory<Int>(
            main = this, current = { true }, loading = { if (!it) finished.complete(Unit) },
            known = { false },
            read = { _, _ ->
                assertNotSame(ui, Thread.currentThread())
                val count = concurrent.incrementAndGet()
                peak.updateAndGet { maxOf(it, count) }
                start.complete(Unit)
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS))
                    ControlReport.AVAILABLE
                } finally {
                    concurrent.decrementAndGet()
                }
            },
            deliver = { id, _, _, _ ->
                assertSame(ui, Thread.currentThread())
                delivered += id
            },
            failed = { throw it }
        )
        source.refresh({
            assertNotSame(ui, Thread.currentThread())
            peers
        }) { assertEquals(peers.keys, it) }
        try {
            withTimeout(5_000) { start.await() }
            repeat(50) { yield() }
            assertTrue(delivered.isEmpty())
            assertFalse(finished.isCompleted)
        } finally {
            release.countDown()
        }
        withTimeout(5_000) { finished.await() }
        assertTrue(peak.get() in 1..4)
        assertEquals((0 until 20).toList(), delivered.sorted())
    }
}
