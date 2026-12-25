package me.kavishdevar.librepods.presentation.utils

import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import org.junit.Assert.*
import org.junit.Test

class BatteryDisplayTest {
    private val left = Battery(BatteryComponent.LEFT, 72, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 1)
    private val right = left.copy(component = BatteryComponent.RIGHT, level = 70)

    @Test fun combinedReadingUsesTheLowerLevelAndHonorsSeparateDisplay() {
        val readings = setOf(left, right)
        assertEquals(right, BatteryDisplay(readings).pair)
        assertNull(BatteryDisplay(readings, groupBuds = false).pair)
        assertNull(BatteryDisplay(setOf(left, right.copy(level = 69))).pair)
        assertNull(BatteryDisplay(setOf(left, right.copy(status = BatteryStatus.CHARGING))).pair)
        assertNull(BatteryDisplay(setOf(left.copy(level = 1), right.copy(level = 0))).pair)
        assertEquals(0, BatteryDisplay(setOf(left.copy(level = 0), right.copy(level = 0))).pair?.level)
    }

    @Test fun onlyLiveZeroAndPlausibleCachedPercentagesAreVisible() {
        for (level in listOf(-1, 0, 1, 99, 100, 101, 127, 255)) {
            for (status in BatteryStatus.entries) {
                val actual = left.copy(level = level, status = status)
                val expected = when (status) {
                    BatteryStatus.UNKNOWN -> false
                    BatteryStatus.DISCONNECTED -> level in 1..100
                    else -> level in 0..100
                }
                assertEquals(actual.toString(), expected, actual.hasDisplayLevel())
            }
        }
    }
}
