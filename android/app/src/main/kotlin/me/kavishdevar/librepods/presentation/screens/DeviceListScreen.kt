package me.kavishdevar.librepods.presentation.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.apple.BatterySummary
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.components.apple.ListeningModeFeedback
import me.kavishdevar.librepods.presentation.components.apple.NoiseControlSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledIconButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.services.AudioCheckStatus
import me.kavishdevar.librepods.services.Reconnect
import me.kavishdevar.librepods.utils.hasCompatibilityOverride
import me.kavishdevar.librepods.utils.isCompatibleDevice

@Composable
fun DeviceListScreen(
    devices: Map<MacAddress, Device<*, *, *>>,
    navigateToAppSettings: () -> Unit,
    navigateToDevice: (MacAddress) -> Unit,
    navigateToHeartRateScreen: (MacAddress) -> Unit,
    navigateToFinder: (MacAddress) -> Unit,
    splitPane: Boolean = false,
    releaseNotice: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val service by (context.applicationContext as LibrePodsApplication).activeService.collectAsStateWithLifecycle()
    val active = service
    val isPremium by BillingManager.provider.isPremium.collectAsStateWithLifecycle()
    val loading = active?.loadingDevices?.collectAsStateWithLifecycle()?.value ?: true
    val failed = active?.deviceReadFailed?.collectAsStateWithLifecycle()?.value == true
    val incomplete = active?.inventoryIncomplete?.collectAsStateWithLifecycle()?.value == true
    val unsaved = active?.deviceWriteFailures?.collectAsStateWithLifecycle()?.value?.isNotEmpty() == true
    val enabled = active?.bluetoothEnabled?.collectAsStateWithLifecycle()?.value ?: true
    val reconnects = active?.audioReconnects?.collectAsStateWithLifecycle()?.value.orEmpty()
    LifecycleResumeEffect(active, enabled, devices.isNotEmpty()) {
        if (enabled && devices.isNotEmpty()) active?.refreshAudioControls()
        onPauseOrDispose { }
    }
    val prompt = when {
        failed -> DeviceListPrompt.STORAGE
        unsaved -> DeviceListPrompt.UNSAVED
        !enabled -> DeviceListPrompt.BLUETOOTH
        incomplete -> DeviceListPrompt.INCOMPLETE
        devices.isNotEmpty() -> null
        loading -> DeviceListPrompt.LOADING
        else -> DeviceListPrompt.PAIR
    }
    val check = if (prompt == DeviceListPrompt.PAIR) active?.audioCheck?.collectAsStateWithLifecycle()?.value else null
    DeviceListContent(
        devices = remember(devices) { devices.values.filterIsInstance<AppleDevice>() },
        splitPane = splitPane,
        releaseNotice = releaseNotice,
        isPremium = isPremium,
        reconnects = reconnects,
        prompt = prompt,
        audioCheck = check ?: AudioCheckStatus.IDLE,
        checkAudio = if (check != null) active?.let { it::checkConnectedAudio } else null,
        showCompatibilityWarning = prompt == DeviceListPrompt.PAIR && !isCompatibleDevice() &&
            hasCompatibilityOverride(context.getSharedPreferences("settings", Context.MODE_PRIVATE)),
        guideAction = {
            if (prompt == DeviceListPrompt.STORAGE || prompt == DeviceListPrompt.INCOMPLETE) active?.retryDeviceLoad()
            else if (prompt == DeviceListPrompt.UNSAVED) active?.retryDeviceSave()
            else runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
        },
        navigateToAppSettings = navigateToAppSettings,
        navigateToDevice = navigateToDevice,
        navigateToHeartRateScreen = navigateToHeartRateScreen,
        navigateToFinder = navigateToFinder,
        toggleConnection = { device, state, owner -> active?.toggleConnection(device, state, owner) }
    )
}

@Composable
internal fun DeviceListContent(
    devices: List<AppleDevice>,
    splitPane: Boolean,
    isPremium: Boolean,
    prompt: DeviceListPrompt?,
    showCompatibilityWarning: Boolean,
    guideAction: () -> Unit,
    navigateToAppSettings: () -> Unit,
    navigateToDevice: (MacAddress) -> Unit,
    navigateToHeartRateScreen: (MacAddress) -> Unit,
    toggleConnection: (AppleDevice, ConnectionState, Long) -> Unit,
    navigateToFinder: (MacAddress) -> Unit,
    reconnects: Map<MacAddress, Reconnect> = emptyMap(),
    audioCheck: AudioCheckStatus = AudioCheckStatus.IDLE,
    checkAudio: (() -> Unit)? = null,
    releaseNotice: (@Composable () -> Unit)? = null
) {
    val design = LocalDesign.current
    StyledScaffold(
        title = stringResource(if (splitPane) R.string.devices else R.string.app_name),
        navigateBack = null,
        actionButtons = if (splitPane) emptyList() else listOf(
            { hazeInput ->
                if (design.system == DesignSystem.Material) {
                    FilledTonalIconButton(
                        onClick = navigateToAppSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Uniform))
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.settings),
                            modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                        )
                    }
                } else {
                    StyledIconButton(
                        onClick = navigateToAppSettings,
                        hazeInput = hazeInput
                    ) {
                        Icon(
                            imageVector = LocalIcons.current.Settings,
                            contentDescription = stringResource(R.string.settings),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(IconButtonDefaults.mediumIconSize)
                        )
                    }
                }
            }
        )
    ) { topPadding, bottomPadding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Measure this pane rather than the whole display on foldables. The outer
            // gutters and the two icon slots otherwise leave very little room for type.
            val compact = maxWidth < 176.dp + 112.dp * LocalDensity.current.fontScale
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = topPadding + 20.dp, bottom = bottomPadding + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                if (prompt != null) item(key = "guide") {
                    DeviceListGuide(prompt, showCompatibilityWarning, audioCheck, checkAudio, guideAction)
                }
                if (releaseNotice != null) item(key = "release") { releaseNotice() }
                items(devices, key = { it.macAddress.value }) { device ->
                    // A service restart may replace the object behind an unchanged address.
                    key(device) {
                        DeviceRow(device, isPremium, navigateToDevice, navigateToHeartRateScreen, navigateToFinder,
                            toggleConnection, reconnects[device.macAddress], compact)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(
    device: AppleDevice,
    isPremium: Boolean,
    navigateToDevice: (MacAddress) -> Unit,
    navigateToHeartRateScreen: (MacAddress) -> Unit,
    navigateToFinder: (MacAddress) -> Unit,
    toggleConnection: (AppleDevice, ConnectionState, Long) -> Unit,
    reconnect: Reconnect?,
    compact: Boolean
) {
    val observed = device.connectionState.collectAsStateWithLifecycle().value
    val state = if (reconnect == Reconnect.Pending &&
        (observed == ConnectionState.DISCONNECTED || observed == ConnectionState.AVAILABLE)
    ) ConnectionState.CONNECTING else observed
    val metadata by device.metadata.collectAsStateWithLifecycle()
    val owner = device.aacp.sessions.collectAsStateWithLifecycle().value
    val debug = LocalDebugMode.current
    val row by remember(device, debug) { device.state.deviceRowStates(debug) }
        .collectAsStateWithLifecycle(remember(device, debug) { device.state.value.deviceRowState() })
    val spec = AirPodsSpecs.getSpec(metadata.model)
    val name = metadata.name.ifBlank { spec.name }
    val toggle = { toggleConnection(device, observed, owner) }
    val connectable = state == ConnectionState.AVAILABLE ||
        (state == ConnectionState.DISCONNECTED && reconnect != null)

    val icon: @Composable () -> Unit = {
        DeviceConnectionIcon(name, metadata.iconName, state, connectable, toggle, compact)
    }
    val bluetooth: (@Composable () -> Unit)? = if (connectable) ({
        Icon(LocalIcons.current.Bluetooth, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }) else null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StyledListItem(
            onClick = when {
                state == ConnectionState.CONNECTED -> ({ navigateToDevice(device.macAddress) })
                connectable -> toggle
                else -> null
            },
            content = {
                val title = MaterialTheme.typography.titleMedium
                val color = MaterialTheme.colorScheme.onSurface
                if (compact) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        icon()
                        Text(name, Modifier.weight(1f), style = title, color = color)
                        if (bluetooth != null) bluetooth()
                        else if (state == ConnectionState.CONNECTED) {
                            Icon(LocalIcons.current.ChevronRight, null, Modifier.size(18.dp))
                        }
                    }
                } else {
                    Text(name, style = title, color = color)
                }
            },
            leadingContent = if (compact) null else icon,
            trailingContent = if (compact) null else bluetooth,
            showChevron = !compact,
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeviceRowStatus(state, row, spec, reconnect)
                    if (state == ConnectionState.DISCONNECTED) {
                        key(metadata.model) { BatteryHistorySummary(device) }
                    }
                }
            },
            orientation = StyledListItemOrientation.Vertical
        )

        if (row.canFind) {
            val label = stringResource(R.string.find_nearby)
            StyledListItem(
                content = {
                    Text(
                        label,
                        Modifier.semantics { contentDescription = "$label · $name" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                onClick = { navigateToFinder(device.macAddress) },
                leadingContent = {
                    Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.primary)
                },
                trailingContent = {
                    Icon(LocalIcons.current.ChevronRight, null, Modifier.size(18.dp))
                }
            )
        }

        if (state == ConnectionState.CONNECTED) {
            key(owner) {
                DeviceQuickControls(device, spec, row, owner, isPremium, navigateToHeartRateScreen)
            }
        }
    }
}

@Composable
private fun DeviceRowStatus(state: ConnectionState, row: DeviceRowState, spec: AirPodsSpec, reconnect: Reconnect?) {
    if (row.battery.isNotEmpty() && (state == ConnectionState.AVAILABLE || state == ConnectionState.CONNECTED)) {
        BatterySummary(row.battery, spec)
        if (state == ConnectionState.CONNECTED) return
    }
    // BLE advertisements can carry fresh levels without an active control connection.
    val status = when (state) {
        ConnectionState.CONNECTING -> R.string.connecting
        ConnectionState.CONNECTED -> R.string.island_connected_text
        ConnectionState.DISCONNECTING -> R.string.connection_health_disconnecting
        ConnectionState.AVAILABLE, ConnectionState.DISCONNECTED -> when {
            reconnect == Reconnect.Failed -> R.string.bluetooth_reconnect_failed
            state == ConnectionState.AVAILABLE || reconnect == Reconnect.Ready -> R.string.nearby_tap_to_connect
            else -> R.string.not_connected
        }
    }
    Text(stringResource(status), style = MaterialTheme.typography.bodySmall.copy(lineBreak = LineBreak.Heading),
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DeviceQuickControls(
    device: AppleDevice,
    spec: AirPodsSpec,
    row: DeviceRowState,
    owner: Long,
    isPremium: Boolean,
    navigateToHeartRateScreen: (MacAddress) -> Unit
) {
    val controls = device.aacp
    val listening = BaseCapability.LISTENING_MODE in spec.baseCapabilities
    val conversation = BaseCapability.CONVERSATION_AWARENESS in spec.baseCapabilities
    val heartRate = BaseCapability.HRM in spec.baseCapabilities
    if (!listening && !conversation && !heartRate) return

    StyledList {
        if (listening) {
            styledListItem(
                content = {
                    Column {
                        NoiseControlSettings(
                            modifier = Modifier.padding(vertical = 8.dp).height(64.dp),
                            supportsAdaptive = BaseCapability.ADAPTIVE_AUDIO in spec.baseCapabilities,
                            showOffListeningMode = row.allowOff,
                            noiseControlModeValue = row.mode,
                            onNoiseControlModeChanged = { mode ->
                                controls.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(mode.toByte()), owner)
                            },
                            adaptiveStrength = row.adaptiveStrength,
                            onAdaptiveStrengthChanged = if (!isPremium) null else { strength ->
                                controls.queueControl(
                                    ControlCommandIdentifier.AUTO_ANC_STRENGTH, byteArrayOf(strength.toByte()), owner
                                ) { BillingManager.provider.isPremium.value }
                            },
                            showLabels = false
                        )
                        ListeningModeFeedback(controls, owner)
                    }
                }
            )
        }
        if (conversation) {
            styledToggle(
                label = stringResource(R.string.conversation_awareness),
                checked = row.conversationEnabled,
                onCheckedChange = { enabled ->
                    controls.queueControl(
                        ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG, byteArrayOf(if (enabled) 1 else 2), owner
                    ) { BillingManager.provider.isPremium.value }
                },
                enabled = isPremium
            )
        }
        if (heartRate) {
            styledListItem(
                contentText = stringResource(R.string.heart_rate),
                supportingText = row.bpm?.let { stringResource(R.string.threshold_bpm, it) },
                onClick = { navigateToHeartRateScreen(device.macAddress) }
            )
        }
    }
}
