package me.kavishdevar.librepods.presentation.overlays

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.OverlayBatteryStyle
import me.kavishdevar.librepods.data.app.resolve
import me.kavishdevar.librepods.presentation.components.apple.NoiseControlSettings
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons

@Composable
fun IslandContent(
    name: String,
    model: AirPodsModel,
    type: IslandType,
    batteryLevel: Int,
    reversed: Boolean,
    otherDeviceName: String?,

    islandSettings: IslandSettings,
    islandState: IslandState,

    openApp: () -> Unit = {},
    changeState: (IslandState) -> Unit = {},
    onClosed: () -> Unit = {},
    onTouch: (Boolean) -> Unit = {},
    sample: Boolean = false,
    maxHeightPx: Int = Int.MAX_VALUE,
    cutoutTopPx: Int = 0,

    supportsListening: Boolean = true,
    supportsAdaptive: Boolean = true,
    showOffListeningMode: Boolean,
    noiseControlModeValue: Int,
    onNoiseControlModeChanged: (Int) -> Unit,
    adaptiveStrength: Int = 0,
    onAdaptiveStrengthChanged: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val material = islandSettings.useMaterialStyle
    val accessibility = LocalAccessibilitySettings.current
    val outline = material && (accessibility.showBorders || accessibility.increaseContrast)
    val titleSize = islandSettings.titleSize
    val showControls = supportsListening && islandSettings.showListeningModeControl
    val minimum = remember(density, islandSettings, supportsListening) { density.islandMinimum(islandSettings, supportsListening) }
    val expandedHeight = islandSettings.expandedHeight.coerceAtLeast(minimum.expanded).coerceAtMost(maxHeightPx.toFloat())
    val compactHeight = islandSettings.compactHeight.coerceAtLeast(minimum.compact).coerceAtMost(maxHeightPx.toFloat())

    val frame = islandFrame(islandSettings, islandState, expandedHeight, compactHeight, sample, onClosed)
    val widthDp = with(density) { frame.width.coerceAtLeast(1f).toDp() }
    val heightDp = with(density) { frame.height.coerceAtLeast(1f).toDp() }
    val borderWidthDp = with(density) { frame.border.toDp() }.coerceAtLeast(if (outline) 1.dp else 0.dp)

    val expanded = islandState == IslandState.EXPANDED
    val horizontal = if (expanded) 10.dp else (widthDp * 0.09f).coerceIn(3.dp, 10.dp)
    val vertical = if (expanded) {
        if (material) 10.dp else 8.dp
    } else {
        (heightDp * 0.08f).coerceIn(1.dp, 4.dp)
    }
    val symbol = (widthDp * if (expanded) 0.16f else 0.38f).coerceIn(1.dp, 54.dp)

    // Give an enlarged device name priority over its decorative picture on
    // narrow screens. Decide from the target size so it won't flicker in motion.
    val showBadge = !expanded || !islandSettings.autoSizeExpanded || with(density) {
        val width = islandSettings.expandedWidth.toDp()
        val badge = if (material) 44.dp else (width * 0.16f).coerceAtMost(54.dp)
        val charge = if (islandSettings.expandedBatteryStyle == OverlayBatteryStyle.NONE) 0.dp else badge
        width >= badge + charge + 44.dp + titleSize.sp.toDp() * 6f
    }

    val backgroundColor = if (material) MaterialTheme.colorScheme.surfaceContainerHigh
        else if (islandState == IslandState.EXPANDED) islandSettings.expandedBackgroundColor.resolve()
        else islandSettings.compactBackgroundColor.resolve()
    val opaque = accessibility.reduceTransparency || accessibility.increaseContrast

    val backgroundColorWithAlpha = animateColorAsState(
        targetValue = when (islandState) {
            IslandState.EXPANDED -> backgroundColor.copy(alpha = if (opaque) 1f else islandSettings.expandedBackgroundAlpha)
            IslandState.COMPACT -> backgroundColor.copy(alpha = if (opaque) 1f else islandSettings.compactBackgroundAlpha)
            IslandState.CLOSE -> backgroundColor.copy(alpha = 0f)
        },
        animationSpec = tween(100)
    )

    val textColor = if (material) MaterialTheme.colorScheme.onSurface
        else if (backgroundColor.luminance() < 0.179f) Color.White else Color.Black
    val shape = RoundedCornerShape(if (material) 28.dp else with(density) { frame.radius.coerceAtLeast(0f).toDp() })

    val typeText = when (type) {
        IslandType.CONNECTED -> stringResource(R.string.island_connected_text)
        IslandType.TAKING_OVER -> stringResource(R.string.island_taking_over_text)
        IslandType.MOVED_TO_REMOTE -> stringResource(R.string.island_moved_to_remote_text)
        IslandType.MOVED_TO_OTHER_DEVICE -> {
            if (otherDeviceName.isNullOrEmpty()) {
                Log.w("IslandWindow", "Other device name is null or empty for MOVED_TO_OTHER_DEVICE type")
            }
            if (reversed) {
                stringResource(R.string.island_moved_to_other_device_reversed_text)
            } else {
                stringResource(R.string.island_moved_to_other_device_text, otherDeviceName ?: "")
            }
        }
    }

    // Automatic placement sits below the cutout. A manually positioned island
    // can cover it, so use only the extra space above the required content.
    val clearance = if (expanded) with(density) {
        val spare = (expandedHeight - minimum.expanded).coerceAtLeast(0f)
        (cutoutTopPx - islandSettings.offsetY).coerceIn(0f, spare).toDp()
    } else 0.dp

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = animateFloatAsState(if (pressed) 0.97f else 1f, label = "Island press")
    val tapOpens = if (expanded) islandSettings.expandedOpenAppOnTap else islandSettings.compactOpenAppOnTap
    val openLabel = stringResource(R.string.open_something, stringResource(R.string.app_name))
    val alternate = when {
        !expanded -> IslandState.EXPANDED
        islandSettings.keepCompactVisible -> IslandState.COMPACT
        else -> IslandState.CLOSE
    }
    val alternateLabel = stringResource(when (alternate) {
        IslandState.EXPANDED -> R.string.expand
        IslandState.COMPACT -> R.string.compact
        IslandState.CLOSE -> R.string.hide_island
    })
    val switch = { changeState(alternate) }
    val chargeLabel = if (batteryLevel in 0..100) "$batteryLevel%" else stringResource(R.string.widget_unknown)

    Box(
        modifier = Modifier
            .requiredSize(width = widthDp, height = heightDp)
            .padding(if (material) 4.dp else if (expanded) 2.dp else 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScale.value
                    scaleY = pressScale.value
                }
                .then(if (material) Modifier.shadow(2.dp, shape) else Modifier)
                .clip(shape)
                .background(backgroundColorWithAlpha.value, shape)
                .border(
                    width = borderWidthDp,
                    color = if (outline) MaterialTheme.colorScheme.outline else textColor.copy(if (borderWidthDp > 0.dp) 0.2f else 0f),
                    shape = shape
                )
                .islandGestures(islandState, islandSettings.keepCompactVisible, onTouch, changeState)
                .padding(start = horizontal, top = vertical + clearance, end = horizontal, bottom = vertical),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .combinedClickable(
                        enabled = islandState != IslandState.CLOSE && !sample,
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = if (tapOpens) openLabel else alternateLabel,
                        onLongClickLabel = if (tapOpens) alternateLabel else openLabel,
                        onClick = if (tapOpens) openApp else switch,
                        onLongClick = if (tapOpens) switch else openApp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (!expanded && islandSettings.compactBatteryStyle == OverlayBatteryStyle.NONE)
                    Arrangement.Center else Arrangement.SpaceBetween
            ) {
                val spec = AirPodsSpecs.getSpec(model)
                val currentBatteryStyle = if (islandState == IslandState.EXPANDED)
                    islandSettings.expandedBatteryStyle else islandSettings.compactBatteryStyle
                if (material) {
                    MaterialIslandSummary(
                        name, typeText, spec.genericIconName.takeUnless { model == AirPodsModel.UNKNOWN },
                        expanded = islandState == IslandState.EXPANDED, titleSize = titleSize,
                        level = batteryLevel, batteryStyle = currentBatteryStyle, showBadge = showBadge
                    )
                    return@Row
                }
                val useMonochrome = when (islandState) {
                    IslandState.EXPANDED -> islandSettings.expandedUseMonochrome
                    IslandState.COMPACT -> islandSettings.compactUseMonochrome
                    IslandState.CLOSE -> islandSettings.compactUseMonochrome
                }
                if (showBadge) AnimatedContent(
                    targetState = useMonochrome,
                    modifier = Modifier.clearAndSetSemantics { if (!expanded) contentDescription = name },
                ) {
                    if (it || model == AirPodsModel.UNKNOWN) {
                        val icons = LocalIcons.current
                        Icon(
                            imageVector = if (model == AirPodsModel.UNKNOWN) icons.Headphones
                                else icons.fromName(spec.genericIconName) ?: icons.Headphones,
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.heightIn(max = symbol).fillMaxHeight()
                        )
                    } else {
                        Image(
                            bitmap = ImageBitmap.imageResource(spec.primaryImageRes),
                            contentDescription = null,
                            modifier = Modifier
                                .heightIn(max = symbol)
                                .fillMaxHeight()
                                .aspectRatio(1f, matchHeightConstraintsFirst = true)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = islandState == IslandState.EXPANDED,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    Column {
                        AnimatedVisibility(visible = titleSize > 15) {
                            Text(
                                text = typeText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = (titleSize * 0.65f).sp,
                                lineHeight = (titleSize * 0.85f).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                                color = textColor.copy(if (accessibility.increaseContrast) 1f else 0.75f),
                            )
                        }

                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleLarge,
                            fontSize = titleSize.sp,
                            lineHeight = (titleSize * 1.25f).sp,
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val showRing = currentBatteryStyle == OverlayBatteryStyle.CIRCLE || currentBatteryStyle == OverlayBatteryStyle.CIRCLE_TEXT
                val showText = currentBatteryStyle == OverlayBatteryStyle.TEXT || currentBatteryStyle == OverlayBatteryStyle.CIRCLE_TEXT

                if (showRing || showText) BoxWithConstraints(
                    modifier = Modifier
                        .clearAndSetSemantics { contentDescription = chargeLabel }
                        .heightIn(max = symbol)
                        .fillMaxHeight()
                        .aspectRatio(1f, matchHeightConstraintsFirst = true),
                    contentAlignment = Alignment.Center
                ) {
                    val isDarkTheme = backgroundColor.luminance() < 0.5f
                    val batteryColor =
                        if (batteryLevel > 25) if (isDarkTheme) Color(0xFF2ED158) else Color(0xFF35C759)
                        else if (isDarkTheme) Color(0xFFFC4244) else Color(0xFFfe373C)

                    this@Row.AnimatedVisibility(
                        visible = showRing,
                        enter = fadeIn(animationSpec = tween(180, delayMillis = 80)),
                        exit = fadeOut(animationSpec = tween(100)),
                    ) {
                        val strokeWidthPx = with(LocalDensity.current) { (maxHeight / 10f).toPx() }

                        val progress = batteryLevel.coerceIn(0, 100) / 100f

                        Canvas(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val startAngle = -90f
                            val stroke = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)

                            drawArc(
                                color = batteryColor.copy(0.2f),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke
                            )

                            drawArc(
                                color = batteryColor,
                                startAngle = startAngle,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                style = stroke
                            )
                        }
                    }
                    this@Row.AnimatedVisibility(
                        visible = showText,
                        enter = fadeIn(animationSpec = tween(180, delayMillis = 80)),
                        exit = fadeOut(animationSpec = tween(100)),
                    ) {
                        val fontSize = with(LocalDensity.current) {
                            (maxHeight / 2.5f).toSp()
                        }
                        Text(
                            text = batteryLevel.toString(),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = fontSize,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = batteryColor,
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showControls && islandState == IslandState.EXPANDED,
                enter = fadeIn(animationSpec = tween(180, delayMillis = 80)),
                exit = fadeOut(animationSpec = tween(100)),
                modifier = Modifier
                    .heightIn(max = 64.dp)
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LibrePodsTheme(
                    design = LocalDesign.current,
                    darkTheme = backgroundColor.luminance() < 0.5f
                ){
                    NoiseControlSettings(
                        modifier = Modifier.fillMaxHeight(),
                        supportsAdaptive = supportsAdaptive,
                        showOffListeningMode = showOffListeningMode,
                        noiseControlModeValue = noiseControlModeValue,
                        onNoiseControlModeChanged = onNoiseControlModeChanged,
                        adaptiveStrength = adaptiveStrength,
                        onAdaptiveStrengthChanged = onAdaptiveStrengthChanged,
                        showLabels = false
                    )
                }
            }
        }
    }
}

@Preview
@Composable
fun IslandContentPreview(){
    IslandContent(
        name = "AirPods Pro 3",
        model = AirPodsModel.AIRPODS_PRO_3,
        type = IslandType.CONNECTED,
        batteryLevel = 75,
        reversed = false,
        otherDeviceName = null,

        islandState = IslandState.EXPANDED,
        islandSettings = IslandSettings(),

        openApp = {},
        changeState = {},
        onClosed = {},

        showOffListeningMode = false,
        noiseControlModeValue = 0,
        onNoiseControlModeChanged = {},
        adaptiveStrength = 0,
        onAdaptiveStrengthChanged = {}
    )
}
