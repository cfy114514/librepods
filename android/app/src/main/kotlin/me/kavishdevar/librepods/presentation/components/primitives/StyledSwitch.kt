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

package me.kavishdevar.librepods.presentation.components.primitives

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import me.kavishdevar.librepods.presentation.design.glassLens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.design.LocalDesign

@Composable
fun StyledSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    backgroundColor: Color,
    handleTap: Boolean = true,
) {
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val haptics = LocalHapticFeedback.current

    val differentiateWithoutColor = LocalAccessibilitySettings.current.differentiateWithoutColor

    val glassEnabled = LocalGlassEffects.current
    val design = LocalDesign.current

    val onColor =
        if (design.colorStyle == ColorStyle.Default) if (enabled) Color(0xFF34C759) else if (isDarkTheme) Color(0xFF5B5B5E) else Color(0xFFD1D1D6)
        else if (enabled) SwitchDefaults.colors().checkedTrackColor else SwitchDefaults.colors().disabledCheckedTrackColor
    val offColor =
        if (design.colorStyle == ColorStyle.Default) if (enabled) if (isDarkTheme) Color(0xFF5B5B5E) else Color(0xFFD1D1D6) else if (isDarkTheme) Color(0x805B5B5E) else Color(0xFFD1D1D6)
        else if (enabled) SwitchDefaults.colors().uncheckedTrackColor else SwitchDefaults.colors().disabledUncheckedTrackColor

    val thumbColor =
        if (design.colorStyle == ColorStyle.Default) if (enabled) Color(0xFFFFFFFF) else Color.DarkGray
        else if (enabled) if (checked) SwitchDefaults.colors().checkedThumbColor else SwitchDefaults.colors().uncheckedThumbColor
        else if (checked) SwitchDefaults.colors().disabledCheckedThumbColor else SwitchDefaults.colors().disabledUncheckedThumbColor

    val trackWidth = 64.dp
    val trackHeight = 28.dp
    val thumbHeight = 24.dp
    val thumbWidth = 39.dp

    val switchBackdrop = if (glassEnabled) rememberLayerBackdrop() else null
    val trackWidthPx = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val travel = with(density) { (trackWidth - thumbWidth - 4.dp).toPx() }.coerceAtLeast(1f)
    val position = if (checked) 1f else 0f
    val change by rememberUpdatedState(onCheckedChange)
    var drag by remember(checked, enabled, travel, direction) { mutableStateOf<Float?>(null) }
    val dragging = drag != null
    val progressAnimationSpec = spring(0.5f, 300f, 0.001f)
    val animatedFraction by animateFloatAsState(
        targetValue = drag ?: position,
        animationSpec = if (dragging) snap() else progressAnimationSpec
    )
    val progressAnimation = if (glassEnabled) remember { Animatable(0f) } else null
    val targetColor = if (checked) onColor else offColor
    val animatedTrackColor by animateColorAsState(targetColor)
    var previous by remember { mutableStateOf(checked) }
    LaunchedEffect(checked, dragging, progressAnimation) {
        if (dragging) {
            progressAnimation?.animateTo(1f, progressAnimationSpec)
        } else {
            if (previous != checked) {
                previous = checked
                haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                if (progressAnimation?.value == 0f) {
                    progressAnimation.animateTo(1f, tween(175, easing = FastOutSlowInEasing))
                }
            }
            progressAnimation?.animateTo(0f, tween(175, easing = FastOutSlowInEasing))
        }
    }

    // The entire settings row handles taps. Drags only preview the position until release.
    // The device can take several frames to confirm a change, so never write from move events.
    val tap = if (handleTap) Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange
    ) else Modifier
    Box(
        modifier = Modifier
            .width(trackWidth)
            .height(trackHeight)
            .then(tap)
            .pointerInput(enabled, checked, direction, travel) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { drag = position },
                    onDragCancel = { drag = null },
                    onDragEnd = {
                        val target = (drag ?: position) >= 0.5f
                        drag = null
                        if (target != checked) change(target)
                    },
                    onHorizontalDrag = { event, delta ->
                        event.consume()
                        val from = drag ?: position
                        val to = (from + direction * delta / travel).coerceIn(0f, 1f)
                        if ((from >= 0.5f) != (to >= 0.5f)) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        drag = to
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .then(if (switchBackdrop == null) Modifier else Modifier.layerBackdrop(switchBackdrop))
                .clip(RoundedCornerShape(trackHeight / 2))
                .background(animatedTrackColor)
                .width(trackWidth)
                .height(trackHeight)
                .onSizeChanged { trackWidthPx.floatValue = it.width.toFloat() }
        )
        if (differentiateWithoutColor) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .graphicsLayer {
                        translationX = if (checked) 0f else direction * (trackWidthPx.floatValue - with(density) { (trackWidth - thumbWidth + 4.dp).toPx() })
                    }
                    .width(trackWidth - thumbWidth)
                    .height(trackWidth)
            ) {
                // no matching symbols to use as icon
                if (checked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .width(2.dp)
                            .height(trackHeight / 3)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (design.colorStyle == ColorStyle.Default) Color.White
                                else if (enabled) contentColorFor(SwitchDefaults.colors().checkedTrackColor) else SwitchDefaults.colors().disabledCheckedTrackColor
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(trackHeight / 3)
                            .border(
                                width = 1.5.dp,
                                color =
                                    if (design.colorStyle == ColorStyle.Default) Color.Gray
                                    else if (enabled) contentColorFor(SwitchDefaults.colors().uncheckedTrackColor) else SwitchDefaults.colors().disabledUncheckedTrackColor,
                                shape = CircleShape
                            )
                    )
                }
            }
        }
        val thumbShape = RoundedCornerShape(thumbHeight / 2)
        val thumbSurface = if (switchBackdrop == null || progressAnimation == null) {
            // Skip offscreen layers, backdrop sampling and render effects on the opaque path.
            Modifier.background(thumbColor, thumbShape)
        } else {
            val radius = with(density) { 4.dp.toPx() }
            val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Decal) }
            val innerShadowLayer = rememberGraphicsLayer().apply {
                compositingStrategy = CompositingStrategy.Offscreen
                renderEffect = blur
            }
            Modifier.drawBackdrop(
                switchBackdrop, { thumbShape },
                highlight = { Highlight.Ambient.copy(alpha = progressAnimation.value.fastCoerceIn(0f, 1f)) },
                shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(0.05f)) },
                layerBlock = {
                    val scale = lerp(1f, 1.5f, progressAnimation.value)
                    scaleX = scale
                    scaleY = scale
                },
                onDrawBackdrop = { drawScope ->
                    drawRect(backgroundColor)
                    scale(0.7f) { drawScope() }
                },
                onDrawSurface = {
                    val progress = progressAnimation.value.fastCoerceIn(0f, 1f)
                    if (progress > 0f) {
                        val outline = thumbShape.createOutline(size, layoutDirection, this)
                        innerShadowLayer.alpha = progress
                        innerShadowLayer.record {
                            drawOutline(outline, Color.Black.copy(0.2f))
                            translate(0f, radius) {
                                drawOutline(outline, Color.Transparent, blendMode = BlendMode.Clear)
                            }
                        }
                        drawLayer(innerShadowLayer)
                    }
                    drawRect(thumbColor.copy(1f - progress))
                },
                effects = {
                    glassLens(
                        refractionHeight = 6.dp.toPx(),
                        refractionAmount = size.height / 2f,
                        depthEffect = true,
                        chromaticAberration = true
                    )
                }
            )
        }
        Box(
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .graphicsLayer {
                    translationX = animatedFraction * direction * travel
                }
                .then(thumbSurface)
                .width(thumbWidth)
                .height(thumbHeight)
        )
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun StyledSwitchPreview() {
    Box(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .width(100.dp)
            .height(150.dp),
        contentAlignment = Alignment.Center
    ) {
        val checked = remember { mutableStateOf(true) }
        StyledSwitch(
            checked = checked.value,
            onCheckedChange = {
                checked.value = it
            },
            enabled = true,
            backgroundColor = MaterialTheme.colorScheme.surfaceContainer
        )
//        LaunchedEffect(Unit) {
//            delay(1.seconds)
//            checked.value = false
//            delay(1.seconds)
//            checked.value = true
//        }
    }
}
