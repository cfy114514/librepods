package me.kavishdevar.librepods.presentation.screens

import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal.Trend
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbySignalCueTest {
    private val cue = NearbySignalCue()

    private fun tick(dbm: Int, at: Long, trend: Trend = Trend.STRONGER) =
        cue.update(NearbySignal(dbm, trend), at)

    @Test fun selectingAnAlreadyStrongSignalDoesNotReplayIt() {
        cue.select(NearbySignal(-74, Trend.STRONGER))
        assertFalse(tick(-74, 0))
        assertFalse(tick(-72, 2_000))
        assertFalse(tick(-70, 4_000))
        assertTrue(tick(-69, 4_100))
        assertFalse(tick(-69, 10_000))
        assertFalse(tick(-72, 12_000))
    }

    @Test fun burstsNeverQueueHapticsOrCatchUpWhenTheSignalDrops() {
        assertTrue(tick(-74, 30))
        assertFalse(tick(-64, 1_529))
        assertFalse(tick(-65, 1_530))
        assertFalse(tick(-64, 2_000))
        assertTrue(tick(-59, 3_000))
        assertTrue(tick(-54, 4_500))
    }

    @Test fun aNewApproachCanStartFurtherAwayButDoesNotBypassTheCooldown() {
        assertTrue(tick(-44, 0))
        assertFalse(cue.update(null, 1))
        assertFalse(tick(-71, 100, Trend.SAMPLING))
        assertFalse(tick(-60, 500))
        assertFalse(tick(-59, 2_000, Trend.WEAKER))
        assertFalse(tick(-67, 2_500, Trend.STEADY))
        assertTrue(tick(-58, 2_800))
        cue.select(null)
        assertFalse(tick(-73, 3_100))
        assertFalse(tick(-72, 4_700))
        assertTrue(tick(-68, 4_800))
    }

    @Test fun anExistingReadingDoesNotBecomeATickWhenTheOtherMeterChanges() {
        val stable = NearbySignal(-40, Trend.STRONGER)
        cue.select(stable)
        repeat(500) { assertFalse(cue.update(stable, it * 2_000L)) }
        assertFalse(cue.update(null, 1_000_000))
        assertFalse(tick(-90, 1_000_100, Trend.SAMPLING))
        assertTrue(tick(-80, 1_000_200))
    }
}
