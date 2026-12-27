package me.kavishdevar.librepods.core.data.heartrate

import kotlin.time.Instant
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import org.junit.Assert.*
import org.junit.Test

class HeartRateMonitoringTest {
    private val now = Instant.fromEpochMilliseconds(1_700_000_000_000)
    private val waiting = AppleState(hrmState = BuddyState.WAITING)
    private val settings = AppleSettings(hrmAlertEnabled = true, hrmAlertThreshold = 150)
    private fun payload(bpm: Int) = ByteArray(18).apply { this[1] = bpm.toByte() }

    @Test fun onlyKnownModelsWithTheSensorCanStartMonitoring() {
        assertFalse(AirPodsModel.UNKNOWN.supportsHeartRate())
        assertFalse(AirPodsModel.AIRPODS_PRO_1.supportsHeartRate())
        assertTrue(AirPodsModel.AIRPODS_PRO_3.supportsHeartRate())
    }

    @Test fun alertsAndLiveDisplaysRequireTheSameActiveReading() {
        for (value in 0..255) {
            val reading = HeartRateSample(value, now)
            for (mode in BuddyState.entries) {
                val current = AppleState(hrmState = mode, currentHeartRate = reading)
                val live = mode == BuddyState.ACTIVE && value in 1..254
                assertEquals(live, current.liveHeartRate != null)
                assertEquals(live && value > 150, current.alertSample(settings, true) != null)
                assertNull(current.alertSample(settings, false))
            }
        }
    }

    @Test fun lateSamplesCannotReactivateMonitoring() {
        val stopped = AppleState()
        assertSame(stopped, stopped.withHeartRateReport(payload(155), now, 100L))
    }

    @Test fun rejectsInvalidOrIncompleteReadings() {
        for (bytes in listOf(ByteArray(17), ByteArray(19), payload(0), payload(255),
            payload(170).apply { this[17] = 1 })) {
            assertSame(waiting, waiting.withHeartRateReport(bytes, now, 100L))
        }
    }

    @Test fun alertRequiresOptInLiveConnectionAndStrictThresholdCrossing() {
        val high = waiting.withHeartRateReport(payload(170), now, 100L)
        assertEquals(BuddyState.ACTIVE, high.hrmState)
        assertEquals(100L, high.currentHeartRate?.receivedElapsedMillis)
        assertEquals(170, high.alertSample(settings, true)?.bpm)
        assertNull(high.alertSample(settings.copy(hrmAlertEnabled = false), true))
        assertNull(high.alertSample(settings.copy(hrmAlertThreshold = 170), true))
        assertNull(high.alertSample(settings, false))
        assertNull(high.copy(hrmState = BuddyState.INACTIVE).alertSample(settings, true))
        assertNull(waiting.withHeartRateReport(payload(119), now, 100L).alertSample(settings.copy(hrmAlertThreshold = 0), true))
    }

    @Test fun expiryOnlyRemovesTheExactSampleAndReturnsToWaiting() {
        val first = waiting.withHeartRateReport(payload(151), now, 100L)
        val old = first.currentHeartRate!!
        val latest = first.withHeartRateReport(payload(155), now, 100L)
        assertSame(latest, latest.expireHeartRate(old))
        val expired = latest.expireHeartRate(latest.currentHeartRate!!)
        assertEquals(BuddyState.WAITING, expired.hrmState)
        assertNull(expired.currentHeartRate)
        assertNull(expired.alertSample(settings, true))
        assertEquals(90, expired.withHeartRateReport(payload(90), now, 100L).currentHeartRate?.bpm)
    }
}
