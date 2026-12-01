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
import android.media.AudioManager
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.components.AdaptiveRainbowBrush
import me.kavishdevar.librepods.presentation.components.ControlCenterNoiseControlSegmentedButton
import me.kavishdevar.librepods.presentation.components.getModeIconRes
import me.kavishdevar.librepods.presentation.components.getModeLabel
import me.kavishdevar.librepods.presentation.components.IconAreaSize
import me.kavishdevar.librepods.presentation.components.VerticalVolumeSlider
import me.kavishdevar.librepods.data.AirPodsStatusUpdates
import me.kavishdevar.librepods.data.BroadcastUpdates
import me.kavishdevar.librepods.data.NoiseControlMode
import me.kavishdevar.librepods.services.AirPodsService
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.utils.MusicVolumeSession
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs

class QuickSettingsDialogActivity : ComponentActivity() {

    private var airPodsService by mutableStateOf<AirPodsService?>(null)
    private var bindingAttempted = false
    private var bindingAccepted = false
    private var closed = false
    private var isNoiseControlExpandedState by mutableStateOf(false)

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
            LibrePodsTheme {
                DraggableDismissBox(
                    onDismiss = { finish() },
                    onlyCollapseWhenClicked = {
                        val wasExpanded = isNoiseControlExpandedState
                        isNoiseControlExpandedState = false
                        wasExpanded
                    }
                ) {
                    if (airPodsService != null) {
                        NewControlCenterDialogContent(
                            service = airPodsService,
                            isNoiseControlExpanded = isNoiseControlExpandedState,
                            onNoiseControlExpandedChange = { isNoiseControlExpandedState = it }
                        )
                    }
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
fun DraggableDismissBox(
    onDismiss: () -> Unit,
    onlyCollapseWhenClicked: () -> Boolean,
    content: @Composable () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()

    var dragOffset by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val dismissThreshold = 400f

    val animatedOffset = remember { Animatable(0f) }
    val animatedScale = remember { Animatable(1f) }
    val animatedAlpha = remember { Animatable(1f) }

    val backgroundAlpha by animateFloatAsState(
        targetValue = if (isDragging) {
            val dragProgress = (abs(dragOffset) / 800f).coerceIn(0f, 0.8f)
            1f - dragProgress
        } else 1f,
        label = "BackgroundFade"
    )

    LaunchedEffect(isDragging) {
        if (!isDragging && abs(dragOffset) < dismissThreshold) {
            val springSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessHigh,
                visibilityThreshold = 0.1f
            )
            launch { animatedOffset.animateTo(0f, springSpec) }
            launch { animatedScale.animateTo(1f, springSpec) }
            launch { animatedAlpha.animateTo(1f, tween(100)) }
            dragOffset = 0f
        }
    }

    LaunchedEffect(dragOffset, isDragging) {
        if (isDragging) {
            val dragProgress = (abs(dragOffset) / 1000f).coerceIn(0f, 0.5f)

            animatedOffset.snapTo(dragOffset)
            animatedScale.snapTo(1f - dragProgress * 0.3f)
            animatedAlpha.snapTo(1f - dragProgress * 0.7f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f * backgroundAlpha))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = {
                        isDragging = false
                        if (abs(dragOffset) > dismissThreshold) {
                            coroutineScope.launch {
                                val direction = if (dragOffset > 0) 1f else -1f

                                launch {
                                    animatedOffset.animateTo(
                                        direction * 1500f,
                                        tween(350, easing = FastOutSlowInEasing)
                                    )
                                }
                                launch { animatedScale.animateTo(0.7f, tween(350)) }
                                launch { animatedAlpha.animateTo(0f, tween(250)) }

                                kotlinx.coroutines.delay(350)
                                onDismiss()
                            }
                        }
                    },
                    onDragCancel = { isDragging = false },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dragOffset += dragAmount
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onlyCollapseWhenClicked()
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer(
                    translationY = animatedOffset.value,
                    scaleX = animatedScale.value,
                    scaleY = animatedScale.value,
                    alpha = animatedAlpha.value
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            content()
        }
    }
}

@Composable
fun NewControlCenterDialogContent(
    service: AirPodsService?,
    isNoiseControlExpanded: Boolean,
    onNoiseControlExpandedChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val sharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val textColor = Color.White

    var currentAncMode by remember { mutableStateOf(NoiseControlMode.TRANSPARENCY) }
    var isConvAwarenessEnabled by remember { mutableStateOf(false) }

    fun supportedModes() = service?.supportedListeningModes().orEmpty().map { NoiseControlMode.entries[it - 1] }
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
        val anc = AirPodsStatusUpdates.observeMode(context, { service != null }) { intent ->
            availableModes = supportedModes()
            currentAncMode = mode(intent.getIntExtra("data", NoiseControlMode.TRANSPARENCY.wireValue))
            Log.d("QSActivity", "ANC Receiver updated mode to: $currentAncMode (available: ${availableModes.joinToString()})")
        }
        val options = AirPodsStatusUpdates.observeModeOptions(sharedPreferences) { availableModes = supportedModes() }

        service?.let {
            currentAncMode = mode(it.getANC())
            isConvAwarenessEnabled = sharedPreferences.getBoolean("conversational_awareness", true)
            Log.d("QSActivity", "Initial ANC: $currentAncMode, ConvAware: $isConvAwarenessEnabled")
        }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 24.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        if (service != null) {
            Spacer(modifier = Modifier.weight(1f))

            Column(
                modifier = Modifier
                    .weight(2f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.airpods),
                    contentDescription = "Device Icon",
                    tint = textColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(48.dp)
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = deviceName,
                    color = textColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(32.dp))

                if (volume.ready) {
                    val fraction = volume.volume.toFloat() / volume.maxVolume
                    BoxWithConstraints(Modifier.weight(1f).width(145.dp), contentAlignment = Alignment.Center) {
                        VerticalVolumeSlider(
                            displayFraction = fraction,
                            maxVolume = volume.maxVolume,
                            onVolumeChange = { volumeSession.setVolume(it) },
                            initialFraction = fraction,
                            onDragStateChange = {},
                            baseSliderHeight = (maxHeight - 16.dp).coerceIn(1.dp, 400.dp),
                            baseCornerRadius = 48.dp,
                            stretchSensitivity = 0.3f,
                            compressionSensitivity = 0.3f,
                            cornerRadiusChangeFactor = -0.5f,
                            modifier = Modifier.width(145.dp).padding(vertical = 8.dp)
                        )
                    }
                } else {
                    Box(Modifier.weight(1f).width(145.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(if (volume.failed) R.string.music_volume_error else R.string.music_volume_loading), color = textColor)
                    }
                }
                if (volume.failed) {
                    if (volume.ready) Text(stringResource(R.string.music_volume_error), color = textColor)
                    Text(stringResource(R.string.startup_settings_retry), color = textColor,
                        modifier = Modifier.clickable { volumeSession.refresh() }.padding(12.dp))
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 72.dp)
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Crossfade(
                    targetState = isNoiseControlExpanded,
                    animationSpec = tween(durationMillis = 300),
                    label = "NoiseControlCrossfade"
                ) { expanded ->
                    if (expanded) {
                        ControlCenterNoiseControlSegmentedButton(
                            availableModes = availableModes,
                            selectedMode = currentAncMode,
                            onModeSelected = { newMode ->
                                service.setListeningModeAsync(newMode.ordinal + 1)
                                currentAncMode = newMode
                            },
                            modifier = Modifier.fillMaxWidth(0.8f)
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(0.85f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            val blue = SolidColor(Color(0xFF0A84FF))
                            val modeLabel = if (currentAncMode == NoiseControlMode.NOISE_CANCELLATION) "Noise Cancel" else getModeLabel(currentAncMode)
                            ControlCenterButton(
                                modifier = Modifier.weight(1f),
                                icon = getModeIconRes(currentAncMode),
                                label = modeLabel,
                                brush = if (currentAncMode == NoiseControlMode.ADAPTIVE) AdaptiveRainbowBrush else blue,
                                onClick = { onNoiseControlExpandedChange(true) }
                            )
                            Spacer(Modifier.width(24.dp))
                            ControlCenterButton(
                                modifier = Modifier.weight(1f),
                                icon = R.drawable.airpods,
                                label = "Conversational\nAwareness",
                                description = "Conversational Awareness",
                                brush = if (isConvAwarenessEnabled) blue else SolidColor(Color(0x593C3C3E)),
                                lineHeight = 14.sp
                            ) {
                                val newState = !isConvAwarenessEnabled
                                service.enqueueInteractiveCommand(
                                    AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                                    byteArrayOf(if (newState) 1 else 2)
                                )
                                isConvAwarenessEnabled = newState
                            }
                        }
                    }
                }
            }

        } else {
            Spacer(modifier = Modifier.weight(1f))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Loading...", color = textColor)
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ControlCenterButton(
    modifier: Modifier,
    icon: Int,
    label: String,
    brush: Brush,
    description: String = label,
    lineHeight: TextUnit = TextUnit.Unspecified,
    onClick: () -> Unit
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(
            modifier = Modifier.size(IconAreaSize).clip(CircleShape).background(brush)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(icon), description, Modifier.size(32.dp), tint = Color.White)
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, lineHeight = lineHeight)
    }
}
