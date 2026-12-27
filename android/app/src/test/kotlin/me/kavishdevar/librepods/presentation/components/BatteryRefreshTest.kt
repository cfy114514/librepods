package me.kavishdevar.librepods.presentation.components

import me.kavishdevar.librepods.data.*
import org.junit.Assert.*
import org.junit.Test

class BatteryRefreshTest {
    private fun BatterySessionSnapshot.nextRefresh(at: Long) =
        batterySessionPresentation(address, this, at).refreshAfterMs

    private val time = 20_000_000L
    private val fresh = BatterySessionSeries(
        BatteryComponent.LEFT, state = BatterySessionPartState.DISCHARGING,
        lastReceivedAtElapsedMs = time, level = 91
    )
    private val charging = fresh.copy(component = BatteryComponent.RIGHT, state = BatterySessionPartState.CHARGING)
    private val snapshot = BatterySessionSnapshot("02:00:00:00:00:01", true, fresh, charging)

    @Test fun waitingStaleDisconnectedAndInvalidClocksNeedNoTimer() {
        assertNull(BatterySessionSnapshot(connected = true).nextRefresh(time))
        assertNull(snapshot.copy(connected = false).nextRefresh(time))
        assertNull(snapshot.nextRefresh(time - 1))
        assertNull(snapshot.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS + 1))
        assertNull(snapshot.nextRefresh(Long.MAX_VALUE))
        assertNull(snapshot.copy(left = fresh.copy(lastReceivedAtElapsedMs = -1)).nextRefresh(0))
    }

    @Test fun onlyMatureDischargeRefreshesBetweenReportsAndNeverAfterExpiry() {
        val mature = fresh.copy(
            component = BatteryComponent.HEADSET,
            observations = (0..3).map { BatterySessionObservation(time - (3 - it) * 300_000L, 94 - it) }
        )
        assertEquals(BATTERY_SESSION_MAX_GAP_MS + 1, snapshot.nextRefresh(time))
        val one = snapshot.copy(headset = mature)
        // 270 min exactly. The next millisecond belongs in the 265-minute band.
        assertEquals(1L, one.nextRefresh(time))
        assertEquals(300_000L, one.nextRefresh(time + 1))
        assertEquals(1L, one.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS))
        assertNull(one.nextRefresh(time + BATTERY_SESSION_MAX_GAP_MS + 1))
    }

    @Test fun quietSessionOnlyWakesForVisibleChanges() {
        fun changes(levels: List<Int>, interval: Long = 300_000L): List<Long> {
            val single = fresh.copy(component = BatteryComponent.HEADSET, level = levels.last(),
                observations = levels.mapIndexed { index, level ->
                    BatterySessionObservation(time - (levels.lastIndex - index) * interval, level)
                })
            val one = snapshot.copy(headset = single)
            var at = time
            return buildList {
                repeat(20) {
                    val delay = one.nextRefresh(at) ?: return@buildList
                    assertTrue(delay > 0)
                    at += delay
                    add(at - time)
                }
            }
        }
        val stale = BATTERY_SESSION_MAX_GAP_MS + 1
        assertEquals(listOf(stale), changes(listOf(88, 88, 88, 88)))
        assertEquals(listOf(stale), changes(listOf(4, 3, 2, 1)))
        assertEquals(listOf(180_001L, stale), changes(listOf(90, 89, 88, 87)))
        // At a slow drain the estimate can cross the 12 h admission limit between reports.
        assertEquals(listOf(192L, 193L, stale), changes(listOf(84, 83, 82) + List(10) { 81 }, 225_000L + 1))
    }

    @Test fun twoIndependentEarbudReportsScheduleTheEarliestExpirationFirst() {
        val delayed = snapshot.copy(right = charging.copy(lastReceivedAtElapsedMs = time - 200_000))
        assertEquals(100_001L, delayed.nextRefresh(time))
        assertEquals(200_000L, delayed.nextRefresh(time + 100_001))
        assertNull(delayed.nextRefresh(time + 300_001))
    }
}
