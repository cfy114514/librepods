package me.kavishdevar.librepods.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.presentation.icons.RichText
import me.kavishdevar.librepods.presentation.icons.richText
import kotlin.time.Duration.Companion.seconds

@Composable
fun rememberRelativeTime(timestampMillis: Long): String {
    var currentTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(timestampMillis) {
        while (isActive) {
            delay(1.seconds)
            currentTime = System.currentTimeMillis()
        }
    }

    val diffMillis = currentTime - timestampMillis
    if (diffMillis < 1000L) return "now"

    val totalSeconds = diffMillis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60

    return when {
        hours > 0 -> "${hours}h ${minutes}m ago"
        minutes > 0 -> "${minutes}m ${seconds}s ago"
        else -> "${seconds}s ago"
    }
}

@Composable
fun createAirPodsBatteryRichText(
    battery: Set<Battery>,
    airPodsSpec: AirPodsSpec
): RichText {
    val debug = LocalDebugMode.current
    val readings = BatteryDisplay(battery, groupBuds = !debug)
    fun icon(type: DeviceComponent, fallback: String) = airPodsSpec.components.find { it.type == type }?.iconName ?: fallback

    val entries = buildList {
        if (readings.headset != null) {
            add(readings.headset to icon(DeviceComponent.HEADSET, "AirPodsMax"))
        } else {
            if (readings.pair != null) {
                add(readings.pair to airPodsSpec.genericIconName)
            } else {
                readings.left?.let { add(it to icon(DeviceComponent.LEFT, "AirPodsPro3Left")) }
                readings.right?.let { add(it to icon(DeviceComponent.RIGHT, "AirPodsPro3Right")) }
            }
            readings.case?.let { add(it to icon(DeviceComponent.CASE, "AirPodsPro3Case") + "Fill") }
        }
    }
    if (entries.isEmpty()) return richText(stringResource(R.string.battery_not_available))

    val parts = mutableListOf<String>()
    for ((reading, iconName) in entries) {
        val status = when (reading.status) {
            BatteryStatus.CHARGING, BatteryStatus.OPTIMIZED_CHARGING -> "BoltCircle"
            BatteryStatus.NOT_CHARGING -> "Circle"
            BatteryStatus.DISCONNECTED, BatteryStatus.UNKNOWN -> "CircleDotted"
        }
        val extra = if (debug) " (${reading.source}, ${rememberRelativeTime(reading.timestamp)})" else ""
        parts += "\\icon{$iconName} \\icon{$status} ${reading.level}%$extra"
    }
    return richText(parts.joinToString(if (debug) "\n" else "  "))
}
