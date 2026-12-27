/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.screens

import android.annotation.SuppressLint
import android.content.Context.MODE_PRIVATE
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.Capability
import me.kavishdevar.librepods.data.SceneApplyState
import me.kavishdevar.librepods.data.availableListeningModes
import me.kavishdevar.librepods.presentation.MaterialIcons
import me.kavishdevar.librepods.presentation.components.BatterySessionCard
import me.kavishdevar.librepods.presentation.components.BatteryView
import me.kavishdevar.librepods.presentation.components.InfoRow
import me.kavishdevar.librepods.presentation.components.LocalSheetPageBackdrop
import me.kavishdevar.librepods.presentation.components.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.NoiseControlSettings
import me.kavishdevar.librepods.presentation.components.ObservedConnectionHealthCard
import me.kavishdevar.librepods.presentation.components.ScenePresetsDialog
import me.kavishdevar.librepods.presentation.components.SettingsBottomSheet
import me.kavishdevar.librepods.presentation.components.SleepTimerSettings
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.components.ListItemOrientation
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.components.ToggleOption
import me.kavishdevar.librepods.presentation.components.rememberSheetPageBackdrop
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.demoState
import me.kavishdevar.librepods.utils.SleepTimerManager
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration.Companion.seconds

@Composable
fun AirPodsSettingsRoute(
    viewModel: AirPodsViewModel,
    navigate: (Screen) -> Unit,
    navigateToPurchase: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val sceneApplication by viewModel.sceneApplyState.collectAsState()

    LaunchedEffect(viewModel, viewModel.isReady) {
        if (viewModel.isReady) viewModel.loadCurrentStatus()
    }

    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material
    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (m3eEnabled) 0.dp else 84.dp
    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp

    Box(Modifier.settingsSurface()) {
        AirPodsSettingsScreen(state, topPadding, bottomPadding, viewModel, navigate, navigateToPurchase, sceneApplication)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalHazeMaterialsApi::class)
@SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
@Composable
private fun AirPodsSettingsScreen(
    state: AirPodsUiState,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 16.dp,
    // Read-only previews show the same screen without a device controller.
    device: AirPodsViewModel?,
    navigate: (Screen) -> Unit,
    navigateToPurchase: () -> Unit,
    sceneApplication: SceneApplyState = SceneApplyState(),
) {
    val context = LocalContext.current
    val sharedPreferences = remember(context) { context.getSharedPreferences("settings", MODE_PRIVATE) }
    var showScenes by remember(device, state.demo) { mutableStateOf(false) }
    var showHealth by remember(state.selectedPeerVersion, state.serviceBindingId, state.isLocallyConnected) {
        mutableStateOf(false)
    }
    val insights = device?.takeIf { it.deviceInsightsEnabled }
    val sheetBackdrop = rememberSheetPageBackdrop(
        requested = (showScenes && device != null) || (showHealth && insights != null),
        source = state.isLocallyConnected,
    )
    val openDiagnostics = if (BuildConfig.PLAY_BUILD) null else ({
        showHealth = false
        navigate(Screen.Troubleshooting)
    })

    if (state.demo && device != null) BackHandler { device.exitDemoMode() }
    if (state.isLocallyConnected) {
        val capabilities = state.capabilities
        val pairedModel = state.pairedModel
        val listeningModes = remember(capabilities, state.offListeningMode) {
            availableListeningModes(capabilities, state.offListeningMode)
        }
        val listeningMode = state.controlStates[ControlCommandIdentifiers.LISTENING_MODE]?.firstOrNull()?.toInt()

        LazyColumn(
            modifier = sheetBackdrop.modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp)
        ) {
            item(key = "top_padding") { Spacer(modifier = Modifier.height(topPadding)) }
            if (state.demo) {
                item(key = "demo_notice") {
                    StyledListItem(
                        title = stringResource(R.string.demo_title),
                        name = stringResource(R.string.demo_exit),
                        description = stringResource(R.string.demo_readings),
                        orientation = ListItemOrientation.Vertical,
                        onClick = { device?.exitDemoMode() }
                    )
                }
            }
            item(key = "play_update_banner") {
                PremiumExpiryBanner(state.timeUntilFOSSPremiumExpiry)
            }

            item(key = "battery") {
                BatteryView(
                    batteryList = state.battery,
                    budsRes = pairedModel?.budsRes ?: R.drawable.airpods_pro_2_buds,
                    caseRes = pairedModel?.caseRes ?: R.drawable.airpods_pro_2_case
                )
            }
            settingsItem("battery_session", visible = insights != null) {
                BatterySessionCard(state.selectedPeer.orEmpty())
            }
            settingsItem("name", spacing = 32.dp, spacerKey = "spacer_battery") {
                StyledListItem(
                    name = stringResource(R.string.name),
                    description = state.deviceName,
                    onClick = { navigate(Screen.Rename) },
                )
            }

            val hearingCapabilities = pairedModel?.capabilities.orEmpty()
            val showProtection = Capability.PPE in hearingCapabilities
            val showHearingAid = Capability.HEARING_AID in hearingCapabilities && state.vendorIdHook
            settingsItem("hearing_health", spacing = 24.dp, visible = showProtection || showHearingAid) {
                when {
                    showProtection && showHearingAid -> StyledList(title = stringResource(R.string.hearing_health)) {
                        InfoRow(R.string.hearing_protection) { navigate(Screen.HearingProtection) }
                        InfoRow(R.string.hearing_aid) { navigate(Screen.HearingAid) }
                    }
                    showHearingAid -> StyledListItem(
                        name = stringResource(R.string.hearing_aid), onClick = { navigate(Screen.HearingAid) }
                    )
                    else -> StyledListItem(
                        title = stringResource(R.string.hearing_health), name = stringResource(R.string.hearing_protection),
                        onClick = { navigate(Screen.HearingProtection) }
                    )
                }
            }

            settingsItem("noise_control", spacerKey = "spacer_noise", visible = Capability.LISTENING_MODE in capabilities) {
                NoiseControlSettings(
                    showOffListeningMode = state.offListeningMode,
                    supportedModes = listeningModes,
                    noiseControlModeValue = listeningMode ?: 3,
                    onNoiseControlModeChanged = { device?.setControlCommandInt(ControlCommandIdentifiers.LISTENING_MODE, it) },
                )
            }
            settingsItem("scene_presets", visible = insights != null && Capability.LISTENING_MODE in capabilities) {
                StyledListItem(
                    name = stringResource(R.string.scene_presets_title),
                    description = stringResource(R.string.scene_presets_description),
                    onClick = { showScenes = true }
                )
            }

            settingsItem("press_hold", visible = Capability.STEM_CONFIG in capabilities) {
                StyledList(title = stringResource(R.string.press_and_hold_airpods)) {
                    InfoRow(R.string.left, stemActionLabel(state.leftAction)) { navigate(Screen.LongPress("Left")) }
                    InfoRow(R.string.right, stemActionLabel(state.rightAction)) { navigate(Screen.LongPress("Right")) }
                }
            }

            settingsItem("call_control", spacerKey = "spacer_call") {
                val flipped = state.flippedCallControls()
                val pressOnce = stringResource(R.string.press_once)
                val pressTwice = stringResource(R.string.press_twice)
                val (muteAction, hangUpAction) = remember(flipped, pressOnce, pressTwice) {
                    if (flipped) pressTwice to pressOnce else pressOnce to pressTwice
                }
                val mute = stringResource(R.string.mute_unmute)
                val hangUp = stringResource(R.string.hang_up)
                StyledList(title = stringResource(R.string.call_controls)) {
                    InfoRow(R.string.answer_call, pressOnce)
                    InfoRow(R.string.mute_unmute, muteAction) { navigate(Screen.CallControl(mute)) }
                    InfoRow(R.string.hang_up, hangUpAction) { navigate(Screen.CallControl(hangUp)) }
                }
            }

            item(key = "upgrade_button") {
                PremiumPrompt(state.billingReady && !state.isPremium, navigateToPurchase, before = 28.dp, after = 8.dp)
            }

            settingsItem("audio") {
                val adaptiveVolume = Capability.ADAPTIVE_VOLUME in capabilities
                val conversation = Capability.CONVERSATION_AWARENESS in capabilities
                val loudSoundReduction = Capability.LOUD_SOUND_REDUCTION in capabilities
                val adaptiveAudio = Capability.ADAPTIVE_AUDIO in capabilities
                if (adaptiveVolume || conversation || loudSoundReduction || adaptiveAudio) {
                    StyledList(title = stringResource(R.string.audio)) {
                        if (adaptiveVolume) {
                            val command = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
                            ToggleOption(R.string.personalized_volume,
                                state.controlStates[command]?.firstOrNull()?.toInt() == 1,
                                { device?.setControlCommandBoolean(command, it) },
                                R.string.personalized_volume_description, enabled = state.isPremium)
                        }
                        if (conversation) {
                            val command = ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG
                            ToggleOption(R.string.conversational_awareness,
                                state.isPremium && state.controlStates[command]?.firstOrNull()?.toInt() == 1,
                                { device?.setControlCommandBoolean(command, it) },
                                R.string.conversational_awareness_description, enabled = state.isPremium)
                        }
                        if (loudSoundReduction && state.vendorIdHook) {
                            ToggleOption(R.string.loud_sound_reduction, state.loudSoundReductionEnabled,
                                { device?.setLoudSoundReduction(it) }, R.string.loud_sound_reduction_description,
                                enabled = state.isPremium)
                        }
                        if (adaptiveAudio) InfoRow(R.string.adaptive_audio) { navigate(Screen.AdaptiveStrength) }
                        if (Capability.CUSTOM_EQ in capabilities) InfoRow(R.string.equalizer) { navigate(Screen.Equalizer) }
                    }
                }
            }

            settingsItem("connection") {
                StyledList {
                    ToggleOption(R.string.ear_detection, state.automaticEarDetectionEnabled,
                        { device?.setAutomaticEarDetectionEnabled(it) })
                    ToggleOption(R.string.automatically_connect, state.automaticConnectionEnabled,
                        { device?.setAutomaticConnectionEnabled(it) }, R.string.automatically_connect_description)
                }
            }
            if (insights != null) {
                settingsItem("connection_health") {
                    ObservedConnectionHealthCard(
                        state.selectedPeer, state.selectedPeerVersion, state.serviceBindingId,
                        insights::captureConnectionHealth, onOpenDiagnostics = openDiagnostics
                    )
                }
            }

            fun link(key: String, label: Int, to: Screen, visible: Boolean = true,
                     description: @Composable () -> String? = { null }) {
                settingsItem(key, visible = visible) {
                    StyledListItem(name = stringResource(label), description = description(), onClick = { navigate(to) })
                }
            }

            if (!state.demo) {
                link("camera_remote", R.string.camera_remote, Screen.CameraControl, visible = Capability.STEM_CONFIG in capabilities)
                link("live_translation", R.string.live_translation, Screen.LiveTranslation)
                link("live_listen", R.string.live_listen, Screen.LiveListen) { stringResource(R.string.live_listen_description) }
            }
            link("microphone", R.string.microphone_mode, Screen.MicrophoneSettings) {
                val mode = state.controlStates[ControlCommandIdentifiers.MIC_MODE]?.firstOrNull()?.toInt() ?: 0
                stringResource(microphoneLabels.getOrNull(mode) ?: R.string.microphone_automatic)
            }

            settingsItem("sleep_detection", spacerKey = "spacer_sleep", visible = Capability.SLEEP_DETECTION in capabilities) {
                DeviceControlToggle(device, state, ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG, R.string.sleep_detection)
            }

            link("head_tracking", R.string.head_gestures, Screen.HeadTracking, visible = !state.demo && Capability.HEAD_GESTURES in capabilities) {
                stringResource(if (sharedPreferences.getBoolean("head_gestures", false)) R.string.on else R.string.off)
            }

            settingsItem("dynamic_end_of_charge") {
                StyledToggle(
                    label = stringResource(R.string.optimized_charging),
                    description = stringResource(R.string.optimized_charging_description),
                    checked = state.dynamicEndOfCharge,
                    onCheckedChange = { device?.setDynamicEndOfCharge(it) }
                )
            }

            link("accessibility", R.string.accessibility, Screen.Accessibility)

            settingsItem("sleep_timer", visible = !state.demo && Capability.LISTENING_MODE in capabilities) {
                SleepTimerSettings(
                    endAt = SleepTimerManager.endAt(context),
                    currentMode = listeningMode ?: 1,
                    targetMode = SleepTimerManager.targetMode(context),
                    availableModes = listeningModes,
                    onStartTimer = { minutes, targetMode ->
                        SleepTimerManager.start(context, minutes, targetMode)
                    },
                    onCancelTimer = { SleepTimerManager.cancel(context) }
                )
            }

            settingsItem("off_listening", visible = Capability.LOUD_SOUND_REDUCTION in capabilities) {
                val id = ControlCommandIdentifiers.ALLOW_OFF_OPTION
                StyledToggle(
                    label = stringResource(R.string.off_listening_mode),
                    description = stringResource(R.string.off_listening_mode_description),
                    checked = state.controlStates[id]?.firstOrNull() == 0x01.toByte(),
                    onCheckedChange = { device?.setOffListeningMode(it) }
                )
            }

            settingsItem("about", spacing = 32.dp) {
                AboutDevice(state, navigate)
            }

            settingsItem("disconnect_button", spacing = 28.dp, spacerKey = "spacer_disconnect") {
                StyledButton(
                    onClick = { if (state.demo) device?.exitDemoMode() else device?.disconnect() },
                    backdrop = rememberLayerBackdrop(),
                    isInteractive = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(if (state.demo) R.string.demo_exit else R.string.disconnect),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "bottom_padding") { Spacer(modifier = Modifier.height(bottomPadding)) }
        }
    } else {
        DisconnectedSettings(
            state.connectionSuccessful, bottomPadding, sharedPreferences, device, navigate,
            onOpenHealth = if (insights != null) ({ showHealth = true }) else null,
            modifier = sheetBackdrop.modifier,
        )
    }

    CompositionLocalProvider(LocalSheetPageBackdrop provides sheetBackdrop) {
        if (showScenes && device != null) {
            ScenePresetsDialog(
                state.capabilities, state.isPremium, state.canApplyScenePresets, sceneApplication,
                onApply = device::applyScenePreset, onDismiss = { showScenes = false },
                backdrop = sheetBackdrop.layer,
            )
        }

        if (showHealth && insights != null) {
            SettingsBottomSheet(
                onDismiss = { showHealth = false }, backdrop = sheetBackdrop.layer,
                closeLabel = android.R.string.ok, modifier = Modifier.heightIn(max = 560.dp),
            ) {
                Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    ObservedConnectionHealthCard(
                        state.selectedPeer ?: sharedPreferences.getString("mac_address", null),
                        state.selectedPeerVersion, state.serviceBindingId, insights::captureConnectionHealth,
                        onOpenDiagnostics = openDiagnostics,
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutDevice(state: AirPodsUiState, navigate: (Screen) -> Unit) {
    var serialIndex by remember { mutableIntStateOf(0) }
    val device = state.device
    val serial = when (serialIndex) {
        1 -> device?.leftSerialNumber
        2 -> device?.rightSerialNumber
        else -> device?.serialNumber
    }.orEmpty()
    val apple = LocalDesignSystem.current == DesignSystem.Apple
    val serialLabel = when (serialIndex) {
        1 -> if (apple) "􀀛 $serial" else "${stringResource(R.string.left)} $serial"
        2 -> if (apple) "􀀧 $serial" else "${stringResource(R.string.right)} $serial"
        else -> serial
    }
    StyledList(title = stringResource(R.string.about)) {
        val model = device?.model
        InfoRow(R.string.model_name, if (state.demo) model?.displayName.orEmpty() else model?.name ?: "AirPods")
        InfoRow(R.string.model_number, device?.actualModelNumber.orEmpty())
        InfoRow(R.string.serial_number, serialLabel) { serialIndex = (serialIndex + 1) % 3 }
        InfoRow(R.string.version, device?.version3.orEmpty()) { navigate(Screen.VersionInfo) }
    }
}

@Composable
private fun DisconnectedSettings(
    hasSavedDevice: Boolean, bottomPadding: Dp, preferences: SharedPreferences,
    device: AirPodsViewModel?, navigate: (Screen) -> Unit, onOpenHealth: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    val backdrop = rememberLayerBackdrop()
    val reconnecting = remember { mutableStateOf(false) }
    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var offerDemo by remember(device) { mutableStateOf(false) }
    if (offerDemo && device != null) {
        AlertDialog(
            onDismissRequest = { offerDemo = false },
            title = { Text(stringResource(R.string.demo_title)) },
            text = { Text(stringResource(R.string.demo_readings)) },
            confirmButton = {
                TextButton(onClick = {
                    offerDemo = false
                    device.activateDemoMode()
                }) { Text(stringResource(R.string.demo_start)) }
            },
            dismissButton = {
                TextButton(onClick = { offerDemo = false }) { Text(stringResource(R.string.back)) }
            }
        )
    }
    LaunchedEffect(reconnecting.value) {
        if (reconnecting.value) {
            delay(5.seconds)
            reconnecting.value = false
        }
    }
    val demoTaps = Modifier.pointerInput(Unit) {
        detectTapGestures(onTap = {
            val now = System.currentTimeMillis()
            if (now - lastTapTime > 400) tapCount = 0
            lastTapTime = now
            if (++tapCount >= 5) {
                tapCount = 0
                offerDemo = true
            }
        })
    }
    val longPress = if (material) Modifier.pointerInput(Unit) {
        detectTapGestures(onLongPress = { offerDemo = true })
    } else Modifier
    Box(
        modifier = modifier.drawBackdrop(
            backdrop = rememberLayerBackdrop(), exportedBackdrop = backdrop,
            shape = { RoundedCornerShape(0.dp) }, highlight = { Highlight.Ambient.copy(alpha = 0f) }, effects = {}
        ).fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = bottomPadding).then(longPress),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = if (material) Modifier.padding(horizontal = 32.dp).then(demoTaps) else Modifier.fillMaxWidth(),
            horizontalAlignment = if (material) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = if (material) Arrangement.Top else Arrangement.Center
        ) {
            if (material) {
                ReconnectIndicator(hasSavedDevice, preferences, reconnecting) { device?.reconnectFromSavedMac() }
            } else {
                Column(Modifier.fillMaxWidth().then(demoTaps)) {
                    val typography = MaterialTheme.typography
                    Text(stringResource(R.string.airpods_not_connected), style = typography.displaySmall,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.airpods_not_connected_description), style = typography.bodyLarge,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (hasSavedDevice) {
                    DisconnectedButton(R.string.reconnect_to_last_device, backdrop, enabled = !reconnecting.value) {
                        device?.reconnectFromSavedMac()
                        reconnecting.value = true
                    }
                }
            }
            BatteryHistoryPreview(onClick = { navigate(Screen.BatteryHistory) })
            if (onOpenHealth != null) {
                TextButton(onClick = onOpenHealth, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.connection_health_open))
                }
            }
        }
        if (!BuildConfig.PLAY_BUILD) {
            val troubleshoot = { navigate(Screen.Troubleshooting) }
            val bottom = Modifier.align(Alignment.BottomCenter)
            if (material) {
                OutlinedButton(onClick = troubleshoot, modifier = bottom.padding(24.dp)) {
                    Text(stringResource(R.string.troubleshooting), style = MaterialTheme.typography.labelMedium)
                }
            } else {
                DisconnectedButton(R.string.troubleshooting, backdrop, bottom, style = MaterialButtonStyle.Outlined,
                    onClick = troubleshoot)
            }
        }
    }
}

@Composable
private fun DisconnectedButton(
    label: Int, backdrop: Backdrop, modifier: Modifier = Modifier, enabled: Boolean = true,
    style: MaterialButtonStyle = MaterialButtonStyle.Tonal, onClick: () -> Unit
) {
    StyledButton(
        onClick = onClick, backdrop = backdrop, enabled = enabled, materialButtonStyle = style,
        modifier = modifier.fillMaxWidth().padding(16.dp).widthIn(max = 200.dp)
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReconnectIndicator(
    hasSavedDevice: Boolean, preferences: SharedPreferences, working: MutableState<Boolean>, reconnect: () -> Unit
) {
    var reconnecting by working
    val colors = MaterialTheme.colorScheme
    if (!hasSavedDevice) {
        Text(stringResource(R.string.airpods_not_connected), style = MaterialTheme.typography.headlineMedium,
            color = colors.primary)
        if (preferences.getBoolean("bypass_device_check.v2", false)) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.compatibility_check_bypassed), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface, textAlign = TextAlign.Center)
        }
        return
    }
    val label = stringResource(if (reconnecting) R.string.reconnecting else R.string.tap_to_reconnect)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val shapes = remember {
        with(MaterialShapes) { listOf(Cookie9Sided, Clover4Leaf, SoftBurst, Sunny, Pentagon, Cookie4Sided, Oval) }
    }
    val pressProgress by animateFloatAsState(if (pressed) 1f / shapes.lastIndex else 0f)
    Box(
        Modifier.size(240.dp).background(colors.surfaceBright, CircleShape)
            .clickable(interactionSource = interactions, indication = ripple(bounded = false, radius = 120.dp),
                enabled = !reconnecting, role = Role.Button, onClickLabel = label) {
                reconnecting = true
                reconnect()
            },
        contentAlignment = Alignment.Center
    ) {
        val shapeColor = if (reconnecting) colors.tertiaryContainer else colors.secondaryContainer
        AnimatedPolygons(Modifier.size(192.dp), shapes, shapeColor, animate = reconnecting) { pressProgress }
        Icon(if (reconnecting) MaterialIcons.bluetooth_searching else MaterialIcons.headset_off,
            contentDescription = label, modifier = Modifier.size(84.dp),
            tint = if (reconnecting) colors.onPrimaryContainer else colors.onSecondaryContainer)
    }
    Spacer(Modifier.height(40.dp))
    Text(label,
        style = MaterialTheme.typography.labelSmallEmphasized, color = colors.primary)
}

@Preview(name = "Apple")
@Composable
fun AirPodsSettingsScreenPreviewApple() = AirPodsSettingsPreview(material = false)

@Preview(name = "Material")
@Composable
fun AirPodsSettingsScreenPreviewMaterial() = AirPodsSettingsPreview(material = true)

@Composable
private fun AirPodsSettingsPreview(material: Boolean) {
    SettingsPreview(material, wrap = false) {
        AirPodsSettingsScreen(demoState, device = null, navigate = {}, navigateToPurchase = {})
    }
}

private fun LazyListScope.gap(key: String, height: Dp) {
    item(key = key) { Spacer(Modifier.height(height)) }
}

private fun LazyListScope.settingsItem(
    key: String,
    spacing: Dp = 16.dp,
    spacerKey: String = "spacer_$key",
    visible: Boolean = true,
    content: @Composable LazyItemScope.() -> Unit
) {
    if (!visible) return
    gap(spacerKey, spacing)
    item(key = key, content = content)
}
