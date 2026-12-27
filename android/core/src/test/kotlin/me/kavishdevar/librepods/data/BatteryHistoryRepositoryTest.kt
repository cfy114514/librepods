package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.QueuedTestDispatcher
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatteryComponent as Part
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus as Status
import org.junit.Assert.*
import org.junit.After
import org.junit.Test

class BatteryHistoryRepositoryTest {
    private val first = "AA:BB:CC:DD:EE:FF"
    private val second = "11:22:33:44:55:66"
    private fun left(level: Int) = listOf(Battery(BatteryComponent.LEFT, level, BatteryStatus.NOT_CHARGING))
    private fun nearby(level: Int, time: Long, part: Part = Part.LEFT) =
        DeviceBattery(part, level, Status.NOT_CHARGING, BatterySource.BUDS_ADVERT, time)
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

    @Test fun delayedNearbyReportsCannotRegressFreshComponentsButCanFillGaps() {
        val repo = repository()
        val writer = repo.claim()
        val at = clock.wall
        assertTrue(writer.record(first, left(71)))
        val mixed = setOf(nearby(24, at - 400), nearby(0, at - 800, Part.CASE))
        assertTrue(writer.recordNearby(first, mixed))
        assertEquals(BatteryHistoryReading(71, at), repo.snapshot().readings[BatteryComponent.LEFT])
        assertEquals(BatteryHistoryReading(0, at - 800), repo.snapshot().readings[BatteryComponent.CASE])
        assertFalse(writer.recordNearby(first, setOf(nearby(10, at - 900, Part.CASE))))
        assertFalse(writer.recordNearby(first, setOf(nearby(24, at))))
        assertFalse(writer.recordNearby(first, setOf(nearby(24, at + 10))))
        assertFalse(writer.recordNearby(first, setOf(nearby(24, 0))))
        assertFalse(writer.recordNearby(second, setOf(nearby(24, at))))
        assertEquals(first, repo.snapshot().address)
        assertFalse(writer.recordNearby(first, setOf(nearby(81, at, Part.HEADSET))))
        dispatcher.drain()
        assertEquals(listOf(repo.snapshot()), writes)
    }

    @Test fun aSlowInitialReadProtectsNewerLevelsWithoutLosingOtherNearbyComponents() {
        val disk = BatteryHistorySnapshot().merge(first, left(76), clock.wall - 100)
        val repo = repository(load = { disk })
        val writer = repo.claim()
        val radioTime = clock.wall - 3_000
        val delayed = setOf(nearby(20, radioTime), nearby(14, radioTime, Part.CASE))
        assertTrue(writer.recordNearby(first, delayed))
        dispatcher.drain()
        assertEquals(disk.readings[BatteryComponent.LEFT], repo.snapshot().readings[BatteryComponent.LEFT])
        assertEquals(BatteryHistoryReading(14, radioTime), repo.snapshot().readings[BatteryComponent.CASE])
        assertEquals(listOf(repo.snapshot()), writes)
    }

    @Test fun onlyAvailableAdvertisedComponentsGetTheirOwnReportTime() {
        val repo = repository()
        val writer = repo.claim()
        val at = clock.wall
        val report = setOf(
            nearby(0, at - 300, Part.RIGHT),
            nearby(12, at - 600),
            nearby(80, at - 800),
            nearby(41, at - 500, Part.CASE).copy(source = BatterySource.CASE_ADVERT, status = Status.CHARGING)
        )
        assertFalse(writer.recordNearby("?", report))
        assertTrue(writer.recordNearby(first, report))
        val expected = mapOf(
            BatteryComponent.LEFT to BatteryHistoryReading(12, at - 600),
            BatteryComponent.RIGHT to BatteryHistoryReading(0, at - 300),
            BatteryComponent.CASE to BatteryHistoryReading(41, at - 500)
        )
        assertEquals(expected, repo.snapshot().readings)
        assertFalse(writer.recordNearby(first, setOf(
            nearby(1, at).copy(source = BatterySource.AACP),
            nearby(90, at).copy(status = Status.DISCONNECTED),
            nearby(72, at).copy(status = Status.UNKNOWN),
            nearby(127, at, Part.RIGHT),
            nearby(-1, at, Part.CASE)
        )))
        dispatcher.drain()
        assertEquals(expected, writes.single().readings)
    }

    @Test fun aNewLeaseKeepsTheLatestNearbySnapshotAndRejectsRetiredWriters() {
        val repo = repository()
        val old = repo.claim()
        repeat(100_000) {
            assertTrue(old.recordNearby(first, setOf(nearby(it % 101, ++clock.wall))))
        }
        val current = repo.claim()
        assertFalse(old.recordNearby(first, setOf(nearby(10, ++clock.wall))))
        assertTrue(current.recordNearby(first, setOf(nearby(12, ++clock.wall))))
        current.close()
        dispatcher.drain()
        assertEquals(BatteryHistoryReading(12, clock.wall), writes.single().readings[BatteryComponent.LEFT])
    }

    @Test fun stableNearbyLevelsDoNotPublishOrQueueAWriteOnEveryAdvertisement() {
        val repo = repository()
        val writer = repo.claim()
        assertTrue(writer.recordNearby(first, setOf(nearby(75, clock.wall))))
        dispatcher.drain()
        val before = repo.snapshot()
        repeat(29_999) {
            clock.wall++
            clock.elapsed++
            assertFalse(writer.recordNearby(first, setOf(nearby(75, clock.wall))))
        }
        dispatcher.drain()
        assertSame(before, repo.snapshot())
        assertEquals(listOf(before), writes)
        clock.wall++
        clock.elapsed++
        assertTrue(writer.recordNearby(first, setOf(nearby(75, clock.wall))))
        dispatcher.drain()
        assertEquals(2, writes.size)
        assertEquals(clock.wall, writes.last().readings[BatteryComponent.LEFT]?.observedAt)
        clock.wall++
        assertTrue(writer.recordNearby(first, setOf(nearby(74, clock.wall))))
        dispatcher.drain()
        assertEquals(74, writes.last().readings[BatteryComponent.LEFT]?.level)
        writer.close()
        assertFalse(writer.recordNearby(first, setOf(nearby(72, ++clock.wall))))
    }

    @Test fun aClockCorrectionCanRepairAnImpossibleFutureReading() {
        val repo = repository()
        val writer = repo.claim()
        writer.record(first, left(92))
        clock.wall -= 60_000
        assertTrue(writer.recordNearby(first, setOf(nearby(70, clock.wall - 500))))
        assertEquals(BatteryHistoryReading(70, clock.wall - 500), repo.snapshot().readings[BatteryComponent.LEFT])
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
