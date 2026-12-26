package me.kavishdevar.librepods.presentation.components

import me.kavishdevar.librepods.data.*
import org.junit.Assert.*
import org.junit.Test

class BatteryRefreshTest {
    private val time = 20_000_000L
    private val fresh = BatterySessionSeries(
        BatteryComponent.LEFT, state = BatterySessionPartState.DISCHARGING,
        lastReceivedAtElapsedMs = time, level = 91
    )
    private val charging = fresh.copy(component = BatteryComponent.RIGHT, state = BatterySessionPartState.CHARGING)
    private val snapshot = BatterySessionSnapshot(connected = true, left = fresh, right = charging)

    @Test fun waitingStaleDisconnectedAndInvalidClocksNeedNoTimer() {
        assertNull(BatterySessionSnapshot(connected = true).nextRefresh(time))
        assertNull(snapshot.copy(connected = false).nextRefresh(time))
        assertNull(snapshot.nextRefresh(time - 1))
        assertNull(snapshot.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS + 1))
        assertNull(snapshot.nextRefresh(Long.MAX_VALUE))
        assertNull(fresh.copy(lastReceivedAtElapsedMs = -1).nextRefresh(0))
    }

    @Test fun onlyMatureDischargeRefreshesBetweenReportsAndNeverAfterExpiry() {
        val mature = fresh.copy(
            component = BatteryComponent.HEADSET,
            observations = (0..3).map { BatterySessionObservation(time - (3 - it) * 300_000L, 94 - it) }
        )
        assertEquals(BATTERY_SESSION_MAX_GAP_MS + 1, snapshot.nextRefresh(time))
        val one = snapshot.copy(headset = mature)
        assertEquals(30_000L, one.nextRefresh(time))
        assertEquals(1L, one.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS))
        assertNull(one.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS + 1))
    }

    @Test fun twoIndependentEarbudReportsScheduleTheEarliestExpirationFirst() {
        val delayed = snapshot.copy(right = charging.copy(lastReceivedAtElapsedMs = time - 200_000))
        assertEquals(100_001L, delayed.nextRefresh(time))
        assertEquals(200_000L, delayed.nextRefresh(time + 100_001))
        assertNull(delayed.nextRefresh(time + 300_001))
    }
}
