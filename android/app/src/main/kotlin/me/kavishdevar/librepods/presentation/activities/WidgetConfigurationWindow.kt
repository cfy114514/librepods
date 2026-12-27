package me.kavishdevar.librepods.presentation.activities

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold

internal enum class WidgetPage(@StringRes val message: Int?, @StringRes val action: Int? = null) {
    Waiting(R.string.widget_waiting),
    Setup(R.string.widget_setup_required, R.string.permissions_continue),
    BluetoothOff(R.string.connection_health_detail_bluetooth_off, R.string.devices_settings),
    Pair(R.string.widget_no_devices, R.string.devices_settings),
    SettingsError(R.string.storage_load_failed, R.string.storage_retry),
    ConfigError(R.string.widget_read_failed, R.string.storage_retry),
    DevicesError(R.string.devices_load_failed, R.string.storage_retry),
    Picker(null)
}

internal fun widgetDevicePage(
    battery: Boolean,
    hasDevices: Boolean,
    loading: Boolean,
    failed: Boolean,
    bluetooth: Boolean
) = when {
    hasDevices -> WidgetPage.Picker
    loading -> WidgetPage.Waiting
    failed -> WidgetPage.DevicesError
    // The battery widget can follow the next pair without pinning a device.
    battery -> WidgetPage.Picker
    !bluetooth -> WidgetPage.BluetoothOff
    else -> WidgetPage.Pair
}

@Composable
internal fun widgetTitle() = stringResource(
    if (LocalDensity.current.fontScale > 1.3f) R.string.widget else R.string.configure_widget
)

@Composable
internal fun WidgetConfigurationWindow(
    settings: AppSettingsEntity,
    page: WidgetPage,
    onAction: (WidgetPage) -> Unit,
    onCancel: () -> Unit,
    picker: @Composable () -> Unit
) {
    AppWindowTheme(settings) {
        if (page == WidgetPage.Picker) {
            picker()
            return@AppWindowTheme
        }

        StyledScaffold(title = widgetTitle(), navigateBack = null) { top, bottom ->
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = top + 16.dp, end = 16.dp, bottom = bottom + 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                page.message?.let {
                    Text(
                        text = stringResource(it),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Paragraph),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                page.action?.let { action ->
                    StyledButton(
                        modifier = Modifier.fillMaxWidth(),
                        materialButtonStyle = MaterialButtonStyle.Filled,
                        onClick = { onAction(page) }
                    ) {
                        Text(
                            stringResource(action), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge.copy(
                                lineBreak = LineBreak.Heading, hyphens = Hyphens.Auto
                            )
                        )
                    }
                }
                StyledButton(
                    modifier = Modifier.fillMaxWidth(),
                    materialButtonStyle = MaterialButtonStyle.Outlined,
                    onClick = onCancel
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        }
    }
}
