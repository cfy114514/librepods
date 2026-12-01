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

package me.kavishdevar.librepods.presentation.components

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.theme.appleColors
import kotlin.math.abs

@Composable
fun StyledSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val isDarkTheme = isSystemInDarkTheme()
    val haptics = LocalHapticFeedback.current

    val trackColor = when {
        enabled && checked -> Color(0xFF34C759)
        !isDarkTheme -> Color(0xFFD1D1D6)
        !enabled && !checked -> Color(0x805B5B5E)
        else -> Color(0xFF5B5B5E)
    }
    val background = appleSwitchBackground(isDarkTheme)

    val trackWidth = 64.dp
    val trackHeight = 28.dp
    val thumbHeight = 24.dp
    val thumbWidth = 39.dp

    val backdrop = rememberLayerBackdrop()
    val switchBackdrop = rememberLayerBackdrop()
    val animatedFraction = remember { Animatable(if (checked) 1f else 0f) }
    val trackWidthPx = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val progressAnimationSpec = spring(0.5f, 300f, 0.001f)
    val progressAnimation = remember { Animatable(0f) }
    val innerShadowLayer = rememberInnerShadowLayer()
    val animatedTrackColor by animateColorAsState(trackColor)
    val totalDrag = remember { mutableFloatStateOf(0f) }
    val tapThreshold = 10f
    val isFirstComposition = remember { mutableStateOf(true) }
    LaunchedEffect(checked) {
        if (!isFirstComposition.value) {
            haptics.toggleChanged(checked)
            coroutineScope {
                launch {
                    animatedFraction.animateTo(if (checked) 1f else 0f, progressAnimationSpec)
                }
                if (progressAnimation.value > 0f) return@coroutineScope
                launch {
                    val pulse = tween<Float>(175, easing = FastOutSlowInEasing)
                    progressAnimation.animateTo(1f, pulse)
                    progressAnimation.animateTo(0f, pulse)
                }
            }
        }
        isFirstComposition.value = false
    }

    val drag = if (enabled) Modifier.draggable(
        rememberDraggableState { delta ->
            val width = trackWidthPx.floatValue
            if (width <= 0f) return@rememberDraggableState
            val from = animatedFraction.value
            val to = (from + delta / width).fastCoerceIn(-0.3f, 1.3f)
            scope.launch { animatedFraction.snapTo(to) }
            totalDrag.floatValue += abs(delta)
            val next = to >= 0.5f
            if (next != checked) onCheckedChange(next)
            if ((from < 0.5f && next) || (from >= 0.5f && to < 0.5f)) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        },
        Orientation.Horizontal,
        startDragImmediately = true,
        onDragStarted = {
            totalDrag.floatValue = 0f
            scope.launch { progressAnimation.animateTo(1f, progressAnimationSpec) }
        },
        onDragStopped = {
            scope.launch {
                val next = if (totalDrag.floatValue < tapThreshold) !checked else animatedFraction.value >= 0.5f
                onCheckedChange(next)
                coroutineScope {
                    launch { progressAnimation.animateTo(0f, progressAnimationSpec) }
                    launch { animatedFraction.animateTo(if (next) 1f else 0f, progressAnimationSpec) }
                }
            }
        }
    ) else Modifier

    val trackSize = Modifier.width(trackWidth).height(trackHeight)
    val thumbShape = RoundedCornerShape(thumbHeight / 2)
    Box(trackSize, contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.layerBackdrop(switchBackdrop).clip(RoundedCornerShape(trackHeight / 2))
                .background(animatedTrackColor).then(trackSize)
                .onSizeChanged { trackWidthPx.floatValue = it.width.toFloat() }
        )
        Box(
            Modifier.padding(horizontal = 2.dp)
                .graphicsLayer {
                    translationX = animatedFraction.value * (trackWidthPx.floatValue - with(density) { thumbWidth.toPx() + 4.dp.toPx() })
                }
                .then(drag)
                .drawBackdrop(
                    rememberCombinedBackdrop(backdrop, switchBackdrop),
                    { thumbShape },
                    highlight = { Highlight.Ambient.copy(alpha = progressAnimation.value) },
                    shadow = { thumbShadow },
                    layerBlock = {
                        val scale = lerp(1f, 1.5f, progressAnimation.value)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawBackdrop = { drawScope ->
                        drawRect(background)
                        scale(0.7f) {
                            drawScope()
                        }
                    },
                    onDrawSurface = {
                        val progress = progressAnimation.value.fastCoerceIn(0f, 1f)

                        val outline = thumbShape.createOutline(size, layoutDirection, this)
                        drawInnerShadow(innerShadowLayer, outline, progress)

                        drawRect(Color.White.copy(1f - progress))
                    },
                    effects = {
                        buttonLens()
                    }
                )
                .width(thumbWidth)
                .height(thumbHeight)
        )
    }
}

private fun appleSwitchBackground(dark: Boolean) =
    if (dark) appleColors(dark).surface else appleColors(dark).surfaceContainer

@Preview(uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun StyledSwitchPreview() {
    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = appleSwitchBackground(isDarkTheme)
    Box(
        modifier = Modifier
            .background(backgroundColor)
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
        )
//        LaunchedEffect(Unit) {
//            delay(1000)
//            checked.value = false
//            delay(1000)
//            checked.value = true
//        }
    }
}
