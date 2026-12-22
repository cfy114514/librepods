package me.kavishdevar.librepods.presentation.activities

import androidx.compose.runtime.mutableIntStateOf
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.widget.WidgetConfigEntity
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.services.startAccessoryService

class NoiseControlWidgetConfigurationActivity: ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    val appDataRepository by lazy { (application as LibrePodsApplication).appDataRepository }
    val widgetConfigRepository by lazy { (application as LibrePodsApplication).widgetConfigRepository }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setResult(RESULT_CANCELED)

        appWidgetId = intent.getIntExtra(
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

        setContent {
            val settings by appDataRepository.settings.collectAsState()
            val status by appDataRepository.status.collectAsState()
            val service by (application as LibrePodsApplication).activeService.collectAsState()
            var needsSetup by remember { mutableStateOf(false) }
            LifecycleResumeEffect(status) {
                needsSetup = status != LoadStatus.LOADING && !startAccessoryService()
                onPauseOrDispose { }
            }

            val darkTheme = when (settings.nightMode) {
                NightTheme.Dark -> true
                NightTheme.Light -> false
                NightTheme.System -> isSystemInDarkTheme()
            }

            LibrePodsTheme(
                design = Design(
                    system = settings.designSystem,
                    iconStyle = settings.iconStyle
                ),
                darkTheme = darkTheme
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    service?.let {
                        val devices by it.devices.collectAsState()

                        val configs by widgetConfigRepository.widgetConfigs.collectAsState()
                        var failed by remember { mutableStateOf(false) }
                        var retry by remember { mutableIntStateOf(0) }
                        var saving by remember { mutableStateOf(false) }
                        LaunchedEffect(configs == null, retry) {
                            if (configs == null) {
                                failed = false
                                try {
                                    widgetConfigRepository.configs()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    failed = true
                                }
                            }
                        }
                        val loaded = configs
                        if (loaded == null) {
                            if (failed) {
                                Text(stringResource(R.string.widget_read_failed))
                                StyledButton(onClick = { retry++ }) { Text(stringResource(R.string.storage_retry)) }
                            } else Text(stringResource(R.string.widget_waiting))
                        } else {
                            val saved = loaded.firstOrNull { it.appWidgetId == appWidgetId }?.macAddress
                            var choice by rememberSaveable(appWidgetId) { mutableStateOf<String?>(null) }
                            // Null means untouched. The empty selection explicitly unpins a battery widget.
                            val selected = if (choice == null) saved else choice?.takeIf(String::isNotEmpty)?.let(::MacAddress)
                            WidgetDevicePickerContent(
                                battery = battery,
                                devices = devices,
                                pickedDevice = selected,
                                saving = saving,
                                onDevicePicked = { if (!saving) choice = it?.value.orEmpty() },
                                onDoneClicked = {
                                    if (!saving && (selected?.let { it in devices } ?: battery)) {
                                        saving = true
                                        lifecycleScope.launch {
                                            try {
                                                if (manager.getAppWidgetInfo(appWidgetId)?.provider != provider) {
                                                    finish()
                                                    return@launch
                                                }
                                                if (selected == null) widgetConfigRepository.delete(listOf(appWidgetId))
                                                else widgetConfigRepository.setWidgetConfig(WidgetConfigEntity(appWidgetId, selected))
                                                val ids = intArrayOf(appWidgetId)
                                                val widget = if (battery) BatteryWidget() else NoiseControlWidget()
                                                widget.onUpdate(this@NoiseControlWidgetConfigurationActivity, manager, ids)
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
                                    }
                                },
                                onCancelClicked = { finish() }
                            )
                        }
                    } ?: run {
                        if (needsSetup) {
                            StyledButton(onClick = {
                                startActivity(Intent(this@NoiseControlWidgetConfigurationActivity, MainActivity::class.java))
                            }) { Text(stringResource(R.string.widget_setup_required)) }
                        } else Text(
                            text = stringResource(R.string.widget_waiting),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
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
    onCancelClicked: () -> Unit
) {
    StyledScaffold(
        title = stringResource(R.string.configure_widget),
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
                        val metadata by device.value.metadata.collectAsState()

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
