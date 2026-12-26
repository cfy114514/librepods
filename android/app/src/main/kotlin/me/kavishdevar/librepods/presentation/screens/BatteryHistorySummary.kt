package me.kavishdevar.librepods.presentation.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.data.BatteryComponent
import java.text.DateFormat
import java.util.Date

@Composable
internal fun BatteryHistorySummary(device: AppleDevice) {
    val settings by device.settings.collectAsState()
    Text(stringResource(R.string.not_connected), style = MaterialTheme.typography.bodySmall)
    if (!settings.showBatteryHistory) return
    val days = settings.batteryHistoryDays
    key(device, days) {
        val history by produceState(initialValue = device.aacp.historicalReadings(days)) {
            // Render the async disk read as soon as it arrives. Idle devices with no history
            // need no polling, and a new report cancels the previous expiration timer.
            device.aacp.historyChanges.collectLatest {
                while (true) {
                    val current = device.aacp.historicalReadings(days)
                    value = current
                    val oldest = current.mapNotNull { it.observedAt }.minOrNull() ?: break
                    val elapsed = System.currentTimeMillis() - oldest
                    delay((days.coerceIn(1, 30) * 86_400_000L - elapsed + 1).coerceIn(1L, 60_000L))
                }
            }
        }
        if (history.any { it.level != null }) {
            Text(stringResource(R.string.battery_history), style = MaterialTheme.typography.labelMedium)
            val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            for (part in history) {
                val level = part.level ?: continue
                val observed = part.observedAt ?: continue
                val name = when (part.component) {
                    BatteryComponent.LEFT -> R.string.left
                    BatteryComponent.RIGHT -> R.string.right
                    BatteryComponent.HEADSET -> R.string.headphones
                    else -> R.string.case_alt
                }
                Text(stringResource(name) + " " + stringResource(R.string.battery_history_reading, level,
                    format.format(Date(observed))), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
