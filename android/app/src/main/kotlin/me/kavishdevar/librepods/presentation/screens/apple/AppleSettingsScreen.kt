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

package me.kavishdevar.librepods.presentation.screens.apple

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.microphoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.presentation.components.ControlRecoveryAction
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.bluetooth.att.AttStatus
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.liveHeartRate
import me.kavishdevar.librepods.core.data.heartrate.supportsHeartRate
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.data.CallAction
import me.kavishdevar.librepods.data.singleCallPress
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.availableListeningModes
import me.kavishdevar.librepods.presentation.components.apple.AboutCard
import me.kavishdevar.librepods.presentation.components.apple.ListeningShortcutSettings
import me.kavishdevar.librepods.presentation.components.apple.AudioSettings
import me.kavishdevar.librepods.presentation.components.apple.BatteryView
import me.kavishdevar.librepods.presentation.components.apple.CallControlSettings
import me.kavishdevar.librepods.presentation.components.apple.ConnectionSettings
import me.kavishdevar.librepods.presentation.components.apple.ConversationControls
import me.kavishdevar.librepods.presentation.components.apple.HearingHealthSettings
import me.kavishdevar.librepods.presentation.components.apple.ListeningModeFeedback
import me.kavishdevar.librepods.presentation.components.apple.NoiseControlSettings
import me.kavishdevar.librepods.presentation.components.apple.PressAndHoldSettings
import me.kavishdevar.librepods.presentation.components.apple.RepeatedPressSettings
import me.kavishdevar.librepods.data.supportsMediaHold
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.screens.live.LiveAudioLinks
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.shortcuts.supportsCameraRemote

@Composable
fun AppleSettingsRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    navigateToRename: () -> Unit,
    navigateToHearingProtection: () -> Unit,
    navigateToHearingAid: () -> Unit,
    navigateToLeftLongPress: () -> Unit,
    navigateToRightLongPress: () -> Unit,
    navigateToPurchase: () -> Unit,
    navigateToEqualizer: () -> Unit,
    navigateToMediaEqualizer: () -> Unit,
    navigateToHeadTracking: () -> Unit,
    navigateToAccessibility: () -> Unit,
    navigateToVersion: () -> Unit,
    navigateToCallControlScreen: (action: CallAction) -> Unit,
    navigateToMicrophoneSettings: () -> Unit,
    navigateToRecordingScreen: () -> Unit,
    timerSummary: String?,
    navigateToSleepTimer: () -> Unit,
    navigateToCamera: () -> Unit,
    navigateToLiveListen: () -> Unit,
    navigateToLiveTranslation: () -> Unit,
    navigateToDebugScreen: () -> Unit,
    navigateToHeartRateScreen: () -> Unit,
    navigateToOverlaySettings: () -> Unit,
    navigateToProxConnectSettings: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val session = viewModel.currentControlSession()
    val volumeControl by viewModel.conversationVolume.collectAsStateWithLifecycle(null)

    AppleSettingsScreen(
        uiState = uiState,
        controls = viewModel.controls,
        applyScene = { id -> viewModel.controls.applyScene(id) { viewModel.billingManager.provider.isPremium.value } },

        controlSession = session,
        volumeWarning = volumeControl?.unconfirmed == true,
        restoreVolume = volumeControl?.restore,
        setControlCommandInt = { id, value ->
            if (session != null) viewModel.controls.queueControl(id, byteArrayOf(value.toByte()), session)
        },
        setAdaptiveLevel = { owner, level ->
            viewModel.controls.queueControl(ControlCommandIdentifier.AUTO_ANC_STRENGTH, byteArrayOf(level.toByte()), owner) {
                viewModel.billingManager.provider.isPremium.value
            }
        },
        setControlCommandBoolean = { id, value -> viewModel.setControlCommand(id, value) },
//            setControlCommandByte = { id, value -> viewModel.setControlCommand(id, value) },
//            setControlCommandValue = { id, value -> viewModel.setControlCommand(id, value) },

        readCharacteristic = viewModel::readCharacteristic,
        saveCharacteristic = viewModel::saveCharacteristic,

        updateSettings = viewModel::updateSettings,

//            onAutomaticConnectionChanged = viewModel::setAutomaticConnectionEnabled,
        disconnect = viewModel::disconnect,
        onRecoverControls = viewModel::recoverControls,

        navigateBack = navigateBack,
        navigateToRename = navigateToRename,
        navigateToHearingProtection = navigateToHearingProtection,
        navigateToHearingAid = navigateToHearingAid,
        navigateToLeftLongPress = navigateToLeftLongPress,
        navigateToRightLongPress = navigateToRightLongPress,
        navigateToPurchase = navigateToPurchase,
        navigateToEqualizer = navigateToEqualizer,
        navigateToMediaEqualizer = navigateToMediaEqualizer.takeIf { session != null },
        navigateToHeadTracking = navigateToHeadTracking,
        navigateToAccessibility = navigateToAccessibility,
        navigateToVersion = navigateToVersion,
        navigateToCallControlScreen = navigateToCallControlScreen,
        navigateToMicrophoneSettings = navigateToMicrophoneSettings,
        navigateToRecordingScreen = navigateToRecordingScreen,
        timerSummary = timerSummary,
        navigateToSleepTimer = navigateToSleepTimer,
        navigateToCamera = navigateToCamera,
        navigateToLiveListen = navigateToLiveListen,
        navigateToLiveTranslation = navigateToLiveTranslation,
        navigateToHeartRateScreen = navigateToHeartRateScreen,
        navigateToDebugScreen = navigateToDebugScreen,
        navigateToOverlaySettings = navigateToOverlaySettings,
        navigateToProxConnectSettings = navigateToProxConnectSettings
    )
}

@SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
@Composable
fun AppleSettingsScreen(
    uiState: AppleUiState,
    controls: me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager? = null,
    applyScene: (me.kavishdevar.librepods.data.ScenePresetId) -> Unit = {},

    setControlCommandInt: (ControlCommandIdentifier, Int) -> Unit,
    controlSession: Long? = controls?.sessionId,
    onRecoverControls: ((ControlRecovery) -> Unit)? = null,
    volumeWarning: Boolean = false,
    restoreVolume: (() -> Unit)? = null,
    setAdaptiveLevel: (Long, Int) -> Unit = { _, level ->
        setControlCommandInt(ControlCommandIdentifier.AUTO_ANC_STRENGTH, level)
    },
    setControlCommandBoolean: (ControlCommandIdentifier, Boolean) -> Unit,
//        setControlCommandByte: (ControlCommandIdentifier, Byte) -> Unit,
//        setControlCommandValue: (ControlCommandIdentifier, ByteArray) -> Unit,

    readCharacteristic: (ATTHandle) -> Unit = {},
    saveCharacteristic: (ATTHandle, AttReading, ByteArray) -> Unit = { _, _, _ -> },

    updateSettings: (transform: (AppleSettings) -> AppleSettings) -> Unit,

//    onAutomaticEarDetectionChanged: (Boolean) -> Unit,
//    onAutomaticConnectionChanged: (Boolean) -> Unit,

    disconnect: () -> Unit,

    navigateBack: (() -> Unit)?,
    navigateToRename: () -> Unit,
    navigateToHearingProtection: () -> Unit,
    navigateToHearingAid: () -> Unit,
    navigateToLeftLongPress: () -> Unit,
    navigateToRightLongPress: () -> Unit,
    navigateToPurchase: () -> Unit,
    navigateToEqualizer: () -> Unit,
    navigateToMediaEqualizer: (() -> Unit)? = null,
    navigateToHeadTracking: () -> Unit,
    navigateToAccessibility: () -> Unit,
    navigateToVersion: () -> Unit,
    navigateToCallControlScreen: (action: CallAction) -> Unit,
    navigateToMicrophoneSettings: () -> Unit,
    navigateToRecordingScreen: () -> Unit,
    timerSummary: String?,
    navigateToSleepTimer: () -> Unit,
    navigateToCamera: () -> Unit,
    navigateToLiveListen: () -> Unit,
    navigateToLiveTranslation: () -> Unit,
    navigateToHeartRateScreen: () -> Unit,
    navigateToDebugScreen: () -> Unit,
    navigateToOverlaySettings: () -> Unit,
    navigateToProxConnectSettings: () -> Unit
) {
    val state = uiState.state
    val settings = uiState.settings
    val metadata = uiState.metadata

    val spec = AirPodsSpecs.getSpec(metadata.model)

    val baseCapabilities = spec.baseCapabilities

    val showScenes = remember(controls) { mutableStateOf(false) }
    if (showScenes.value && controls != null) {
        val application by controls.sceneResults.collectAsState()
        val session by controls.batterySessions.collectAsState()
        me.kavishdevar.librepods.presentation.components.ScenePresetsDialog(
            baseCapabilities, uiState.isPremium, session.connected, application,
            applyScene, { showScenes.value = false }
        )
    }
    val debugMode = LocalDebugMode.current

    StyledScaffold(
        title = uiState.metadata.name,
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        if (debugMode) {
            var offset by remember { mutableStateOf(Offset.Zero) }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.35f)
                    .zIndex(999f)
                    .offset {
                        IntOffset(offset.x.roundToInt(), offset.y.roundToInt())
                    }
                    .background(MaterialTheme.colorScheme.surfaceDim.copy(0.4f))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offset += dragAmount
                        }
                    }
            ) {
                Text(
                    text = "[debug]" +
                        "\nstate: ${state.state}" +
                        "\ncase lid: ${state.caseLidOpen}" +
                        "\nbattery: ${state.battery.format()}" +
                        "\nconnectedDevices: ${state.connectedDevices.size}" +
                        "\naudioSource: ${state.audioSource.type}" +
                        "\nprimary: ${state.primaryComponent}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 8.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(8.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item(key = "top_padding") { Spacer(modifier = Modifier.height(topPadding)) }

            item(key = "spacer_battery") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "battery") {
                BatteryView(state.battery, spec)
            }

            if (controls != null) {
                item(key = "battery_session") {
                    me.kavishdevar.librepods.presentation.components.BatterySessionCard(controls, spec)
                }
            }
            item(key = "history_settings") {
                Spacer(Modifier.height(16.dp))
                BatteryHistorySettings(settings, updateSettings)
            }
            item(key = "spacer_name") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "name") {
                StyledListItem(
                    contentText = stringResource(R.string.name),
                    supportingText = metadata.name,
                    onClick = navigateToRename,
                )
            }

            val hasHearingAidCapability = baseCapabilities.contains(BaseCapability.HEARING_AID)
            val hasPPECapability = baseCapabilities.contains(BaseCapability.PPE)

            if (hasHearingAidCapability || hasPPECapability) {
                if (hasPPECapability || uiState.vendorIdHook) {
                    item(key = "spacer_hearing_health") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
                item(key = "hearing_health") {
                    HearingHealthSettings(
                        hasPPECapability = hasPPECapability,
                        hasHearingAidCapability = hasHearingAidCapability,
                        vendorIdHook = uiState.vendorIdHook,
                        navigateToHearingProtection = navigateToHearingProtection,
                        navigateToHearingAid = navigateToHearingAid
                    )
                }
            }

            if (baseCapabilities.contains(BaseCapability.LISTENING_MODE)) {
                if (controls != null) {
                    item(key = "scenes") {
                        Spacer(Modifier.height(16.dp))
                        StyledListItem(contentText = stringResource(R.string.scene_presets_title),
                            onClick = { showScenes.value = true })
                    }
                }
                item(key = "spacer_noise") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
                item(key = "listening_mode") {
                    key(controls, controlSession) {
                        NoiseControlSettings(
                            supportsAdaptive = BaseCapability.ADAPTIVE_AUDIO in baseCapabilities,
                            modifier = Modifier.heightIn(min = 100.dp),
                            showOffListeningMode = state.controlStates[ControlCommandIdentifier.ALLOW_OFF_OPTION]?.getOrNull(0)?.toInt() == 1,
                            noiseControlModeValue = state.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.getOrNull(0)?.toInt() ?: 0,
                            onNoiseControlModeChanged = {
                                setControlCommandInt(
                                    ControlCommandIdentifier.LISTENING_MODE, it
                                )
                            },
                        )
                        if (controls != null && controlSession != null) {
                            ListeningModeFeedback(controls, controlSession, Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }

                if (baseCapabilities.contains(BaseCapability.ADAPTIVE_AUDIO)) {
                    item(key = "adaptive_strength") {
                        val active = state.controlStates[ControlCommandIdentifier.LISTENING_MODE]
                            ?.firstOrNull()?.toInt() == 4
                        AnimatedVisibility(
                            visible = active,
                            enter = remember {
                                fadeIn() + slideInVertically()
                            },
                            exit = remember {
                                fadeOut() + slideOutVertically()
                            }
                        ) {
                            val reported = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]
                                ?.firstOrNull()?.toInt()
                            val owner = controlSession?.takeIf { uiState.isPremium && active }
                            val strength = rememberLevelEdit(owner, reported) {
                                AccessoryLevelEdit.adaptive(reported) { level ->
                                    if (owner != null) setAdaptiveLevel(owner, level)
                                }
                            }

                            StyledSlider(
                                label = stringResource(R.string.customize_adaptive_audio),
                                value = 100f - strength.value,
                                onValueChange = { if (owner != null) strength.change(100f - it) },
                                valueRange = 0f..100f,
                                snapPoints = listOf(0f, 50f, 100f),
                                startImageVector = LocalIcons.current.SpeakerMin,
                                endImageVector = LocalIcons.current.SpeakerMax,
                                independent = true,
                                description = stringResource(R.string.adaptive_audio_description),
                                enabled = owner != null
                            )

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
                item(key = "home_listening_shortcut") {
                    Spacer(Modifier.height(16.dp))
                    ListeningShortcutSettings(
                        modes = remember(baseCapabilities) { availableListeningModes(baseCapabilities, allowOff = false) },
                        selected = settings.listeningShortcut
                    ) { pair ->
                        updateSettings { it.copy(listeningShortcut = pair) }
                    }
                }
            }

            item(key = "live_audio") {
                Spacer(modifier = Modifier.height(16.dp))
                LiveAudioLinks(navigateToLiveListen, navigateToLiveTranslation)
            }

            if ((metadata.firmwareMajor ?: 0) >= 8) {
                item(key = "spacer_recording") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
                item(key = "recording") {
                    StyledListItem(
                        contentText = stringResource(R.string.recorder),
                        supportingText = stringResource(R.string.recorder_description),
                        onClick = navigateToRecordingScreen,
                        orientation = StyledListItemOrientation.Vertical
                    )
                }
            }

            if (metadata.model.supportsHeartRate()) {
                val showAlertDisabledMessage = state.hrmState == BuddyState.INACTIVE && settings.hrmAlertEnabled
                item(key = "spacer_heart_rate") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
                item(key = "heart_rate") {
                    StyledListItem(
                        contentText = stringResource(R.string.heart_rate),
                        onClick = navigateToHeartRateScreen,
                        supportingText = when {
                            showAlertDisabledMessage -> stringResource(R.string.heart_rate_alerts_disabled_warning)
                            state.hrmState == BuddyState.INACTIVE -> null
                            else -> state.liveHeartRate?.let { stringResource(R.string.threshold_bpm, it.bpm) }
                                ?: stringResource(R.string.waiting_ellipsis)
                        },
                        orientation = if (showAlertDisabledMessage) StyledListItemOrientation.Vertical else StyledListItemOrientation.Horizontal
                    )
                }
            }

            if (baseCapabilities.contains(BaseCapability.STEM_CONFIG)) {
                item(key = "spacer_press_hold") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
                item(key = "press_hold") {
                    PressAndHoldSettings(
                        leftAction = settings.leftLongPressAction,
                        rightAction = settings.rightLongPressAction,
                        navigateToLeftLongPress = navigateToLeftLongPress,
                        navigateToRightLongPress = navigateToRightLongPress
                    )
                }
                if (uiState.isPremium && metadata.model.supportsMediaHold()) {
                    item(key = "repeat_presses") {
                        Spacer(Modifier.height(16.dp))
                        RepeatedPressSettings(metadata.model, settings.repeatedPresses) { selected ->
                            updateSettings { it.copy(repeatedPresses = selected) }
                        }
                    }
                }
            }

            item(key = "spacer_call") {
                Spacer(modifier = Modifier.height(16.dp))
            }
            item(key = "call_control") {
                CallControlSettings(state.singleCallPress, navigateToCallControlScreen)
            }

            if (metadata.model.supportsCameraRemote()) {
                item(key = "camera_control") {
                    Spacer(modifier = Modifier.height(16.dp))
                    StyledListItem(
                        contentText = stringResource(R.string.camera_remote),
                        supportingText = stringResource(settings.cameraGesture.label()),
                        onClick = navigateToCamera
                    )
                }
            }

            item(key = "upgrade_button") {
                if (!uiState.isPremium) {
                    Spacer(modifier = Modifier.height(28.dp))
                    StyledButton(
                        onClick = navigateToPurchase,
                        modifier = Modifier.fillMaxWidth(),
                        maxScale = 0.05f,
                        surfaceColor = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            stringResource(R.string.unlock_advanced_features),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            item(key = "spacer_audio") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "audio") {
                val adaptiveVolumeCapability = baseCapabilities.contains(BaseCapability.ADAPTIVE_VOLUME)
                val conversationAwarenessCapability = baseCapabilities.contains(BaseCapability.CONVERSATION_AWARENESS)
                val loudSoundReductionCapability = ATTHandle.LOUD_SOUND_REDUCTION.supportedBy(metadata.model)

                val adaptiveVolumeChecked = state.controlStates[ControlCommandIdentifier.ADAPTIVE_VOLUME_CONFIG]?.getOrNull(0) == 0x01.toByte()
                val conversationAwarenessChecked = state.controlStates[ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG]?.getOrNull(0) == 0x01.toByte()

                val handle = ATTHandle.LOUD_SOUND_REDUCTION
                val reading = state.characteristics[handle]
                AudioSettings(
                    adaptiveVolumeCapability = adaptiveVolumeCapability,
                    conversationAwarenessCapability = conversationAwarenessCapability,
                    loudSoundReductionCapability = loudSoundReductionCapability,
                    customEqCapability = (metadata.firmwareMajor ?: 0) >= 9,
                    adaptiveVolumeChecked = adaptiveVolumeChecked,
                    onAdaptiveVolumeCheckedChange = { checked ->
                        setControlCommandBoolean(
                            ControlCommandIdentifier.ADAPTIVE_VOLUME_CONFIG,
                            checked
                        )
                    },
                    conversationAwarenessChecked = conversationAwarenessChecked && uiState.isPremium,
                    onConversationAwarenessCheckedChange = { checked ->
                        setControlCommandBoolean(
                            ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG,
                            checked
                        )
                    },
                    loudSoundReductionChecked = state.loudSoundReductionEnabled,
                    loudSoundReady = reading?.status == AttStatus.READY,
                    onLoudSoundReductionCheckedChange = { checked ->
                        if (reading != null) saveCharacteristic(handle, reading, byteArrayOf(if (checked) 1 else 0))
                    },
                    navigateToEqualizer = navigateToEqualizer,
                    navigateToMediaEqualizer = navigateToMediaEqualizer,
                    vendorIdHook = uiState.vendorIdHook,
                    isPremium = uiState.isPremium
                )
                if (loudSoundReductionCapability && uiState.vendorIdHook && uiState.isPremium) {
                    CharacteristicStatus(handle, reading) { readCharacteristic(handle) }
                }
            }

            if (uiState.isPremium && BaseCapability.CONVERSATION_AWARENESS in baseCapabilities &&
                state.controlStates[ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG]?.firstOrNull() == 1.toByte()) {
                item(key = "conversation_controls") {
                    Spacer(Modifier.height(16.dp))
                    ConversationControls(settings, spec.hasSeparateEarbuds, volumeWarning, restoreVolume, updateSettings)
                }
            }

            item(key = "spacer_connection") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "connection") {
                ConnectionSettings(
                    automaticEarDetectionEnabled = settings.earDetectionEnabled &&
                        (state.controlStates[ControlCommandIdentifier.EAR_DETECTION_CONFIG]?.firstOrNull()?.toInt() ?: 1) == 1,
                    onAutomaticEarDetectionChanged = { enabled -> setControlCommandBoolean(ControlCommandIdentifier.EAR_DETECTION_CONFIG, enabled); updateSettings { it.copy(earDetectionEnabled = enabled) } },
                    automaticConnectionEnabled = state.controlStates[ControlCommandIdentifier.SMART_ROUTING_MODE]?.getOrNull(0) == 0x01.toByte(),
                    onAutomaticConnectionChanged = { setControlCommandBoolean(ControlCommandIdentifier.SMART_ROUTING_MODE, it) },
                    disconnectWhenNotWearing = settings.disconnectWhenNotWearing,
                    onDisconnectWhenNotWearingChanged = { enabled -> updateSettings { it.copy(disconnectWhenNotWearing = enabled) } },
                    navigateToProxConnectSettings = navigateToProxConnectSettings
                )
            }

            item(key = "spacer_microphone") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "microphoneState") {
                StyledListItem(
                    contentText = stringResource(R.string.microphone_mode),
                    supportingText = stringResource(state.microphoneMode(controlSession)?.label
                        ?: R.string.microphone_unreported),
                    onClick = navigateToMicrophoneSettings
                )
            }

            if ((metadata.model != AirPodsModel.UNKNOWN && BaseCapability.LISTENING_MODE in baseCapabilities) ||
                timerSummary != null) {
                item(key = "timer") {
                    Spacer(modifier = Modifier.height(16.dp))
                    StyledListItem(
                        contentText = stringResource(R.string.sleep_timer),
                        supportingText = timerSummary,
                        onClick = navigateToSleepTimer
                    )
                }
            }

            if (baseCapabilities.contains(BaseCapability.SLEEP_DETECTION)) {
                item(key = "spacer_sleep") { Spacer(modifier = Modifier.height(16.dp)) }
                item(key = "sleep_detection") {
                    val id = ControlCommandIdentifier.SLEEP_DETECTION_CONFIG
                    StyledToggle(
                        label = stringResource(R.string.sleep_detection),
                        checked = state.controlStates[id]?.getOrNull(0) == 0x01.toByte(),
                        onCheckedChange = { setControlCommandBoolean(id, it) },
                        enabled = uiState.isPremium
                    )
                }
            }

            if (baseCapabilities.contains(BaseCapability.HEAD_GESTURES)) {
                item(key = "spacer_head_tracking") { Spacer(modifier = Modifier.height(16.dp)) }
                item(key = "head_tracking") {
                    StyledListItem(
                        contentText = stringResource(R.string.head_gestures),
                        supportingText = stringResource(if (settings.activeCallGestures.enabled) R.string.on else R.string.off),
                        onClick = navigateToHeadTracking
                    )
                }
            }

            item(key = "spacer_dynamic_end_of_charge") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "dynamic_end_of_charge") {
                StyledToggle(
                    label = stringResource(R.string.optimized_charging),
                    description = stringResource(R.string.optimized_charging_description),
                    checked = state.controlStates[ControlCommandIdentifier.DYNAMIC_END_OF_CHARGE]?.getOrNull(0) == 0x01.toByte(),
                    onCheckedChange = { setControlCommandBoolean(ControlCommandIdentifier.DYNAMIC_END_OF_CHARGE, it) }
                )
            }

            item(key = "spacer_accessibility") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "accessibility") {
                StyledListItem(
                    contentText = stringResource(R.string.accessibility), onClick = navigateToAccessibility
                )
            }

            if (baseCapabilities.contains(BaseCapability.LOUD_SOUND_REDUCTION) && ((metadata.firmwareMajor ?: 0) >= 8)) {
                item(key = "spacer_off_listening") { Spacer(modifier = Modifier.height(16.dp)) }
                item(key = "off_listening") {
                    val id = ControlCommandIdentifier.ALLOW_OFF_OPTION
                    StyledToggle(
                        label = stringResource(R.string.off_listening_mode),
                        description = stringResource(R.string.off_listening_mode_description),
                        checked = state.controlStates[id]?.getOrNull(0) == 0x01.toByte(),
                        onCheckedChange = { setControlCommandBoolean(id, it) }
                    )
                }
            }

            item(key = "spacer_overlay_settings") { Spacer(modifier = Modifier.height(16.dp)) }
            item(key = "overlay_settings") {
                StyledListItem(
                    contentText = stringResource(R.string.overlay_settings),
                    onClick = navigateToOverlaySettings
                )
            }

            item(key = "spacer_about") { Spacer(modifier = Modifier.height(32.dp)) }
            item(key = "about") {
                AboutCard(
                    modelName = metadata.modelName,
                    actualModel = metadata.modelNumber,
                    serialNumbers = listOf(metadata.serialNumber, metadata.leftSerialNumber, metadata.rightSerialNumber),
                    version = metadata.firmwareVersion ?: metadata.version3.ifBlank { null },
                    navigateToVersion = navigateToVersion
                )
            }

            if (controls != null) {
                item(key = "connection_health") {
                    val update by controls.controlUpdates.collectAsStateWithLifecycle()
                    val retry by controls.controlRecovery.collectAsStateWithLifecycle()
                    val offer = retry?.takeIf { it.session == controlSession }
                    val scope = rememberCoroutineScope()
                    me.kavishdevar.librepods.presentation.components.ObservedConnectionHealthCard(
                        controls.peer, controlSession ?: controls.sessionId, System.identityHashCode(controls).toLong(),
                        controls::healthSnapshot,
                        modifier = Modifier.padding(top = 16.dp),
                        onOpenDiagnostics = if (debugMode) navigateToDebugScreen else null,
                        controlUpdate = update?.takeIf { it.session == controlSession }?.status,
                        controlRecovery = if (offer == null || onRecoverControls == null) null else {
                            { key(offer) { ControlRecoveryAction { onRecoverControls(offer) } } }
                        },
                        onRequestControls = if (controlSession == null) null else {
                            { scope.launch { controls.requestControlUpdates(controlSession) } }
                        }
                    )
                }
            }
            item(key = "spacer_disconnect") { Spacer(modifier = Modifier.height(28.dp)) }
            if (controls != null && controlSession != null) {
                item(key = "bluetooth_control") {
                    BluetoothControl(controls.peer, controlSession) { controls.sessionId == controlSession }
                }
            }
            item(key = "disconnect_button") {
                StyledButton(
                    onClick = disconnect,
                    isInteractive = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(R.string.disconnect),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "spacer_debug") { Spacer(modifier = Modifier.height(16.dp)) }

            if (debugMode) {
                item(key = "show_cached_battery") {
                    StyledToggle(
                        label = "show cached battery",
                        checked = settings.cacheDisconnectedComponentBattery,
                        onCheckedChange = { enabled ->
                            updateSettings { it.copy(cacheDisconnectedComponentBattery = enabled) }
                        }
                    )
                }
                item(key = "debug_button") {
                    StyledListItem(
                        contentText = "debug",
                        onClick = navigateToDebugScreen
                    )
                }
            }

            item(key = "bottom_padding") { Spacer(modifier = Modifier.height(bottomPadding)) }
        }
    }
}

@Preview(name = "Apple")
@Composable
fun AppleSettingsScreenPreviewApple() {
    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Apple,
        )
    ) {
        AppleSettingsScreen(
            uiState = AppleUiState(),

            setControlCommandInt = { _, _ -> },
            setControlCommandBoolean = { _, _ -> },

            updateSettings = { _ -> },

            disconnect = {},

            navigateBack = null,
            navigateToRename = {},
            navigateToHearingProtection = {},
            navigateToHearingAid = {},
            navigateToLeftLongPress = {},
            navigateToRightLongPress = {},
            navigateToPurchase = {},
            navigateToEqualizer = {},
            navigateToHeadTracking = {},
            navigateToAccessibility = {},
            navigateToVersion = {},
            navigateToCallControlScreen = {},
            navigateToMicrophoneSettings = {},
            navigateToRecordingScreen = {},
            timerSummary = null,
            navigateToSleepTimer = {},
            navigateToCamera = {},
            navigateToLiveListen = {},
            navigateToLiveTranslation = {},
            navigateToHeartRateScreen = {},
            navigateToDebugScreen = {},
            navigateToOverlaySettings = {},
            navigateToProxConnectSettings = {}
        )
    }
}

@Preview(name = "Material")
@Composable
fun AppleSettingsScreenPreviewMaterial() {
    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Material,
        )
    ) {
        AppleSettingsScreen(
            uiState = AppleUiState(),

            setControlCommandInt = { _, _ -> },
            setControlCommandBoolean = { _, _ -> },

            updateSettings = { _ -> },

            disconnect = {},

            navigateBack = null,
            navigateToRename = {},
            navigateToHearingProtection = {},
            navigateToHearingAid = {},
            navigateToLeftLongPress = {},
            navigateToRightLongPress = {},
            navigateToPurchase = {},
            navigateToEqualizer = {},
            navigateToHeadTracking = {},
            navigateToAccessibility = {},
            navigateToVersion = {},
            navigateToCallControlScreen = {},
            navigateToMicrophoneSettings = {},
            navigateToRecordingScreen = {},
            timerSummary = null,
            navigateToSleepTimer = {},
            navigateToCamera = {},
            navigateToLiveListen = {},
            navigateToLiveTranslation = {},
            navigateToHeartRateScreen = {},
            navigateToDebugScreen = {},
            navigateToOverlaySettings = {},
            navigateToProxConnectSettings = {}
        )
    }
}
