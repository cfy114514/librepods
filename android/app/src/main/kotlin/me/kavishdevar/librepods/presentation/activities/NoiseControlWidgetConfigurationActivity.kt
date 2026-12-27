package me.kavishdevar.librepods.presentation.activities

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.database.widget.WidgetConfigEntity
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.services.hasBluetoothAccess
import me.kavishdevar.librepods.services.startAccessoryService

class NoiseControlWidgetConfigurationActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setResult(RESULT_CANCELED)

        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )

        val manager = AppWidgetManager.getInstance(this)
        val provider = manager.getAppWidgetInfo(appWidgetId)?.provider
        val battery = provider == ComponentName(this, BatteryWidget::class.java)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            (!battery && provider != ComponentName(this, NoiseControlWidget::class.java))) {
            finish()
            return
        }

        enableEdgeToEdge()
        val app = application as LibrePodsApplication
        val preferences = app.appDataRepository
        val widgets = app.widgetConfigRepository
        setContent {
            val settings by preferences.settings.collectAsStateWithLifecycle()
            val status by preferences.status.collectAsStateWithLifecycle()
            val service by app.activeService.collectAsStateWithLifecycle()
            var started by remember(status) { mutableStateOf<Boolean?>(null) }
            LifecycleResumeEffect(status) {
                if (status == LoadStatus.READY) started = startAccessoryService()
                onPauseOrDispose { started = null }
            }

            // A service already running when permission is revoked must not
            // expose its old device list while the activity returns from setup.
            val current = service.takeIf { started == true }
            val devices = key(current) { current?.devices?.collectAsStateWithLifecycle()?.value }.orEmpty()
            val loading = key(current) { current?.loadingDevices?.collectAsStateWithLifecycle()?.value } == true
            val failed = key(current) {
                val stored = current?.deviceReadFailed?.collectAsStateWithLifecycle()
                val paired = current?.inventoryIncomplete?.collectAsStateWithLifecycle()
                stored?.value == true || paired?.value == true
            }
            val bluetooth = key(current) { current?.bluetoothEnabled?.collectAsStateWithLifecycle()?.value } == true
            var delayed by remember(current, started) { mutableStateOf(false) }
            LaunchedEffect(current, started) {
                if (started == true && current == null) {
                    delay(8_000)
                    delayed = true
                }
            }

            val configs by widgets.widgetConfigs.collectAsStateWithLifecycle()
            var configError by remember { mutableStateOf(false) }
            var retry by remember { mutableIntStateOf(0) }
            var saving by remember { mutableStateOf(false) }
            var choice by rememberSaveable(appWidgetId) { mutableStateOf<String?>(null) }
            LaunchedEffect(current, configs == null, retry) {
                if (current != null && configs == null) {
                    configError = false
                    try {
                        widgets.configs()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        configError = true
                    }
                }
            }

            val page = when {
                status == LoadStatus.FAILED -> WidgetPage.SettingsError
                status != LoadStatus.READY || started == null -> WidgetPage.Waiting
                started == false || delayed -> WidgetPage.Setup
                current == null -> WidgetPage.Waiting
                configs == null && configError -> WidgetPage.ConfigError
                configs == null -> WidgetPage.Waiting
                else -> widgetDevicePage(battery, devices.isNotEmpty(), loading, failed, bluetooth)
            }
            WidgetConfigurationWindow(
                settings, page,
                onAction = {
                    when (it) {
                        WidgetPage.Setup -> startActivity(Intent(this, MainActivity::class.java))
                        WidgetPage.Pair, WidgetPage.BluetoothOff ->
                            runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
                        WidgetPage.SettingsError -> preferences.retry()
                        WidgetPage.ConfigError -> retry++
                        WidgetPage.DevicesError -> current?.retryDeviceLoad()
                        else -> Unit
                    }
                },
                onCancel = ::finish
            ) {
                val saved = configs?.firstOrNull { it.appWidgetId == appWidgetId }?.macAddress
                // Null means untouched. The empty selection explicitly unpins a battery widget.
                val selected = if (choice == null) saved else choice?.takeIf(String::isNotEmpty)?.let(::MacAddress)
                WidgetDevicePickerContent(
                    battery = battery,
                    devices = devices,
                    pickedDevice = selected,
                    saving = saving,
                    onDevicePicked = { if (!saving) choice = it?.value.orEmpty() },
                    onDoneClicked = save@{
                        if (saving || current == null || app.activeService.value !== current ||
                            !hasBluetoothAccess()) return@save
                        if (selected == null && !battery) return@save
                        if (selected != null && (devices[selected] == null ||
                                devices[selected] !== current.devices.value[selected])) return@save
                        saving = true
                        lifecycleScope.launch {
                            try {
                                if (manager.getAppWidgetInfo(appWidgetId)?.provider != provider) {
                                    finish()
                                    return@launch
                                }
                                if (selected == null) widgets.delete(listOf(appWidgetId))
                                else widgets.setWidgetConfig(WidgetConfigEntity(appWidgetId, selected))
                                val widget = if (battery) BatteryWidget() else NoiseControlWidget()
                                widget.onUpdate(this@NoiseControlWidgetConfigurationActivity, manager, intArrayOf(appWidgetId))
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                                finish()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                Toast.makeText(application, R.string.widget_write_failed, Toast.LENGTH_LONG).show()
                            } finally {
                                saving = false
                            }
                        }
                    },
                    onCancelClicked = ::finish,
                    retryMissingDevices = if (failed) current?.let { it::retryDeviceLoad } else null
                )
            }
        }
    }
}

@Composable
internal fun WidgetDevicePickerContent(
    battery: Boolean,
    devices: Map<MacAddress, Device<*, *, *>>,
    pickedDevice: MacAddress?,
    saving: Boolean,
    onDevicePicked: (MacAddress?) -> Unit,
    onDoneClicked: () -> Unit,
    onCancelClicked: () -> Unit,
    retryMissingDevices: (() -> Unit)? = null
) {
    StyledScaffold(
        title = widgetTitle(),
        navigateBack = null
    ) { topPadding, bottomPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.size(topPadding))
            if (retryMissingDevices != null) {
                Text(stringResource(R.string.devices_load_failed), color = MaterialTheme.colorScheme.onSurface)
                StyledButton(onClick = retryMissingDevices) { Text(stringResource(R.string.storage_retry)) }
            }
            if (devices.isEmpty() && !battery) {
                Text(
                    text = stringResource(R.string.widget_no_devices),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                StyledButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onCancelClicked
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                if (battery) Text(
                    text = stringResource(R.string.widget_historical),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StyledList(title = stringResource(R.string.devices)) {
                    if (battery) {
                        styledListItem(
                            contentText = stringResource(R.string.widget_auto),
                            supportingText = stringResource(R.string.widget_auto_detail),
                            onClick = { onDevicePicked(null) },
                            selected = pickedDevice == null
                        )
                    }
                    devices.forEach { device ->
                        val metadata = key(device.value) { device.value.metadata.collectAsStateWithLifecycle().value }

                        styledListItem(
                            contentText = metadata.name,
                            supportingText = device.key.toRedactedString(),
                            leadingContent = {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(
                                            if (pickedDevice == device.key) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            MaterialShapes.Circle.normalized().toShape()
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = LocalIcons.current.fromName(metadata.iconName) ?: LocalIcons.current.Headphones,
                                        contentDescription = null,
                                        modifier = Modifier.size(32.dp),
                                        tint = if (pickedDevice == device.key) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            },
                            onClick = {
                                onDevicePicked(device.key)
                            },
                            selected = pickedDevice == device.key
                        )
                    }
                }

                StyledButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDoneClicked,
                    enabled = !saving && (pickedDevice?.let { it in devices } ?: battery)
                ) {
                    Text(
                        text = stringResource(R.string.widget_done),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Spacer(modifier = Modifier.size(bottomPadding))
        }
    }
}
