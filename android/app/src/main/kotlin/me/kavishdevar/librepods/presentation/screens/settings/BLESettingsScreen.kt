package me.kavishdevar.librepods.presentation.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import kotlin.math.roundToInt

@Composable
fun BLESettingsScreenRoute(
    viewModel: AppSettingsViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    BLESettingsScreen(
        navigateBack = navigateBack,
        scanMode = settings.bleScanMode,
        onScanModeChanged = { scanMode ->
            viewModel.updateSettings {
                it.copy(bleScanMode = scanMode)
            }
        },
        reportDelay = settings.bleReportDelay,
        onReportDelayChanged = { reportDelay ->
            viewModel.updateSettings {
                it.copy(bleReportDelay = reportDelay)
            }
        },
    )
}

@Composable
fun BLESettingsScreen(
    navigateBack: (() -> Unit)? = null,
    scanMode: Int,
    onScanModeChanged: (Int) -> Unit,
    reportDelay: Long,
    onReportDelayChanged: (Long) -> Unit,
) {
    val scrollState = rememberScrollState()

    StyledScaffold(
        title = stringResource(R.string.ble_settings),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Text(
                text = stringResource(R.string.do_not_change),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )

            StyledList(title = stringResource(R.string.scanMode)) {
                styledListItem(
                    onClick = { onScanModeChanged(0) },
                    contentText = stringResource(R.string.low_power),
                    supportingText = stringResource(R.string.ble_scan_mode_low_power_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = scanMode == 0
                )
                styledListItem(
                    onClick = { onScanModeChanged(1) },
                    contentText = stringResource(R.string.balanced),
                    supportingText = stringResource(R.string.ble_scan_mode_balanced_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = scanMode == 1
                )
                styledListItem(
                    onClick = { onScanModeChanged(2) },
                    contentText = stringResource(R.string.low_latency),
                    supportingText = stringResource(R.string.ble_scan_mode_low_latency_description),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = scanMode == 2
                )
            }

            val delay = rememberPreferenceEdit(reportDelay.coerceIn(50L, 2_500L), 1_000, save = onReportDelayChanged)
            StyledSlider(
                label = stringResource(R.string.ble_report_delay),
                value = delay.value.toFloat(),
                onValueChange = { if (it.isFinite()) delay.change(it.roundToInt().coerceIn(50, 2_500).toLong()) },
                valueRange = 50f..2500f,
                snapPoints = listOf(50f, 100f, 250f, 500f, 750f, 1000f, 1500f, 2000f, 2500f),
                description = stringResource(R.string.delay_milliseconds, delay.value),
                independent = true
            )

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
