package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatteryComponent as Component
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus as Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetHeadsetTest {
    private val peer = "AA:BB:CC:DD:EE:01"
    private val other = "AA:BB:CC:DD:EE:02"
    private val now = 800_000_000L
    private val reading = DeviceBattery(Component.HEADSET, 80, Status.CHARGING, BatterySource.AACP, 10L)

    private fun single(
        model: AirPodsModel,
        live: Set<DeviceBattery>,
        history: BatteryHistorySnapshot = BatteryHistorySnapshot(),
        show: Boolean = true, time: Long = now, days: Int = 7
    ) = deviceBatteryReadings(model, peer, live, history, show, time, days).singleOrNull()

    @Test fun knownHeadsetKeepsOneSlotButDropsOldLevelAndChargingState() {
        val placeholder = DisplayBattery(DisplayBattery.HEADSET)
        for (model in listOf(AirPodsModel.AIRPODS_MAX_LIGHTNING, AirPodsModel.AIRPODS_MAX_USBC,
            AirPodsModel.AIRPODS_MAX_2)) {
            assertEquals(DisplayBattery(DisplayBattery.HEADSET, 80, true), single(model, setOf(reading)))
            assertEquals(placeholder, single(model, emptySet()))
            assertEquals(placeholder, single(model, setOf(reading.copy(status = Status.DISCONNECTED))))
            assertEquals(placeholder, single(model, setOf(reading.copy(level = 127))))
        }
    }

    @Test fun missingDataDoesNotInventAHeadsetButActualZeroIsRetained() {
        assertNull(single(AirPodsModel.AIRPODS_PRO_3, emptySet()))
        assertNull(single(AirPodsModel.UNKNOWN, emptySet()))
        assertEquals(DisplayBattery(DisplayBattery.HEADSET, 0, true),
            single(AirPodsModel.UNKNOWN, setOf(reading.copy(level = 0))))
    }

    @Test fun historyUsesItsOwnComponentAndCannotSuggestChargingOrBorrowAnotherDevice() {
        val model = AirPodsModel.AIRPODS_MAX_USBC
        val missing = DisplayBattery(DisplayBattery.HEADSET)
        val stored = BatteryHistorySnapshot().merge(peer, setOf(reading).sessionBatteries(), now)
        val expected = DisplayBattery(DisplayBattery.HEADSET, 80, historical = true, observedAt = now)
        assertEquals(expected, single(model, emptySet(), stored))
        assertEquals(expected, single(AirPodsModel.UNKNOWN, emptySet(), stored))
        assertEquals(expected, single(model, setOf(reading.copy(status = Status.DISCONNECTED)), stored))
        assertEquals(missing, single(model, emptySet(), stored, show = false))
        assertEquals(missing, single(model, emptySet(), stored.copy(address = other)))
        assertEquals(missing, single(model, emptySet(), stored, time = now - 1))
        assertEquals(DisplayBattery(DisplayBattery.HEADSET, 0, true),
            single(model, setOf(reading.copy(level = 0)), stored))
        for (days in listOf(1, 7, 30)) {
            val boundary = now + days * 86_400_000L
            assertEquals(expected, single(model, emptySet(), stored, time = boundary, days = days))
            assertEquals(missing, single(model, emptySet(), stored, time = boundary + 1, days = days))
        }
    }

    @Test fun unrelatedCachedComponentsCannotChangeAKnownFormFactor() {
        val left = reading.copy(component = Component.LEFT, level = 40)
        val mixed = setOf(left, reading)
        val stored = BatteryHistorySnapshot().merge(peer, mixed.sessionBatteries(), now)
        val buds = deviceBatteryReadings(AirPodsModel.AIRPODS_PRO_2_USBC, peer, mixed, stored, true, now, 7)
        assertEquals(3, buds.size)
        assertTrue(buds.none { it.component == DisplayBattery.HEADSET })
        assertEquals(40, buds.first().level)
        val max = requireNotNull(single(AirPodsModel.AIRPODS_MAX_2, setOf(left), stored))
        assertTrue(max.historical)
        assertFalse(max.charging)
        assertEquals(80, max.level)
    }
}
