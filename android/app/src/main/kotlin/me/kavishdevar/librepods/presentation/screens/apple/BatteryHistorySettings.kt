package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle

@Composable
internal fun BatteryHistorySettings(settings: AppleSettings, update: ((AppleSettings) -> AppleSettings) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
                StyledToggle(label = stringResource(R.string.show_battery_history),
                    checked = settings.showBatteryHistory,
                    onCheckedChange = { value -> update { it.copy(showBatteryHistory = value) } })
                if (settings.showBatteryHistory) {
                    Text(stringResource(R.string.battery_history_expiry))
                    FlowRow(
                        modifier = Modifier.selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (days in listOf(1, 7, 30)) {
                            FilterChip(
                                selected = days == settings.batteryHistoryDays,
                                onClick = { update { it.copy(batteryHistoryDays = days) } },
                                label = { Text(pluralStringResource(R.plurals.battery_history_days, days, days)) }
                            )
                        }
                    }
                }
            }
        }
    )
}
