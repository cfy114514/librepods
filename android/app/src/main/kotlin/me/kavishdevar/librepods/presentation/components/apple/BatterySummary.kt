package me.kavishdevar.librepods.presentation.components.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.BatteryDisplay
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.utils.rememberRelativeTime

private data class Reading(val battery: Battery, val icon: String, val label: Int)

private fun BatteryDisplay.entries(spec: AirPodsSpec): List<Reading> = buildList {
    fun icon(type: DeviceComponent, fallback: String) =
        spec.components.find { it.type == type }?.iconName ?: fallback

    if (headset != null) {
        add(Reading(headset, icon(DeviceComponent.HEADSET, "AirPodsMax"), R.string.headphones))
    } else {
        if (pair != null) {
            add(Reading(pair, spec.genericIconName, R.string.headphones))
        } else {
            left?.let { add(Reading(it, icon(DeviceComponent.LEFT, "AirPodsPro3Left"), R.string.left)) }
            right?.let { add(Reading(it, icon(DeviceComponent.RIGHT, "AirPodsPro3Right"), R.string.right)) }
        }
        case?.let { add(Reading(it, icon(DeviceComponent.CASE, "AirPodsPro3Case") + "Fill", R.string.case_alt)) }
    }
}

/** Each component wraps and is announced as a unit, including at large font scales. */
@Composable
internal fun BatterySummary(battery: Set<Battery>, spec: AirPodsSpec, debug: Boolean = LocalDebugMode.current) {
    val readings = remember(battery, spec, debug) { BatteryDisplay(battery, groupBuds = !debug).entries(spec) }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    if (readings.isEmpty()) {
        Text(stringResource(R.string.battery_not_available), style = MaterialTheme.typography.bodySmall, color = color)
        return
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((reading, icon, label) in readings) {
            val charging = reading.status == BatteryStatus.CHARGING || reading.status == BatteryStatus.OPTIMIZED_CHARGING
            val stale = reading.status == BatteryStatus.DISCONNECTED
            val level = "${reading.level}%"
            val detail = when {
                charging -> stringResource(R.string.widget_charging)
                stale -> stringResource(R.string.not_connected)
                else -> null
            }
            val description = listOfNotNull(stringResource(label), level, detail).joinToString(", ")
            Column {
                Row(
                    modifier = Modifier.clearAndSetSemantics { contentDescription = description },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val icons = LocalIcons.current
                    Icon(icons.fromName(icon) ?: icons.Headphones, null, Modifier.size(18.dp), tint = color)
                    if (charging || stale) {
                        Icon(
                            if (charging) icons.Bolt else icons.CircleDotted,
                            null, Modifier.size(14.dp),
                            tint = if (charging) MaterialTheme.colorScheme.primary else color
                        )
                    }
                    Text(level, color = color, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
                if (debug) {
                    Text(
                        "${reading.source} ${rememberRelativeTime(reading.timestamp)}",
                        style = MaterialTheme.typography.labelSmall, color = color
                    )
                }
            }
        }
    }
}
