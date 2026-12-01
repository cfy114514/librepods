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

package me.kavishdevar.librepods

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.data.AirPodsStatusUpdates
import me.kavishdevar.librepods.data.BroadcastUpdates
import me.kavishdevar.librepods.data.NoiseControlMode
import me.kavishdevar.librepods.presentation.components.VerticalVolumeSlider
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.services.AirPodsService
import me.kavishdevar.librepods.utils.MusicVolumeSession
import me.kavishdevar.librepods.utils.MusicVolumeState
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs
import kotlin.math.sign

class QuickSettingsDialogActivity : ComponentActivity() {

    private var airPodsService by mutableStateOf<AirPodsService?>(null)
    private var bindingAttempted = false
    private var bindingAccepted = false
    private var closed = false

    private val connection = airPodsConnection(
        accepts = { !closed && bindingAccepted },
        connected = { service ->
            airPodsService = service
            Log.d("QSActivity", "Service bound")
        },
        disconnected = {
            airPodsService = null
            // A lost service still has a binding that onDestroy must release.
            finish()
        },
        invalid = { finish() }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.setGravity(Gravity.BOTTOM)

        bindingAttempted = true
        try {
            bindingAccepted = bindService(Intent(this, AirPodsService::class.java), connection, BIND_AUTO_CREATE)
            if (!bindingAccepted) finish()
        } catch (error: Exception) {
            Log.w("QSActivity", "Unable to bind service", error)
            finish()
        }

        setContent {
            val prefs = remember { getSharedPreferences("settings", MODE_PRIVATE) }
            fun useMaterial() = prefs.all["m3e_enabled"] as? Boolean ?: true
            var material by remember { mutableStateOf(useMaterial()) }
            DisposableEffect(prefs) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || key == "m3e_enabled") material = useMaterial()
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                material = useMaterial()
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            LibrePodsTheme(m3eEnabled = material) {
                var expanded by remember { mutableStateOf(false) }
                DraggableDismissBox(onDismiss = ::finish, onScrimClick = { expanded = false }) {
                    NewControlCenterDialogContent(airPodsService, expanded) { expanded = it }
                }
            }
        }
    }

    override fun onDestroy() {
        closed = true
        bindingAccepted = false
        airPodsService = null
        if (bindingAttempted) {
            bindingAttempted = false
            // Context requires cleanup even after bindService returns false.
            runCatching { unbindService(connection) }
                .onFailure { Log.w("QSActivity", "Unable to release service binding", it) }
        }
        super.onDestroy()
    }

}

@Composable
private fun DraggableDismissBox(
    onDismiss: () -> Unit, onScrimClick: () -> Unit, content: @Composable () -> Unit
) {
    var target by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val position by animateFloatAsState(target, when {
        dragging -> snap()
        closing -> tween(350, easing = FastOutSlowInEasing)
        else -> spring(Spring.DampingRatioLowBouncy, Spring.StiffnessHigh)
    }, label = "Panel position")
    val currentDismiss by rememberUpdatedState(onDismiss)
    val collapse by rememberUpdatedState(onScrimClick)
    LaunchedEffect(closing) {
        if (closing) {
            delay(350)
            currentDismiss()
        }
    }
    val progress = (abs(position) / 1500f).coerceIn(0f, 1f)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f * (1f - progress)))
            .semantics {
                dismiss { currentDismiss(); true }
                onClick { collapse(); true }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { if (!closing) dragging = true },
                    onDragEnd = {
                        dragging = false
                        if (!closing) {
                            closing = abs(target) > 400f
                            target = if (closing) sign(target) * 1500f else 0f
                        }
                    },
                    onDragCancel = { dragging = false; if (!closing) target = 0f },
                    onVerticalDrag = { change, delta ->
                        if (!closing) { change.consume(); target += delta }
                    }
                )
            }
            .pointerInput(Unit) { detectTapGestures { collapse() } },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(Modifier.fillMaxWidth().graphicsLayer {
            translationY = position
            scaleX = 1f - 0.3f * progress
            scaleY = scaleX
            alpha = 1f - progress
        }, contentAlignment = Alignment.BottomCenter) { content() }
    }
}

@Composable
fun NewControlCenterDialogContent(
    service: AirPodsService?,
    isNoiseControlExpanded: Boolean,
    onNoiseControlExpandedChange: (Boolean) -> Unit
) {
    if (service == null) {
        Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.navigationBarsPadding().padding(16.dp)) {
            Text(stringResource(R.string.startup_settings_loading), modifier = Modifier.padding(16.dp))
        }
        return
    }
    val context = LocalContext.current
    val sharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var currentAncMode by remember { mutableStateOf(NoiseControlMode.TRANSPARENCY) }
    var isConvAwarenessEnabled by remember { mutableStateOf(false) }

    fun supportedModes() = service.supportedListeningModes().map { NoiseControlMode.entries[it - 1] }
    fun mode(value: Int) = NoiseControlMode.entries.getOrElse(value - 1) { NoiseControlMode.TRANSPARENCY }
    var availableModes by remember(service) { mutableStateOf(supportedModes()) }

    val applicationContext = context.applicationContext
    val volumeSession = remember(applicationContext) {
        val audioManager by lazy { applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
        MusicVolumeSession(
            read = { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) to audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) },
            write = { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) },
            onError = { Log.w("QSActivity", "Music volume service failed", it) }
        )
    }
    val volume by volumeSession.state.collectAsState()

    DisposableEffect(service) {
        val anc = AirPodsStatusUpdates.observeMode(context, { true }) { intent ->
            availableModes = supportedModes()
            currentAncMode = mode(intent.getIntExtra("data", NoiseControlMode.TRANSPARENCY.wireValue))
            Log.d("QSActivity", "ANC Receiver updated mode to: $currentAncMode (available: ${availableModes.joinToString()})")
        }
        val options = AirPodsStatusUpdates.observeModeOptions(sharedPreferences) { availableModes = supportedModes() }

        currentAncMode = mode(service.getANC())
        isConvAwarenessEnabled = sharedPreferences.getBoolean("conversational_awareness", true)
        Log.d("QSActivity", "Initial ANC: $currentAncMode, ConvAware: $isConvAwarenessEnabled")

        onDispose {
            options.close()
            anc.close()
        }
    }

    DisposableEffect(volumeSession, context) {
        val volumeUpdates = BroadcastUpdates(context, listOf("android.media.VOLUME_CHANGED_ACTION"), flags = null) {
            volumeSession.refresh()
        }.register()
        onDispose {
            volumeSession.close()
            volumeUpdates.close()
        }
    }

    val deviceName = remember { sharedPreferences.getString("name", "AirPods") ?: "AirPods" }

    QuickSettingsPanel(
        deviceName = deviceName, volume = volume,
        modes = availableModes, selected = currentAncMode, conversation = isConvAwarenessEnabled,
        expanded = isNoiseControlExpanded, expand = onNoiseControlExpandedChange,
        setVolume = { volumeSession.setVolume(it) }, retry = { volumeSession.refresh() },
        selectMode = { choice ->
            service.setListeningModeAsync(choice.wireValue)
            currentAncMode = choice
        },
        setConversation = { enabled ->
            service.enqueueInteractiveCommand(AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                byteArrayOf(if (enabled) 1 else 2))
            isConvAwarenessEnabled = enabled
        }
    )
}

@Composable
internal fun QuickSettingsPanel(
    deviceName: String, volume: MusicVolumeState, modes: List<NoiseControlMode>,
    selected: NoiseControlMode, conversation: Boolean, expanded: Boolean, expand: (Boolean) -> Unit,
    setVolume: (Int) -> Unit, retry: () -> Unit, selectMode: (NoiseControlMode) -> Unit,
    setConversation: (Boolean) -> Unit
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    BoxWithConstraints(Modifier.navigationBarsPadding().padding(16.dp).widthIn(max = 440.dp)) {
        val trackHeight = (maxHeight * 0.36f).coerceIn(1.dp, 280.dp)
        Surface(shape = RoundedCornerShape(if (material) 28.dp else 16.dp), tonalElevation = 4.dp) {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.airpods), contentDescription = "Device Icon", modifier = Modifier.size(40.dp))
                Text(deviceName, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (volume.ready) {
                    VerticalVolumeSlider(volume.volume, volume.maxVolume, trackHeight, setVolume)
                }
                if (!volume.ready || volume.failed) {
                    Text(stringResource(if (volume.failed) R.string.music_volume_error else R.string.music_volume_loading))
                }
                if (volume.failed) TextButton(onClick = retry) { Text(stringResource(R.string.startup_settings_retry)) }

                if (expanded) {
                    if (modes.isEmpty()) Text(stringResource(R.string.noise_control_unavailable))
                    Column(Modifier.fillMaxWidth().selectableGroup()) {
                        for (mode in modes) {
                            Row(
                                Modifier.fillMaxWidth().selectable(mode == selected, role = Role.RadioButton) { selectMode(mode) }
                                    .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(painterResource(mode.iconRes), contentDescription = null)
                                Text(stringResource(mode.labelRes), modifier = Modifier.weight(1f))
                                RadioButton(selected = mode == selected, onClick = null)
                            }
                        }
                    }
                    TextButton(onClick = { expand(false) }) { Text(stringResource(R.string.back)) }
                } else {
                    OutlinedButton(onClick = { expand(true) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(painterResource(selected.iconRes), contentDescription = stringResource(R.string.noise_control))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(selected.labelRes))
                    }
                    Row(
                        Modifier.fillMaxWidth().toggleable(conversation, role = Role.Switch, onValueChange = setConversation)
                            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.conversational_awareness), modifier = Modifier.weight(1f))
                        Switch(checked = conversation, onCheckedChange = null)
                    }
                }
            }
        }
    }
}
