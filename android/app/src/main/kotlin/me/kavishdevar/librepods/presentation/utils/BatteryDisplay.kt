package me.kavishdevar.librepods.presentation.utils

import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.isUsable
import kotlin.math.abs

// A disconnected zero can be an empty placeholder. A live zero is a real measurement.
internal fun Battery.hasDisplayLevel() = isUsable() || (status == BatteryStatus.DISCONNECTED && level in 1..100)

/** The device list, full detail screen and case popup should agree on the limiting bud. */
internal class BatteryDisplay(readings: Set<Battery>, groupBuds: Boolean = true) {
    val left = readings.find { it.component == BatteryComponent.LEFT && it.hasDisplayLevel() }
    val right = readings.find { it.component == BatteryComponent.RIGHT && it.hasDisplayLevel() }
    val case = readings.find { it.component == BatteryComponent.CASE && it.hasDisplayLevel() }
    val headset = readings.find { it.component == BatteryComponent.HEADSET && it.hasDisplayLevel() }

    val pair = if (groupBuds && left != null && right != null && left.status == right.status &&
        (left.level == 0) == (right.level == 0) && abs(left.level - right.level) < 3
    ) {
        if (left.level <= right.level) left else right
    } else null
}
