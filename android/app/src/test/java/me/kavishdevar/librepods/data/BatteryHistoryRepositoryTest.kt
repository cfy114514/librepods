package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.QueuedTestDispatcher
import org.junit.Assert.*
import org.junit.After
import org.junit.Test

class BatteryHistoryRepositoryTest {
    private val first = "AA:BB:CC:DD:EE:FF"
    private val second = "11:22:33:44:55:66"
    private fun left(level: Int) = listOf(Battery(BatteryComponent.LEFT, level, BatteryStatus.NOT_CHARGING))
    private class Clock { var elapsed = 0L; var wall = 1_000_000L }
    private var activeRepository: BatteryHistoryRepository? = null
    private fun repository(
        save: (BatteryHistorySnapshot) -> Unit = writes::add,
        load: (() -> BatteryHistorySnapshot)? = null,
        onError: (Exception) -> Unit = {},
        initial: BatteryHistorySnapshot = BatteryHistorySnapshot()
    ) = BatteryHistoryRepository(initial, dispatcher, save, { clock.elapsed }, { clock.wall }, onError, load)
        .also { activeRepository = it }

    @After fun closeRepository() {
        activeRepository?.close() ?: return
        activeRepository = null
        dispatcher.drain()
    }

    private val dispatcher = QueuedTestDispatcher(100)
    private val clock = Clock()
    private val writes = mutableListOf<BatteryHistorySnapshot>()

    private val savedLeft = BatteryHistorySnapshot().merge(first, left(80), clock.wall)
    private val savedCase = BatteryHistorySnapshot().merge(first, listOf(Battery(8, 60, BatteryStatus.NOT_CHARGING)), clock.wall)

    @Test fun aHundredThousandChangingReportsRetainOnlyLatestPendingSnapshot() {
        val repo = repository(); val writer = repo.claim()
        repeat(100_000) { clock.wall++; writer.record(first, left(it % 100)) }
        assertEquals(99, repo.snapshot().readings[BatteryComponent.LEFT]?.level)
        dispatcher.drain(); assertEquals(listOf(repo.snapshot()), writes)
    }
    @Test fun readsDoNotAcquireWriterOwnershipOrWaitForDisk() {
        val repo = repository({})
        val writer = repo.claim(); writer.record(first, left(90))
        repeat(500) { assertEquals(first, repo.snapshot().address) }
        assertTrue(writer.record(first, left(80)))
        assertEquals(80, repo.snapshot().readings[BatteryComponent.LEFT]?.level)
    }
    @Test fun aRetiredLeaseCannotReplaceOrFlushAnotherPeer() {
        val repo = repository(); val old = repo.claim(); old.record(first, left(90))
        val current = repo.claim(); current.record(second, listOf(Battery(BatteryComponent.RIGHT, 80, BatteryStatus.CHARGING)))
        assertFalse(old.record(first, left(1))); assertFalse(old.flush())
        dispatcher.drain(); assertEquals(second, writes.single().address)
        assertFalse(writes.single().readings.containsKey(BatteryComponent.LEFT))
    }
    @Test fun closingAServiceLeaseKeepsItsAcceptedFinalFlush() {
        val repo = repository(); val writer = repo.claim()
        writer.record(first, left(90)); writer.flush(); writer.close()
        assertFalse(writer.record(first, left(1))); assertFalse(writer.flush())
        dispatcher.drain(); assertEquals(listOf(repo.snapshot()), writes)
    }
    @Test fun enteredOldWritesCompleteBeforeTheReplacementWritesItsOwnSnapshot() {
        lateinit var repo: BatteryHistoryRepository
        repo = repository({ value -> writes += value; if (writes.size == 1) repo.claim().record(second, left(80)) })
        repo.claim().record(first, left(90)); dispatcher.drain()
        assertEquals(listOf(first, second), writes.map { it.address })
        assertEquals(second, repo.snapshot().address)
    }
    @Test fun repeatedLevelsAreThrottledButForceIsPreservedAcrossNewerReports() {
        val repo = repository(); val writer = repo.claim()
        writer.record(first, left(90)); dispatcher.drain()
        clock.wall++; clock.elapsed = 100; writer.record(first, left(90)); dispatcher.drain(); assertEquals(1, writes.size)
        writer.flush(); clock.wall++; writer.record(first, left(90)); dispatcher.drain()
        assertEquals(2, writes.size); assertEquals(clock.wall, writes.last().readings[BatteryComponent.LEFT]?.observedAt)
    }
    @Test fun failedSavesDoNotAdvanceTheSuccessfulSnapshotCache() {
        var attempts = 0; var errors = 0
        val repo = repository({ if (++attempts == 1) error("disk failure") else writes += it }, onError = { errors++ })
        val writer = repo.claim(); writer.record(first, left(90)); dispatcher.drain(); assertEquals(1, errors)
        writer.flush(); dispatcher.drain(); assertEquals(2, attempts); assertEquals(listOf(repo.snapshot()), writes)
    }
    @Test fun claimingAnAlreadySavedInitialSnapshotDoesNotRewriteIt() {
        val initial = BatteryHistorySnapshot().merge(first, left(90), clock.wall)
        val repo = repository(initial = initial); val writer = repo.claim(); dispatcher.drain(); assertTrue(writes.isEmpty())
        clock.wall++; writer.record(first, left(90)); dispatcher.drain(); assertEquals(listOf(repo.snapshot()), writes)
    }
    @Test fun invalidPeerAndUnavailableReadingsCannotContaminateHistory() {
        val repo = repository(); val writer = repo.claim()
        assertFalse(writer.record("bad", left(90)))
        writer.record(first, listOf(Battery(BatteryComponent.LEFT, 127, BatteryStatus.NOT_CHARGING), Battery(BatteryComponent.RIGHT, 0, BatteryStatus.NOT_CHARGING)))
        dispatcher.drain(); assertEquals(0, writes.single().readings[BatteryComponent.RIGHT]?.level)
        assertFalse(writes.single().readings.containsKey(BatteryComponent.LEFT))
    }
    @Test fun anUnchangedReportAfterTheIntervalSavesTheFreshTimestamp() {
        val repo = repository(); val writer = repo.claim()
        writer.record(first, left(90)); dispatcher.drain(); clock.elapsed = 30_000; clock.wall += 30_000
        writer.record(first, left(90)); dispatcher.drain(); assertEquals(2, writes.size)
        assertEquals(clock.wall, writes.last().readings[BatteryComponent.LEFT]?.observedAt)
    }

    @Test fun coldConstructionAndSnapshotNeverExecuteTheLoader() {
        var loads = 0
        val repo = repository({ fail("Read-only load wrote history") }, { loads++; savedLeft })
        repeat(500) { assertEquals(BatteryHistorySnapshot(), repo.snapshot()) }
        assertEquals(0, loads); dispatcher.drain(); assertEquals(1, loads)
        assertEquals(savedLeft, repo.snapshot()); assertEquals(savedLeft, repo.snapshots.value)
    }

    @Test fun claimingBeforeColdLoadDoesNotRewriteAnUnchangedFile() {
        val repo = repository(load = { savedLeft }); repo.claim().flush()
        dispatcher.drain(); assertEquals(savedLeft, repo.snapshot()); assertTrue(writes.isEmpty())
    }

    @Test fun reportsDuringColdLoadOverlayOnlyTheirComponentsAndKeepHistoricalTime() {
        val disk = BatteryHistorySnapshot().merge(first, listOf(Battery(4, 80, BatteryStatus.NOT_CHARGING),
            Battery(2, 70, BatteryStatus.CHARGING), Battery(8, 60, BatteryStatus.NOT_CHARGING)), clock.wall)
        lateinit var writer: BatteryHistoryRepository.Lease
        val repo = repository(writes::add, { clock.wall += 100; writer.record(first, left(50)); disk })
        writer = repo.claim(); dispatcher.drain()
        assertEquals(50, repo.snapshot().readings[4]?.level)
        assertEquals(clock.wall, repo.snapshot().readings[4]?.observedAt)
        assertEquals(disk.readings[2], repo.snapshot().readings[2])
        assertEquals(disk.readings[8], repo.snapshot().readings[8])
        assertEquals(listOf(repo.snapshot()), writes)
    }

    @Test fun anotherPeerDuringColdLoadCannotInheritAnyDiskComponents() {
        val repo = repository(load = { savedLeft }); repo.claim().record(second,
            listOf(Battery(2, 70, BatteryStatus.NOT_CHARGING)))
        dispatcher.drain(); assertEquals(second, repo.snapshot().address)
        assertEquals(setOf(2), repo.snapshot().readings.keys)
        assertEquals(listOf(repo.snapshot()), writes)
    }

    @Test fun switchingAwayAndBackBeforeLoadCannotResurrectDiscardedComponents() {
        val repo = repository(load = { savedCase }); val writer = repo.claim()
        writer.record(first, left(20)); writer.record(second, left(30)); writer.record(first, left(40))
        dispatcher.drain(); assertEquals(setOf(4), repo.snapshot().readings.keys)
        assertEquals(40, repo.snapshot().readings[4]?.level)
        assertEquals(listOf(repo.snapshot()), writes)
    }

    @Test fun unavailableReportsDoNotEraseSavedComponentsDuringLoad() {
        val repo = repository(load = { savedLeft })
        repo.claim().record(first, left(127)); dispatcher.drain()
        assertEquals(savedLeft, repo.snapshot()); assertTrue(writes.isEmpty())
    }

    @Test fun replacingTheWriterDuringLoadKeepsOnlyTheCurrentAcceptedPeer() {
        val repo = repository(load = { savedLeft }); val old = repo.claim()
        old.record(first, left(70)); val current = repo.claim(); current.record(second, left(60))
        assertFalse(old.record(first, left(1))); assertFalse(old.flush())
        dispatcher.drain(); assertEquals(second, writes.single().address)
        assertEquals(60, writes.single().readings[4]?.level)
    }

    @Test fun closingTheLeaseBeforeLoadKeepsItsAcceptedFinalState() {
        val repo = repository(load = { savedCase }); val writer = repo.claim()
        writer.record(first, left(50)); writer.flush(); writer.close()
        assertFalse(writer.record(first, left(1))); dispatcher.drain()
        assertEquals(setOf(4, 8), writes.single().readings.keys)
    }

    @Test fun failedColdReadCannotWriteOverTheUnreadFileAndExplicitFlushRetries() {
        var loads = 0; var errors = 0
        val repo = repository(writes::add, { if (++loads == 1) error("read failed") else savedCase }, { errors++ })
        val writer = repo.claim(); writer.record(first, left(50)); dispatcher.drain()
        assertEquals(1, loads); assertEquals(1, errors); assertTrue(writes.isEmpty())
        assertEquals(50, repo.snapshots.value.readings[4]?.level)
        writer.flush(); dispatcher.drain(); assertEquals(2, loads)
        assertEquals(setOf(4, 8), writes.single().readings.keys)
        assertEquals(writes.single(), repo.snapshots.value)
    }

    @Test fun closingBeforeTheLoaderRunsDoesNotReadOrPublish() {
        var loads = 0
        val repo = repository({ fail("Closed loader wrote") }, { loads++; BatteryHistorySnapshot() })
        closeRepository(); assertEquals(0, loads)
        assertEquals(BatteryHistorySnapshot(), repo.snapshots.value)
    }

    @Test fun anotherReadConsumerCanRetryInitialLoadingWithoutTakingWriterOwnership() {
        var attempts = 0
        val repo = repository(writes::add, { if (++attempts == 1) error("read failed") else savedCase })
        val writer = repo.claim(); writer.record(first, left(50)); dispatcher.drain(); assertTrue(writes.isEmpty())
        repo.requestInitialLoad(); repo.requestInitialLoad(); dispatcher.drain(); assertEquals(2, attempts)
        assertEquals(60, repo.snapshot().readings[8]?.level)
        assertTrue(writer.record(first, left(49))); dispatcher.drain(); assertEquals(49, writes.last().readings[4]?.level)
    }
}
