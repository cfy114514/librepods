package me.kavishdevar.librepods.presentation.screens

import android.text.format.DateUtils
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.DisplayBattery

@Composable
internal fun BatteryHistorySummary(device: AppleDevice) {
    val settings by device.settings.collectAsStateWithLifecycle()
    if (!settings.showBatteryHistory) return
    val days = settings.batteryHistoryDays
    val app = LocalContext.current.applicationContext as? LibrePodsApplication
    val clock = app?.clockChanges?.collectAsStateWithLifecycle()?.value
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    key(device, days, lifecycle, clock) {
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
        if (history.any { it.level != null }) {
            Text(stringResource(R.string.battery_history), style = MaterialTheme.typography.labelMedium)
            for (part in history) {
                val level = part.level ?: continue
                val seen = part.observedAt ?: continue
                val name = when (part.component) {
                    BatteryComponent.LEFT -> R.string.left
                    BatteryComponent.RIGHT -> R.string.right
                    BatteryComponent.HEADSET -> R.string.headphones
                    else -> R.string.case_alt
                }
                val reported = stringResource(R.string.battery_history_reading, level, reportTime(seen))
                Text(stringResource(name) + " " + reported, style = MaterialTheme.typography.bodySmall)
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
