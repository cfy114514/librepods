package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatteryComponent as Component
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus as Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetHeadsetTest {
    private val reading = DeviceBattery(Component.HEADSET, 80, Status.CHARGING, BatterySource.AACP, 10L)

    @Test fun knownHeadsetKeepsOneSlotButDropsOldLevelAndChargingState() {
        val placeholder = DisplayBattery(DisplayBattery.HEADSET)
        for (model in listOf(AirPodsModel.AIRPODS_MAX_LIGHTNING, AirPodsModel.AIRPODS_MAX_USBC,
            AirPodsModel.AIRPODS_MAX_2)) {
            assertEquals(DisplayBattery(DisplayBattery.HEADSET, 80, true), headsetWidgetReading(model, setOf(reading)))
            assertEquals(placeholder, headsetWidgetReading(model, emptySet()))
            assertEquals(placeholder, headsetWidgetReading(model, setOf(reading.copy(status = Status.DISCONNECTED))))
            assertEquals(placeholder, headsetWidgetReading(model, setOf(reading.copy(level = 127))))
        }
    }

    @Test fun missingDataDoesNotInventAHeadsetButActualZeroIsRetained() {
        assertNull(headsetWidgetReading(AirPodsModel.AIRPODS_PRO_3, emptySet()))
        assertNull(headsetWidgetReading(AirPodsModel.UNKNOWN, emptySet()))
        assertEquals(DisplayBattery(DisplayBattery.HEADSET, 0, true),
            headsetWidgetReading(AirPodsModel.UNKNOWN, setOf(reading.copy(level = 0))))
    }
}
