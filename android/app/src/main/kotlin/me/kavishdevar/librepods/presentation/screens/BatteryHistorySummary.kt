package me.kavishdevar.librepods.presentation.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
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
            // The first preferences read is asynchronous. Expire older values while the screen stays open.
            delay(500)
            while (true) {
                value = device.aacp.historicalReadings(days)
                delay(60_000)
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
                    else -> R.string.case_alt
                }
                Text(stringResource(name) + " " + stringResource(R.string.battery_history_reading, level,
                    format.format(Date(observed))), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
