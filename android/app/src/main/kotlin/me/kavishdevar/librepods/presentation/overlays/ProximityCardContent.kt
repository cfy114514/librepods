package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.data.app.resolve
import me.kavishdevar.librepods.presentation.components.apple.BatteryView
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import kotlin.math.roundToInt

@Composable
fun ProximityCardContent(
    name: String,
    batteries: Set<Battery>,
    settings: ProximityCardSettings,
    cardState: ProximityCardState,
    onConnect: () -> Unit,
    onClosed: () -> Unit,
    spec: AirPodsSpec,
    modifier: Modifier = Modifier,
    airPodsConnected: Boolean = false
) {
    val visibilityState = remember {
        MutableTransitionState(false)
    }

    LaunchedEffect(cardState) {
        visibilityState.targetState = cardState == ProximityCardState.VISIBLE
    }

    LaunchedEffect(cardState, visibilityState.isIdle, visibilityState.currentState) {
        if (cardState == ProximityCardState.CLOSED && visibilityState.isIdle && !visibilityState.currentState) {
            onClosed()
        }
    }

    val coroutineScope = rememberCoroutineScope()
    val offsetY = remember { Animatable(0f) }

    val material = settings.useMaterialStyle
    val accessibility = LocalAccessibilitySettings.current
    val baseColor = if (material) MaterialTheme.colorScheme.surfaceContainerHigh else settings.backgroundColor.resolve()
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast
    val backgroundColor = baseColor.copy(alpha = if (opaque) 1f else settings.backgroundAlpha)
    val darkTheme = baseColor.luminance() < 0.5f
    // Pick the higher-contrast foreground for custom colors as well as themed cards.
    val textColor = if (baseColor.luminance() < 0.179f) Color.White else Color.Black

    val draggableState = rememberDraggableState { delta ->
        coroutineScope.launch {
            val newOffset = (offsetY.value + delta).coerceAtLeast(0f)
            offsetY.snapTo(newOffset)
        }
    }

    val density = LocalDensity.current

    val widthDp = with(density) { settings.width.toDp() }
    val heightDp = with(density) { settings.height.toDp() }
    val showConnect = settings.showConnectButton && !airPodsConnected
    val materialHeight = (heightDp - 32.dp - if (showConnect) 0.dp else 62.dp).coerceAtLeast(0.dp)
    val borderRadiusDp = with(density) { settings.borderRadius.toDp() }

    val shape = RoundedCornerShape(if (material) 28.dp else borderRadiusDp)
    val outline = material && (accessibility.showBorders || accessibility.increaseContrast)

    Box(
        modifier = (if (material) modifier.fillMaxWidth() else modifier.fillMaxSize()).padding(16.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visibleState = visibilityState,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(durationMillis = if (material) 200 else 300)
            ),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(durationMillis = if (material) 150 else 250)
            )
        ) {
            Surface(
                modifier = Modifier
                    .width(widthDp)
                    // In Material mode the configured height is a minimum. Let large text grow.
                    .then(if (material) Modifier.heightIn(min = materialHeight) else Modifier.height(heightDp))
                    .offset { IntOffset(0, offsetY.value.roundToInt()) }
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = draggableState,
                        onDragStopped = { velocity ->
                            coroutineScope.launch {
                                if (offsetY.value > 120f || velocity > 1000f) {
                                    offsetY.animateTo(600f, tween(150))
                                    onClosed()
                                } else {
                                    offsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessLow
                                        )
                                    )
                                }
                            }
                        }
                    )
                    .clip(shape)
                    .background(backgroundColor)
                    .then(
                        if (outline) {
                            Modifier.border(settings.borderWidth.coerceAtLeast(1f).dp, MaterialTheme.colorScheme.outline, shape)
                        } else if (settings.borderWidth > 0f) {
                            Modifier.border(settings.borderWidth.dp, textColor.copy(0.2f), shape)
                        } else {
                            Modifier
                        }
                    ),
                color = backgroundColor,
                shadowElevation = if (material) 3.dp else 0.dp,
                shape = shape
            ) {
                if (material) {
                    MaterialProximitySummary(
                        name, spec, batteries, airPodsConnected,
                        showClose = settings.showCloseButton, onClose = onClosed,
                        showConnect = showConnect, onConnect = onConnect
                    )
                    return@Surface
                }
                AppleProximitySummary(
                    name, spec, batteries, textColor, darkTheme, showConnect, onConnect,
                    showVideo = settings.useVideo, showClose = settings.showCloseButton,
                    onClose = {
                        coroutineScope.launch {
                            offsetY.animateTo(settings.height, tween(150))
                            onClosed()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AppleProximitySummary(
    name: String,
    spec: AirPodsSpec,
    batteries: Set<Battery>,
    textColor: Color,
    darkTheme: Boolean,
    showConnect: Boolean,
    onConnect: () -> Unit,
    showVideo: Boolean,
    showClose: Boolean,
    onClose: () -> Unit
) {
    val scroll = rememberScrollState()
    val videoResId = spec.videoResId
    var videoUnavailable by remember(name, videoResId, darkTheme, showVideo) { mutableStateOf(false) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 300.dp || maxWidth < 270.dp
        val gap = if (compact) 4.dp else 12.dp
        val inset = if (compact) 8.dp else 16.dp
        val button = with(density) { (MaterialTheme.typography.bodyMedium.lineHeight.toDp() + 16.dp).coerceAtLeast(48.dp) }
        val footer = if (showConnect) button + gap else 0.dp
        val label = with(density) { MaterialTheme.typography.labelMedium.lineHeight.toDp() }
        // Reserve the header, the ring and its caption before sizing the decorative image.
        val reserved = inset * 2 + 48.dp + gap + 12.dp + 44.dp + label + footer
        val artwork = (maxHeight - reserved).coerceIn(40.dp, 214.dp)
        val centerTitle = !showClose || maxWidth > with(density) { 128.dp + 152.sp.toDp() }
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0)
                .heightIn(min = maxHeight).padding(horizontal = 16.dp, vertical = inset),
            verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = name,
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, color = textColor,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = if (centerTitle) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth().padding(
                        start = if (showClose && centerTitle) 48.dp else 0.dp,
                        end = if (showClose) 48.dp else 0.dp
                    )
                )
                if (showClose) {
                    IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterEnd).size(48.dp)) {
                        Icon(
                            LocalIcons.current.Close, stringResource(R.string.hide_prox_card), tint = textColor,
                            modifier = Modifier.size(30.dp).background(textColor.copy(alpha = 0.12f), CircleShape)
                                .padding(7.dp)
                        )
                    }
                }
            }
            if (showVideo && videoResId != null && !videoUnavailable && LocalView.current.isHardwareAccelerated) {
                BatteryView(batteries, spec, textColor, artwork) {
                    ProximityVideo(videoResId, darkTheme) { videoUnavailable = true }
                }
            } else {
                BatteryView(batteries, spec, textColor, artwork)
            }
            if (showConnect) {
                StyledButton(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth().height(button),
                    materialButtonStyle = MaterialButtonStyle.Outlined
                ) {
                    Text(stringResource(R.string.connect), style = MaterialTheme.typography.bodyMedium, color = textColor)
                }
            }
        }
    }
}
