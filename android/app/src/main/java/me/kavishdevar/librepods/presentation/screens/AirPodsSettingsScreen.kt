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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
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
import me.kavishdevar.librepods.presentation.MaterialIcons
import me.kavishdevar.librepods.presentation.components.AboutCard
import me.kavishdevar.librepods.presentation.components.AudioSettings
import me.kavishdevar.librepods.presentation.components.BatteryView
import me.kavishdevar.librepods.presentation.components.CallControlSettings
import me.kavishdevar.librepods.presentation.components.ConnectionSettings
import me.kavishdevar.librepods.presentation.components.HearingHealthSettings
import me.kavishdevar.librepods.presentation.components.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.NoiseControlSettings
import me.kavishdevar.librepods.presentation.components.PressAndHoldSettings
import me.kavishdevar.librepods.presentation.components.SleepTimerSettings
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledToggle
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

    LaunchedEffect(viewModel, viewModel.isReady) {
        if (viewModel.isReady) viewModel.loadCurrentStatus()
    }

    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material
    val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (m3eEnabled) 0.dp else 84.dp
    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp

    Box(Modifier.settingsSurface()) {
        AirPodsSettingsScreen(state, topPadding, bottomPadding, viewModel, navigate, navigateToPurchase)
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
    navigateToPurchase: () -> Unit
) {
    val context = LocalContext.current
    val sharedPreferences = context.getSharedPreferences("settings", MODE_PRIVATE)
    var deviceName by remember { mutableStateOf(sharedPreferences.getString("name", state.deviceName).toString()) }
    DisposableEffect(sharedPreferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "name") deviceName = sharedPreferences.getString("name", "AirPods Pro").toString()
        }
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    if (state.isLocallyConnected) {
        val capabilities = state.capabilities

        LazyColumn(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 16.dp)
        ) {
            item(key = "top_padding") { Spacer(modifier = Modifier.height(topPadding)) }
            item(key = "play_update_banner") {
                PremiumExpiryBanner(state.timeUntilFOSSPremiumExpiry)
            }

            item(key = "battery") {
                BatteryView(
                    batteryList = state.battery,
                    budsRes = state.instance?.model?.budsRes ?: R.drawable.airpods_pro_2_buds,
                    caseRes = state.instance?.model?.caseRes ?: R.drawable.airpods_pro_2_case
                )
            }
            settingsItem("name", spacing = 32.dp, spacerKey = "spacer_battery") {
                StyledListItem(
                    name = stringResource(R.string.name),
                    description = deviceName,
                    onClick = { navigate(Screen.Rename) },
                )
            }

            val hasHearingAidCapability =
                state.instance?.model?.capabilities?.contains(Capability.HEARING_AID) == true
            val hasPPECapability =
                state.instance?.model?.capabilities?.contains(Capability.PPE) == true

            if (hasHearingAidCapability || hasPPECapability) {
                if (hasPPECapability || state.vendorIdHook) {
                    gap("spacer_hearing_health", 24.dp)
                }
                item(key = "hearing_health") {
                    HearingHealthSettings(
                        hasPPECapability = hasPPECapability,
                        hasHearingAidCapability = hasHearingAidCapability,
                        vendorIdHook = state.vendorIdHook,
                        navigateToHearingProtection = { navigate(Screen.HearingProtection) },
                        navigateToHearingAid = { navigate(Screen.HearingAid) }
                    )
                }
            }

            settingsItem("noise_control", spacerKey = "spacer_noise", visible = Capability.LISTENING_MODE in capabilities) {
                NoiseControlSettings(
                    showOffListeningMode = state.offListeningMode,
                    supportedModes = me.kavishdevar.librepods.data.availableListeningModes(capabilities, state.offListeningMode),
                    noiseControlModeValue = state.controlStates[ControlCommandIdentifiers.LISTENING_MODE]?.firstOrNull()?.toInt() ?: 3,
                    onNoiseControlModeChanged = {
                        device?.setControlCommandInt(
                            ControlCommandIdentifiers.LISTENING_MODE, it
                        )
                    },
                )
            }

            settingsItem("press_hold", visible = Capability.STEM_CONFIG in capabilities) {
                PressAndHoldSettings(
                    leftAction = state.leftAction,
                    rightAction = state.rightAction,
                    navigateToLeftLongPress = { navigate(Screen.LongPress("Left")) },
                    navigateToRightLongPress = { navigate(Screen.LongPress("Right")) }
                )
            }

            settingsItem("call_control", spacerKey = "spacer_call") {
                val flipped = state.flippedCallControls()
                CallControlSettings(
                    flipped = flipped,
                    navigateToCallControlScreen = { navigate(Screen.CallControl(it)) }
                )
            }

            item(key = "upgrade_button") {
                PremiumPrompt(state.billingReady && !state.isPremium, navigateToPurchase, before = 28.dp, after = 8.dp)
            }

            settingsItem("audio") {
                val adaptiveVolume = ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
                val conversation = ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG
                AudioSettings(
                    adaptiveVolumeCapability = Capability.ADAPTIVE_VOLUME in capabilities,
                    conversationalAwarenessCapability = Capability.CONVERSATION_AWARENESS in capabilities,
                    loudSoundReductionCapability = Capability.LOUD_SOUND_REDUCTION in capabilities,
                    adaptiveAudioCapability = Capability.ADAPTIVE_AUDIO in capabilities,
                    customEqCapability = capabilities.contains(Capability.CUSTOM_EQ),
                    adaptiveVolumeChecked = state.controlStates[adaptiveVolume]?.firstOrNull()?.toInt() == 1,
                    onAdaptiveVolumeCheckedChange = { device?.setControlCommandBoolean(adaptiveVolume, it) },
                    conversationalAwarenessChecked = state.isPremium && state.controlStates[conversation]?.firstOrNull()?.toInt() == 1,
                    onConversationalAwarenessCheckedChange = { device?.setControlCommandBoolean(conversation, it) },
                    loudSoundReductionChecked = state.loudSoundReductionEnabled,
                    onLoudSoundReductionCheckedChange = { device?.setLoudSoundReduction(it) },
                    navigateToAdaptiveStrength = { navigate(Screen.AdaptiveStrength) },
                    navigateToEqualizer = { navigate(Screen.Equalizer) },
                    vendorIdHook = state.vendorIdHook,
                    isPremium = state.isPremium
                )
            }

            settingsItem("connection") {
                ConnectionSettings(
                    automaticEarDetectionEnabled = state.automaticEarDetectionEnabled,
                    onAutomaticEarDetectionChanged = { device?.setAutomaticEarDetectionEnabled(it) },
                    automaticConnectionEnabled = state.automaticConnectionEnabled,
                    onAutomaticConnectionChanged = { device?.setAutomaticConnectionEnabled(it) }
                )
            }

            fun link(key: String, label: Int, to: Screen, visible: Boolean = true,
                     description: @Composable () -> String? = { null }) {
                settingsItem(key, visible = visible) {
                    StyledListItem(name = stringResource(label), description = description(), onClick = { navigate(to) })
                }
            }

            link("camera_remote", R.string.camera_remote, Screen.CameraControl, visible = Capability.STEM_CONFIG in capabilities)
            link("live_translation", R.string.live_translation, Screen.LiveTranslation)
            link("live_listen", R.string.live_listen, Screen.LiveListen) { stringResource(R.string.live_listen_description) }
            link("microphone", R.string.microphone_mode, Screen.MicrophoneSettings) {
                val mode = state.controlStates[ControlCommandIdentifiers.MIC_MODE]?.firstOrNull()?.toInt() ?: 0
                stringResource(microphoneLabels.getOrNull(mode) ?: R.string.microphone_automatic)
            }

            settingsItem("sleep_detection", spacerKey = "spacer_sleep", visible = Capability.SLEEP_DETECTION in capabilities) {
                DeviceControlToggle(device, state, ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG, R.string.sleep_detection)
            }

            link("head_tracking", R.string.head_gestures, Screen.HeadTracking, visible = Capability.HEAD_GESTURES in capabilities) {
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

            settingsItem("sleep_timer", visible = Capability.LISTENING_MODE in capabilities) {
                SleepTimerSettings(
                    endAt = SleepTimerManager.endAt(context),
                    currentMode = state.controlStates[
                        ControlCommandIdentifiers.LISTENING_MODE
                    ]?.firstOrNull()?.toInt() ?: 1,
                    targetMode = SleepTimerManager.targetMode(context),
                    availableModes = me.kavishdevar.librepods.data.availableListeningModes(capabilities, state.offListeningMode),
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
                AboutCard(
                    modelName = state.modelName,
                    actualModel = state.actualModel,
                    serialNumbers = state.serialNumbers,
                    version = state.version3,
                    navigateToVersion = { navigate(Screen.VersionInfo) }
                )
            }

            settingsItem("disconnect_button", spacing = 28.dp, spacerKey = "spacer_disconnect") {
                StyledButton(
                    onClick = { device?.disconnect() },
                    backdrop = rememberLayerBackdrop(),
                    isInteractive = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(R.string.disconnect),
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
        DisconnectedSettings(state.connectionSuccessful, bottomPadding, sharedPreferences, device, navigate)
    }
}

@Composable
private fun DisconnectedSettings(
    hasSavedDevice: Boolean, bottomPadding: Dp, preferences: SharedPreferences,
    device: AirPodsViewModel?, navigate: (Screen) -> Unit
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    val backdrop = rememberLayerBackdrop()
    val reconnecting = remember { mutableStateOf(false) }
    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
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
                device?.activateDemoMode()
            }
        })
    }
    val longPress = if (material) Modifier.pointerInput(Unit) {
        detectTapGestures(onLongPress = { device?.activateDemoMode() })
    } else Modifier
    Box(
        modifier = Modifier.drawBackdrop(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReconnectIndicator(
    hasSavedDevice: Boolean, preferences: SharedPreferences, working: MutableState<Boolean>, reconnect: () -> Unit
) {
    var reconnecting by working
    val morphs = remember {
        val shapes = with(MaterialShapes) {
            listOf(Cookie9Sided, Clover4Leaf, SoftBurst, Sunny, Pentagon, Cookie4Sided, Oval).map { it.normalized() }
        }
        shapes.indices.map { i -> Morph(shapes[i], shapes[(i + 1) % shapes.size]) }
    }
    var index by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }
    val pressSpring = remember { spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow) }
    val outline = remember { CenteredMorphPath() }
    LaunchedEffect(reconnecting) {
        if (!reconnecting) {
            index = 0
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        while (reconnecting) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
            index = (index + 1) % morphs.size
        }
    }
    val colors = MaterialTheme.colorScheme
    val shapeColor by animateColorAsState(if (reconnecting) colors.tertiaryContainer else colors.secondaryContainer)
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
    Box(
        modifier = Modifier.size(240.dp).background(colors.surfaceBright, CircleShape)
            .clickable(interactionSource = null, indication = ripple(bounded = false, radius = 120.dp),
                enabled = !reconnecting, onClick = {})
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (!reconnecting) {
                            index = 1
                            reconnecting = true
                            reconnect()
                        }
                    },
                    onPress = {
                        if (!reconnecting) {
                            progress.animateTo(1f, pressSpring)
                            tryAwaitRelease()
                            progress.animateTo(0f, pressSpring)
                        }
                    }
                )
            }
            .drawWithContent {
                drawPath(outline.get(morphs[index], progress.value, size, 0.8f), shapeColor)
                drawContent()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (reconnecting) MaterialIcons.bluetooth_searching else MaterialIcons.headset_off,
            contentDescription = null, modifier = Modifier.size(84.dp),
            tint = if (reconnecting) colors.onPrimaryContainer else colors.onSecondaryContainer
        )
    }
    Spacer(Modifier.height(40.dp))
    Text(stringResource(if (reconnecting) R.string.reconnecting else R.string.tap_to_reconnect),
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
