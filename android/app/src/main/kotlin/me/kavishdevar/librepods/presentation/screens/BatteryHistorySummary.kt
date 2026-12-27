package me.kavishdevar.librepods.presentation.screens

import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.presentation.icons.LocalIcons

@Composable
internal fun reportedBatteries(device: AppleDevice): List<DisplayBattery> {
    val settings by device.settings.collectAsStateWithLifecycle()
    if (!settings.showBatteryHistory) return emptyList()
    val days = settings.batteryHistoryDays
    val app = LocalContext.current.applicationContext as? LibrePodsApplication
    val clock = app?.clockChanges?.collectAsStateWithLifecycle()?.value
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return key(device, days, lifecycle, clock) {
        val history by produceState<List<DisplayBattery>>(emptyList()) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    // History is a state flow. On resume it immediately rechecks
                    // the current snapshot, including a completed async disk read.
                    device.aacp.historyChanges.observeBatteryHistory(
                        days, System::currentTimeMillis, { device.aacp.historicalReadings(days) }
                    ) { value = it }
                } finally {
                    value = emptyList()
                }
            }
        }
        history
    }
}

@Composable
internal fun BatteryHistorySummary(device: AppleDevice) {
    val history = reportedBatteries(device)
    if (history.none { it.level != null }) return
    Text(stringResource(R.string.battery_history), style = MaterialTheme.typography.labelMedium)
    HistoryRows(history)
}

@Composable
internal fun NearbyBatteryCard(history: List<DisplayBattery>, spec: AirPodsSpec) {
    if (history.none { it.level != null }) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.battery_history), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            HistoryRows(history, spec)
        }
    }
}

@Composable
private fun HistoryRows(history: List<DisplayBattery>, spec: AirPodsSpec? = null) {
    for (part in history) {
        val level = part.level ?: continue
        val seen = part.observedAt ?: continue
        val name = stringResource(when (part.component) {
            BatteryComponent.LEFT -> R.string.left
            BatteryComponent.RIGHT -> R.string.right
            BatteryComponent.HEADSET -> R.string.headphones
            else -> R.string.case_alt
        })
        val reported = stringResource(R.string.battery_history_reading, level, reportTime(seen))
        if (spec == null) {
            Text("$name $reported", style = MaterialTheme.typography.bodySmall)
            continue
        }
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val icons = LocalIcons.current
            val icon = when (part.component) {
                BatteryComponent.LEFT -> icons.LeftCircleFill
                BatteryComponent.RIGHT -> icons.RightCircleFill
                BatteryComponent.HEADSET -> icons.fromName(spec.genericIconName) ?: icons.Headphones
                else -> spec.components.firstOrNull { it.type == DeviceComponent.CASE }
                    ?.let { icons.fromName(it.iconName) } ?: icons.AirPodsPro3Case
            }
            Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                Text(name, style = MaterialTheme.typography.labelLarge)
                Text(reported, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun reportTime(time: Long): String {
    val context = LocalContext.current
    return remember(context, time) {
        DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME or
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_NUMERIC_DATE)
    }
}

internal suspend fun Flow<Unit>.observeBatteryHistory(
    days: Int,
    now: () -> Long,
    read: () -> List<DisplayBattery>,
    publish: (List<DisplayBattery>) -> Unit
) {
    val maxAge = days.coerceIn(1, 30) * 86_400_000L
    collectLatest {
        while (true) {
            val current = read()
            publish(current)
            val oldest = current.mapNotNull { it.observedAt }.minOrNull() ?: break
            // The selector accepts a reading through the last millisecond of its window.
            val age = now() - oldest
            delay((maxAge - age + 1).coerceIn(1L, maxAge + 1))
        }
    }
}
