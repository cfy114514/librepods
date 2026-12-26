package me.kavishdevar.librepods.data

import kotlin.random.Random
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.devices.AirPodsModel
import org.junit.Assert.*
import org.junit.Test

class HeadsetBatterySessionTest {
    private val address = "02:00:00:00:00:04"
    private var time = 1_000L
    private val repository = BatterySessionRepository { time }
    private val lease = repository.claim()
    private val link = requireNotNull(lease.connect(address, AirPodsModel.AIRPODS_MAX_USBC))
    private val snapshot get() = repository.snapshots.value
    private val headset get() = requireNotNull(batterySessionPresentation(address, snapshot, time).headset)

    private fun receive(level: Int, status: Int = 2) {
        val packet = BatteryInfoPacket.parse(byteArrayOf(4, 0, 4, 0, 4, 0, 1, 1, 1, level.toByte(), status.toByte(), 1))
        assertTrue(packet.isCompleteReport)
        assertTrue(link.recordReceived(packet.batteries.sessionBatteries(), time))
    }

    @Test fun oneGenuineSeriesProjectsAndExpiresWithoutInventedBudPoints() {
        assertEquals(BatterySessionEstimateState.WAITING, headset.state)
        repeat(4) {
            if (it != 0) time += 300_000
            receive(90 - it)
        }
        assertEquals(BatteryComponent.HEADSET, headset.component)
        assertEquals(BatterySessionEstimateState.ROUGH_ESTIMATE, headset.state)
        assertEquals(255, headset.roughRemainingMinutes)
        assertEquals(listOf(90, 89, 88, 87), headset.points.map { it.level })
        assertTrue(snapshot.left.observations.isEmpty() && snapshot.right.observations.isEmpty())
        val other = batterySessionPresentation("02:00:00:00:00:05", snapshot, time)
        assertEquals(BatterySessionEstimateState.DISCONNECTED, other.headset?.state)
        assertNull(other.headset?.level)
        time += BATTERY_SESSION_MAX_GAP_MS + 1
        assertEquals(BatterySessionEstimateState.STALE, headset.state)
        assertNull(headset.roughRemainingMinutes)
        receive(81)
        assertEquals(listOf(81), headset.points.map { it.level })
    }

    @Test fun invalidChargingRollbackAndReplacementCannotReplayAnOldTrend() {
        receive(0)
        assertEquals(0, headset.level)
        for (status in listOf(1, 5)) {
            time++
            receive(33, status)
            assertEquals(BatterySessionEstimateState.CHARGING, headset.state)
            assertEquals(33, headset.level)
            assertTrue(headset.points.isEmpty())
        }
        time++
        receive(127)
        assertEquals(BatterySessionEstimateState.UNAVAILABLE, headset.state)
        time++
        receive(53)
        time = 20
        val max = Battery(BatteryComponent.HEADSET, 45, BatteryStatus.NOT_CHARGING)
        assertFalse(link.recordReceived(listOf(max), time))
        assertEquals(BatterySessionEstimateState.CLOCK_CHANGED, headset.state)
        assertTrue(headset.points.isEmpty())
        time++
        assertTrue(link.recordReceived(listOf(max), time))
        time++
        assertTrue(link.recordReceived(listOf(max, max), time))
        assertEquals(BatterySessionEstimateState.UNAVAILABLE, headset.state)
        link.close()
        assertEquals(BatterySessionEstimateState.DISCONNECTED, headset.state)
        val replacement = requireNotNull(lease.connect(address, AirPodsModel.AIRPODS_PRO_3))
        assertFalse(link.recordReceived(listOf(max), ++time))
        assertFalse(replacement.recordReceived(listOf(max), ++time))
        assertNull(snapshot.headset)
        assertTrue(replacement.recordReceived(listOf(max.copy(component = BatteryComponent.LEFT)), ++time))
        assertEquals(45, snapshot.left.level)
    }

    @Test fun theSingleAndDualNativeReducersAgreeOnIrregularDischargeAndChargeReports() {
        val random = Random(767)
        val dual = BatterySessionRepository { time }
        val pair = requireNotNull(dual.claim().connect(address, AirPodsModel.AIRPODS_4_ANC))
        val statuses = intArrayOf(1, 2, 2, 2, 2, 2, 2, 4, 5, 0)
        repeat(5_000) {
            time += random.nextLong(1, 340_000)
            val single = Battery(BatteryComponent.HEADSET, random.nextInt(-1, 102), statuses.random(random))
            val left = single.copy(component = BatteryComponent.LEFT)
            assertEquals(pair.recordReceived(listOf(left), time), link.recordReceived(listOf(single), time))
            val expected = dual.snapshots.value
            assertEquals(expected.left.copy(component = BatteryComponent.HEADSET), snapshot.headset)
            val result = batterySessionPresentation(address, expected, time)
            assertEquals(result.left.copy(component = BatteryComponent.HEADSET), headset)
        }
    }
}
