package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Instant

class HeartRateExpiryTest {
    private val first = HeartRateSample(160, Instant.fromEpochMilliseconds(1_700_000_000_000), 100L)
    private val sample = MutableStateFlow<HeartRateSample?>(first)
    private val wake = MutableStateFlow(0L)
    private val expired = mutableListOf<HeartRateSample>()
    private var asleep = 0L

    private fun expire(reading: HeartRateSample) {
        expired += reading
        if (reading === sample.value) sample.value = null
    }

    @Test fun onlyLiveReadingsHaveAnAlertLifetimeRegardlessOfWallClockChanges() {
        val changedClock = first.copy(timestamp = Instant.fromEpochMilliseconds(0L))
        assertEquals(15_000L, changedClock.remainingLiveMillis(100))
        assertEquals(1L, changedClock.remainingLiveMillis(15_099))
        assertEquals(0L, changedClock.remainingLiveMillis(15_100))
        assertEquals(0L, changedClock.remainingLiveMillis(99))
        assertEquals(0L, first.copy(receivedElapsedMillis = null).remainingLiveMillis(101))
    }

    @Test fun aLongSleepExpiresTheReadingOnWakeWithoutAnExtraUptimeDelay() = runTest {
        backgroundScope.launch {
            sample.expireReadings(wake, { 100L + testScheduler.currentTime + asleep }, ::expire)
        }
        advanceTimeBy(200)
        asleep = 3_600_000L
        wake.value = 100L + testScheduler.currentTime + asleep
        runCurrent()
        assertSame(first, expired.single())
        assertNull(sample.value)
        repeat(10) { wake.value++ }
        advanceTimeBy(20_000)
        assertEquals(1, expired.size)
    }

    @Test fun severalShortSleepsRearmOnlyTheRemainingTime() = runTest {
        backgroundScope.launch {
            sample.expireReadings(wake, { 100L + testScheduler.currentTime + asleep }, ::expire)
        }
        repeat(3) {
            advanceTimeBy(1_000)
            asleep += 3_000
            wake.value = 100L + testScheduler.currentTime + asleep
            runCurrent()
        }
        advanceTimeBy(2_999)
        runCurrent()
        assertTrue(expired.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertSame(first, expired.single())
    }

    @Test fun lateCollectorsUseReceiptTimeAndStopWatchingRemovedPairs() = runTest {
        advanceTimeBy(15_000)
        val job = launch {
            sample.expireReadings(wake, { 100L + testScheduler.currentTime }, ::expire)
        }
        runCurrent()
        assertSame(first, expired.single())
        sample.value = first.copy(receivedElapsedMillis = 15_100)
        runCurrent()
        job.cancel()
        wake.value = 20_000
        advanceTimeBy(30_000)
        assertEquals(1, expired.size)
    }

    @Test fun wakingCannotEvictANewerReadingOrResurrectAStoppedStream() = runTest {
        backgroundScope.launch {
            sample.expireReadings(wake, { 100L + testScheduler.currentTime + asleep }, ::expire)
        }
        advanceTimeBy(1_000)
        asleep = 60_000L
        val next = first.copy(receivedElapsedMillis = 61_100)
        sample.value = next
        wake.value = 61_100L
        runCurrent()
        assertSame(next, sample.value)
        advanceTimeBy(14_999)
        assertTrue(expired.isEmpty())
        sample.value = null
        runCurrent()
        wake.value++
        advanceTimeBy(15_000)
        assertTrue(expired.isEmpty())
    }
}
