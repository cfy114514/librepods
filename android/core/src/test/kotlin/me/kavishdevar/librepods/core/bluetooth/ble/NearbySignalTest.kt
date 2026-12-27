package me.kavishdevar.librepods.core.bluetooth.ble

import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal.Trend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NearbySignalTest {
    private val Int.ms get() = this * 1_000_000L
    private val epoch = 1_700_000_000_000L
    private fun SignalHistory.accept(dbm: Int, time: Long) = accept(NearbySample(dbm, time, epoch))
    private fun NearbySignals.earbuds(dbm: Int, time: Long) = earbuds(dbm, time, epoch + time / 1_000_000)
    private fun NearbySignals.case(dbm: Int, time: Long) = case(dbm, time, epoch + time / 1_000_000)
    private fun sample(dbm: Int) = NearbySignal(dbm, Trend.SAMPLING)

    @Test fun aReflectionCannotReverseAConsistentTrend() {
        fun measure(vararg levels: Int): NearbySignal {
            val track = SignalHistory()
            return levels.mapIndexed { index, dbm -> track.accept(dbm, index * 500.ms)!! }.last()
        }
        assertEquals(NearbySignal(-61, Trend.STRONGER), measure(-81, -80, -32, -61, -60, -112))
        assertEquals(NearbySignal(-80, Trend.WEAKER), measure(-61, -60, -112, -81, -80, -32))
        assertEquals(NearbySignal(-63, Trend.STEADY), measure(-65, -63, -67, -62, -63, -85))
        assertEquals(NearbySignal(-60, Trend.STRONGER), measure(-65, -65, -65, -60, -60, -60))
        assertEquals(NearbySignal(-65, Trend.WEAKER), measure(-60, -60, -60, -65, -65, -65))
    }

    @Test fun invalidBurstsAndReorderedSamplesNeverCreateASpuriousTrend() {
        val track = SignalHistory()
        assertNull(track.accept(-40, -1))
        for (invalid in listOf(Int.MIN_VALUE, -128, -127, 0, 1, 127, Int.MAX_VALUE)) {
            assertNull(track.accept(invalid, Long.MAX_VALUE))
        }
        assertEquals(sample(-75), track.accept(-75, 1000.ms))
        repeat(10_000) { assertNull(track.accept(-11, 1000.ms + it)) }
        assertNull(track.accept(-10, 999.ms))
        assertNull(track.accept(-1, 1249.ms))
        assertEquals(sample(-74), track.accept(-74, 1250.ms))
        assertEquals(sample(-74), track.accept(-1, 1500.ms))
        assertEquals(sample(-126), track.accept(-126, 6500.ms))
    }

    @Test fun longWalkMatchesTwoRollingMediansAndForgetsHistoryAfterASignalGap() {
        val track = SignalHistory()
        val random = Random(718)
        val samples = List(20_000) { random.nextInt(-111, -18) }
        for (i in samples.indices) {
            val actual = track.accept(samples[i], i * 250.ms)!!
            if (i < 5) {
                assertEquals(Trend.SAMPLING, actual.trend)
                continue
            }
            val old = samples.subList(i - 5, i - 2).sorted()[1]
            val latest = samples.subList(i - 2, i + 1).sorted()[1]
            assertEquals(latest, actual.dbm)
            val expected = when {
                latest >= old + 5 -> Trend.STRONGER
                latest <= old - 5 -> Trend.WEAKER
                else -> Trend.STEADY
            }
            assertEquals(expected, actual.trend)
        }
        assertEquals(sample(-28), track.accept(-28, 5_010_000.ms))
        repeat(9) { assertEquals(Trend.SAMPLING, track.accept(-84, 5_020_000.ms + it * 2_000.ms)!!.trend) }
    }

    @Test fun staleBatchedReportsExpireFromRadioTimeAndNotArrivalTime() = runTest {
        val signals = NearbySignals { testScheduler.currentTime * 1_000_000L }
        val seen = mutableListOf<NearbyReadings>()
        backgroundScope.launch { signals.readings.toList(seen) }
        runCurrent()
        assertEquals(listOf(NearbyReadings()), seen)
        advanceTimeBy(4_900)
        signals.earbuds(-70, 0)
        signals.case(-55, 4_900.ms)
        runCurrent()
        assertEquals(NearbyReadings(sample(-70), sample(-55)), seen.last())
        advanceTimeBy(99)
        signals.earbuds(-10, 0)
        signals.earbuds(-30, 5_000.ms)
        signals.earbuds(127, 4_998.ms)
        runCurrent()
        assertEquals(sample(-70), seen.last().earbuds)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(NearbyReadings(case = sample(-55), lastEarbudsAtMillis = epoch), seen.last())
        signals.earbuds(-30, 0)
        runCurrent()
        assertNull(seen.last().earbuds)
        advanceTimeBy(4_900)
        runCurrent()
        assertEquals(NearbyReadings(lastEarbudsAtMillis = epoch, lastCaseAtMillis = epoch + 4_900), seen.last())
    }

    @Test fun repeatedValidStrengthExtendsFreshnessWithoutDuplicatesOrCrossTalk() = runTest {
        val left = NearbySignals { testScheduler.currentTime * 1_000_000L }
        val right = NearbySignals { testScheduler.currentTime * 1_000_000L }
        val seen = mutableListOf<NearbyReadings>()
        backgroundScope.launch { left.readings.toList(seen) }
        runCurrent()
        left.earbuds(-62, 0)
        runCurrent()
        advanceTimeBy(4_000)
        left.earbuds(-62, 4_000.ms)
        right.case(-60, 4_000.ms)
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(listOf(NearbyReadings(), NearbyReadings(earbuds = sample(-62))), seen)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(NearbyReadings(lastEarbudsAtMillis = epoch + 4_000), seen.last())
        assertEquals(3, seen.size)
    }

    @Test fun lastSignalUsesRadioTimeAndSurvivesOnlyTheCurrentSearch() = runTest {
        val signals = NearbySignals { testScheduler.currentTime * 1_000_000L }
        val seen = mutableListOf<NearbyReadings>()
        val search = backgroundScope.launch { signals.readings.toList(seen) }
        advanceTimeBy(10_000)
        signals.case(-67, 6_000.ms)
        signals.earbuds(-40, 9_000.ms)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(NearbyReadings(lastEarbudsAtMillis = epoch + 9_000, lastCaseAtMillis = epoch + 6_000), seen.last())
        signals.case(127, 15_000.ms)
        signals.earbuds(-39, 15_000.ms)
        runCurrent()
        assertEquals(NearbyReadings(earbuds = sample(-39), lastCaseAtMillis = epoch + 6_000), seen.last())
        search.cancel()
        runCurrent()
        val next = mutableListOf<NearbyReadings>()
        backgroundScope.launch { signals.readings.toList(next) }
        runCurrent()
        assertEquals(listOf(NearbyReadings()), next)
    }

    @Test fun reopeningDoesNotReplayOldSamplesOrRetainThePreviousTrend() = runTest {
        val signals = NearbySignals { testScheduler.currentTime * 1_000_000L }
        val old = mutableListOf<NearbyReadings>()
        val job = backgroundScope.launch { signals.readings.toList(old) }
        runCurrent()
        repeat(6) {
            signals.case(-84 + it * 5, it * 250.ms)
            advanceTimeBy(250)
        }
        assertEquals(Trend.STRONGER, old.last().case?.trend)
        job.cancel()
        runCurrent()
        signals.case(-19, 1_500.ms)
        advanceTimeBy(250)
        val visible = mutableListOf<NearbyReadings>()
        backgroundScope.launch { signals.readings.toList(visible) }
        runCurrent()
        signals.case(-29, 1_500.ms)
        runCurrent()
        assertEquals(listOf(NearbyReadings()), visible)
        signals.case(-91, 1_750.ms)
        runCurrent()
        assertEquals(NearbyReadings(case = sample(-91)), visible.last())
        assertTrue(old.none { it.case?.dbm == -91 })
    }
}
