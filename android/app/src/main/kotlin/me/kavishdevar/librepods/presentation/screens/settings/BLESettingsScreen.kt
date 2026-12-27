package me.kavishdevar.librepods.presentation.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import kotlin.math.roundToInt

private val reportDelayTicks = listOf(50f, 100f, 250f, 500f, 750f, 1000f, 1500f, 2000f, 2500f)

@Composable
fun BLESettingsScreenRoute(
    viewModel: AppSettingsViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()

    BLESettingsScreen(
        navigateBack = navigateBack,
        options = uiState.settings.bleOptions(),
        onChange = { next ->
            viewModel.updateSettings {
                it.copy(
                    bleScanMode = next.mode,
                    bleReportDelay = next.reportDelay,
                    blePauseWhenScreenOff = next.pauseWhenScreenOff,
                    bleSlowIdleChecks = next.slowIdleChecks
                )
            }
        }
    )
}

@Composable
internal fun BLESettingsScreen(
    navigateBack: (() -> Unit)? = null,
    options: BLEManager.Options,
    onChange: (BLEManager.Options) -> Unit,
) {
    val defaults = remember { BLEManager.Options() }
    val edit = rememberPreferenceEdit(remember(options) { options.normalized() }, 1_000, save = onChange)
    val current = edit.value
    var previousDelay by rememberSaveable { mutableLongStateOf(defaults.reportDelay) }
    // A discrete selection commits any pending slider edit in the same transaction.
    fun commit(next: BLEManager.Options) {
        edit.change(next)
        edit.flush()
    }
    val scrollState = rememberScrollState()

    StyledScaffold(
        title = stringResource(R.string.ble_settings),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                // Keep focus and scroll-to actions inside the unobscured viewport.
                .padding(start = 16.dp, end = 16.dp, top = topPadding, bottom = bottomPadding)
                .verticalScroll(scrollState)
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StyledList {
                styledToggle(
                    label = stringResource(R.string.ble_pause_display_off),
                    description = stringResource(R.string.ble_pause_display_off_help),
                    checked = current.pauseWhenScreenOff,
                    onCheckedChange = { commit(edit.value.copy(pauseWhenScreenOff = it)) }
                )
                styledToggle(
                    label = stringResource(R.string.ble_immediate_reports),
                    description = stringResource(R.string.ble_immediate_reports_help),
                    checked = current.reportDelay == 0L,
                    onCheckedChange = { immediate ->
                        if (immediate && edit.value.reportDelay > 0L) previousDelay = edit.value.reportDelay
                        commit(edit.value.copy(reportDelay = if (immediate) 0L else previousDelay))
                    }
                )
            }

            StyledList(title = stringResource(R.string.scanMode)) {
                styledListItem(
                    onClick = { commit(edit.value.copy(mode = 0)) },
                    contentText = stringResource(R.string.low_power),
                    supportingText = stringResource(R.string.ble_scan_mode_low_power_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = current.mode == 0
                )
                styledListItem(
                    onClick = { commit(edit.value.copy(mode = 1)) },
                    contentText = stringResource(R.string.balanced),
                    supportingText = stringResource(R.string.ble_scan_mode_balanced_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = current.mode == 1
                )
                styledListItem(
                    onClick = { commit(edit.value.copy(mode = 2)) },
                    contentText = stringResource(R.string.low_latency),
                    supportingText = stringResource(R.string.ble_scan_mode_low_latency_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = current.mode == 2
                )
            }

            if (current.reportDelay > 0L) {
                StyledSlider(
                    label = stringResource(R.string.ble_report_delay),
                    value = current.reportDelay.toFloat(),
                    onValueChange = {
                        if (it.isFinite()) edit.change(
                            edit.value.copy(reportDelay = it.roundToInt().coerceIn(50, 2_500).toLong())
                        )
                    },
                    valueRange = 50f..2500f,
                    snapPoints = reportDelayTicks,
                    // The shared slider takes an absolute threshold in the range's units.
                    snapThreshold = 20f,
                    description = stringResource(R.string.delay_milliseconds, current.reportDelay),
                    independent = true
                )
                if (current.canSlowIdleChecks) {
                    StyledList {
                        styledToggle(
                            label = stringResource(R.string.ble_slow_idle_checks),
                            description = stringResource(R.string.ble_slow_idle_checks_help),
                            checked = current.slowIdleChecks,
                            onCheckedChange = { commit(edit.value.copy(slowIdleChecks = it)) }
                        )
                    }
                }
            }
            TextButton(
                modifier = Modifier.align(Alignment.End),
                enabled = current != defaults,
                onClick = {
                    previousDelay = defaults.reportDelay
                    commit(defaults)
                }
            ) {
                Text(stringResource(R.string.ble_restore_defaults))
            }
        }
    }
}
