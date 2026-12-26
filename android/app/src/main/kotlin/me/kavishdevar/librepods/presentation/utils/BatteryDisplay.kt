package me.kavishdevar.librepods.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.isUsable
import kotlin.math.abs

// A disconnected zero can be an empty placeholder. A live zero is a real measurement.
internal fun Battery.hasDisplayLevel() = isUsable() || (status == BatteryStatus.DISCONNECTED && level in 1..100)

internal val Battery.isCharging: Boolean
    get() = status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING

@Composable
internal fun Battery.description(label: String): String {
    val statusText = when (status) {
        BatteryStatus.CHARGING -> stringResource(R.string.widget_charging)
        BatteryStatus.OPTIMIZED_CHARGING -> stringResource(R.string.optimized_charging)
        BatteryStatus.DISCONNECTED -> stringResource(R.string.not_connected)
        else -> null
    }
    return listOfNotNull(label, "${level}%", statusText).joinToString(", ")
}

/** The device list, full detail screen and case popup should agree on the limiting bud. */
internal class BatteryDisplay(readings: Set<Battery>, groupBuds: Boolean = true, spec: AirPodsSpec? = null) {
    // The case may still be cached when we learn the model or when the headset goes offline.
    val headset = if (spec?.hasSeparateEarbuds == true) null else readings.display(BatteryComponent.HEADSET)
    val isHeadset = spec?.isHeadset == true || headset != null
    val left = if (isHeadset) null else readings.display(BatteryComponent.LEFT)
    val right = if (isHeadset) null else readings.display(BatteryComponent.RIGHT)
    val case = if (isHeadset) null else readings.display(BatteryComponent.CASE)

    val pair = if (groupBuds && left != null && right != null && left.status == right.status &&
        (left.level == 0) == (right.level == 0) && abs(left.level - right.level) < 3
    ) {
        if (left.level <= right.level) left else right
    } else null

    private fun Set<Battery>.display(part: BatteryComponent) = find { it.component == part && it.hasDisplayLevel() }
}
