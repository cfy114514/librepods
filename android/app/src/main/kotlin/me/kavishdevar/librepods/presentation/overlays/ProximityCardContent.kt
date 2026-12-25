package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.ui.platform.LocalView
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.data.app.OverlayBackgroundColor
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.data.app.resolve
import me.kavishdevar.librepods.presentation.utils.BatteryDisplay
import me.kavishdevar.librepods.presentation.components.apple.BatteryIndicator
import me.kavishdevar.librepods.presentation.components.apple.BatteryView
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import kotlin.math.roundToInt
import me.kavishdevar.librepods.core.R as coreR

@Composable
fun ProximityCardContent(
    name: String,
    batteries: Set<Battery>,
    settings: ProximityCardSettings,

    @DrawableRes primaryImageRes: Int = coreR.drawable.img_airpods_pro_3_buds,
    @DrawableRes caseImageRes: Int? = null,
    @RawRes videoResId: Int = coreR.raw.airpods_pro_2_prox_loop,

    cardState: ProximityCardState,
    onConnect: () -> Unit,
    onClosed: () -> Unit,
    airPodsConnected: Boolean = false,
    iconName: String? = null,
    modifier: Modifier = Modifier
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
    val backgroundColor = if (material) MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (accessibility.reduceTransparency || accessibility.increaseContrast) 1f else settings.backgroundAlpha
    ) else settings.backgroundColor.resolve().copy(alpha = settings.backgroundAlpha)

    val darkTheme = backgroundColor.luminance() < 0.5f
    val textColor = if (settings.backgroundColor is OverlayBackgroundColor.Default) if (darkTheme) Color.White else Color.Black else contentColorFor(backgroundColor)

    var videoUnavailable by remember(name, videoResId, darkTheme, settings.useVideo) { mutableStateOf(false) }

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
                        name, iconName, batteries, airPodsConnected,
                        showClose = settings.showCloseButton, onClose = onClosed,
                        showConnect = showConnect, onConnect = onConnect
                    )
                    return@Surface
                }
                if (settings.showCloseButton){
                    Box(Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = LocalIcons.current.Close,
                            contentDescription = stringResource(R.string.hide_prox_card),
                            tint = textColor,
                            modifier = Modifier
                                .clickable(
                                    onClick = {
                                        coroutineScope.launch {
                                            offsetY.animateTo(600f, tween(150))
                                            onClosed()
                                        }
                                    }
                                )
                                .align(Alignment.TopEnd)
                                .offset(x = (-24).dp, y = 24.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(textColor.copy(alpha = 0.2f))
                                .padding(10.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
                        color = textColor,
                        maxLines = 2,
                        softWrap = true,
                        modifier = Modifier.padding(horizontal = 32.dp),
                        textAlign = TextAlign.Center
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (settings.useVideo && !videoUnavailable && LocalView.current.isHardwareAccelerated) {
                            VideoBatteryLayout(
                                batteryList = batteries,
                                videoResId = videoResId,
                                surfaceColor = backgroundColor,
                                darkTheme = darkTheme,
                                onUnavailable = { videoUnavailable = true }
                            )
                        } else {
                            BatteryView(
                                batteryList = batteries,
                                primaryImageRes = primaryImageRes,
                                caseImageRes = caseImageRes,
                                surfaceColor = backgroundColor
                            )
                        }
                    }

                    AnimatedVisibility(showConnect) {
                        StyledButton(
                            onClick = onConnect,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            materialButtonStyle = MaterialButtonStyle.Outlined
                        ) {
                            Text(
                                text = stringResource(R.string.connect),
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoBatteryLayout(
    batteryList: Set<Battery>,
    @RawRes videoResId: Int,
    surfaceColor: Color,
    darkTheme: Boolean,
    onUnavailable: () -> Unit
) {
    val readings = BatteryDisplay(batteryList)
    val headsetBattery = readings.headset

    Column(
        modifier = Modifier
            .widthIn(max = 350.dp)
            .fillMaxWidth()
            .fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            ProximityVideo(videoResId, darkTheme, onUnavailable)
        }

        if (headsetBattery != null) {
            BatteryIndicator(
                battery = headsetBattery,
                surfaceColor = surfaceColor,
                showIcon = false
            )
        } else {
            val left = readings.left
            val right = readings.right
            val case = readings.case

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (readings.pair != null) {
                        BatteryIndicator(
                            battery = readings.pair,
                            surfaceColor = surfaceColor,
                            showIcon = false
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (left != null) {
                                BatteryIndicator(
                                    battery = left,
                                    surfaceColor = surfaceColor
                                )
                            }

                            if (left != null && right != null) {
                                Spacer(modifier = Modifier.width(16.dp))
                            }

                            if (right != null) {
                                BatteryIndicator(
                                    battery = right,
                                    surfaceColor = surfaceColor
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (case != null) {
                        BatteryIndicator(
                            battery = case,
                            surfaceColor = surfaceColor,
                            showIcon = readings.pair == null
                        )
                    }
                }
            }
        }
    }
}
