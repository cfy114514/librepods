package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle

@Composable
internal fun BatteryHistorySettings(settings: AppleSettings, update: ((AppleSettings) -> AppleSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.battery_history_title)
    val range = when {
        !settings.showBatteryHistory -> stringResource(R.string.scene_off)
        settings.batteryHistoryDays == 1 -> stringResource(R.string.battery_history_today)
        else -> pluralStringResource(R.plurals.battery_history_range, settings.batteryHistoryDays, settings.batteryHistoryDays)
    }
    StyledListItem(contentText = title, supportingText = range, onClick = { open = true })
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.scene_close)) } },
        text = {
            Column {
                StyledToggle(label = stringResource(R.string.show_battery_history),
                    checked = settings.showBatteryHistory,
                    onCheckedChange = { value -> update { it.copy(showBatteryHistory = value) } })
                if (settings.showBatteryHistory) {
                    Text(stringResource(R.string.battery_history_expiry))
                    for (days in listOf(1, 7, 30)) {
                        FilterChip(selected = days == settings.batteryHistoryDays,
                            onClick = { update { it.copy(batteryHistoryDays = days) } },
                            label = {
                                Text(pluralStringResource(R.plurals.battery_history_days, days, days))
                            })
                    }
                }
            }
        }
    )
}
