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

import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.design.glassHighlight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import me.kavishdevar.librepods.presentation.design.glassLens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.utils.inspectDragGestures
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

enum class MaterialButtonStyle {
    Tonal,
    Normal,
    Outlined,
    Filled
}

@Composable
fun StyledButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    backdrop: Backdrop = rememberLayerBackdrop(),
    isInteractive: Boolean = true,
    tint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    maxScale: Float = 0.1f,
    enabled: Boolean = true,
    materialButtonStyle: MaterialButtonStyle = MaterialButtonStyle.Tonal, // picking tonal because most usages assume a transparent/gray background, tonal will give a slightly less vibrant background
    content: @Composable RowScope.() -> Unit,
) {
    val glassEnabled = LocalGlassEffects.current
    val design = LocalDesign.current

    when (design.system) {
        DesignSystem.Material -> {
            val click = materialClick(onClick, enabled)
            when (materialButtonStyle) {
                MaterialButtonStyle.Filled -> {
                    Button(
                        modifier = modifier.heightIn(min = 48.dp),
                        onClick = click,
                        content = content,
                        enabled = enabled,
                    )
                }
                MaterialButtonStyle.Tonal -> {
                    FilledTonalButton(
                        modifier = modifier.heightIn(min = 48.dp),
                        onClick = click,
                        content = content,
                        enabled = enabled,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = surfaceColor)
                    )
                }

                MaterialButtonStyle.Outlined -> {
                    OutlinedButton(
                        modifier = modifier.heightIn(min = 48.dp),
                        onClick = click,
                        content = content,
                        enabled = enabled,
                    )
                }

                MaterialButtonStyle.Normal -> {
                    TextButton(
                        modifier = modifier.heightIn(min = 48.dp),
                        onClick = click,
                        content = content,
                        enabled = enabled,
                    )
                }
            }
        }
        DesignSystem.Apple -> {
            val defaultButtonColor = MaterialTheme.colorScheme.surfaceContainerHigh
            val isInteractive = enabled && isInteractive
            val scope = rememberCoroutineScope()
            val haptics = LocalHapticFeedback.current
            val progressAnimation = remember { Animatable(0f) }
            var pressStartPosition by remember { mutableStateOf(Offset.Zero) }
            val offsetAnimation = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
            val pressSource = remember { MutableInteractionSource() }
            val isPressed by pressSource.collectIsPressedAsState()

            Row(
                modifier
                    .then(
                        if (!isInteractive) {
                            Modifier.drawBackdrop(
                                backdrop = backdrop,
                                shape = { RoundedCornerShape(28f.dp) },
                                effects = {
                                    blur(16f.dp.toPx())
                                },
                                layerBlock = null,
                                onDrawSurface = {
                                    if (tint.isSpecified) {
                                        drawRect(tint, blendMode = BlendMode.Hue)
                                        drawRect(tint.copy(alpha = 0.75f))
                                    } else {
                                        drawRect(Color.White.copy(0.1f))
                                    }
                                    if (surfaceColor.isSpecified && enabled) {
                                        val color = if (isPressed) {
                                            Color(
                                                red = surfaceColor.red * 0.5f,
                                                green = surfaceColor.green * 0.5f,
                                                blue = surfaceColor.blue * 0.5f,
                                                alpha = surfaceColor.alpha
                                            )
                                        } else {
                                            surfaceColor
                                        }
                                        drawRect(color)
                                    } else {
                                        if (isPressed && enabled) {
                                            drawRect(Color.Black.copy(alpha = 0.4f))
                                            drawRect(Color.White.copy(alpha = 0.2f))
                                        } else {

                                            drawRect(defaultButtonColor)
                                        }
                                    }
                                },
                                onDrawFront = null,
                                highlight = { glassHighlight(glassEnabled, Highlight.Ambient).copy(alpha = 0f) }
                            )
                        } else {
                            Modifier.drawBackdrop(
                                backdrop = backdrop,
                                highlight = { glassHighlight(glassEnabled) },
                                shape = { RoundedCornerShape(28f.dp) },
                                effects = {
                                    if (glassEnabled) vibrancy()
                                    blur(2f.dp.toPx())
                                    if (glassEnabled) glassLens(
                                        refractionHeight = 12f.dp.toPx(),
                                        refractionAmount = 24f.dp.toPx(),
                                        depthEffect = true,
                                        chromaticAberration = true
                                    )
                                },
                                layerBlock = {
                                    val width = size.width
                                    val height = size.height

                                    val progress = progressAnimation.value
                                    val scale = lerp(1f, 1f + maxScale, progress)

                                    val maxOffset = size.minDimension
                                    val initialDerivative = 0.05f
                                    val offset = offsetAnimation.value
                                    translationX =
                                        maxOffset * tanh(initialDerivative * offset.x / maxOffset)
                                    translationY =
                                        maxOffset * tanh(initialDerivative * offset.y / maxOffset)

                                    val maxDragScale = 0.1f
                                    val offsetAngle = atan2(offset.y, offset.x)
                                    scaleX =
                                        scale +
                                            maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) *
                                            (width / height).fastCoerceAtMost(1f)
                                    scaleY =
                                        scale +
                                            maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) *
                                            (height / width).fastCoerceAtMost(1f)
                                },
                                onDrawSurface = {
                                    if (tint.isSpecified) {
                                        drawRect(tint, blendMode = BlendMode.Hue)
                                        drawRect(tint.copy(alpha = 0.75f))
                                    } else {
                                        drawRect(Color.White.copy(0.1f))
                                    }
                                    if (surfaceColor.isSpecified) {
                                        val color = if (!isInteractive && isPressed) {
                                            Color(
                                                red = surfaceColor.red * 0.5f,
                                                green = surfaceColor.green * 0.5f,
                                                blue = surfaceColor.blue * 0.5f,
                                                alpha = surfaceColor.alpha
                                            )
                                        } else {
                                            surfaceColor
                                        }
                                        drawRect(color)
                                    }
                                },
                                onDrawFront = {
                                    val progress = progressAnimation.value.fastCoerceIn(0f, 1f)
                                    if (progress > 0f && size.maxDimension > 0f) {
                                        drawRect(Color.White.copy(0.1f * progress), blendMode = BlendMode.Plus)
                                        val center = pressStartPosition + offsetAnimation.value
                                        val highlight = Color.White.copy(0.15f * progress)
                                        drawRect(
                                            Brush.radialGradient(
                                                0f to highlight, 0.5f to highlight,
                                                1f to Color.White.copy(alpha = 0f),
                                                center = Offset(
                                                    center.x.fastCoerceIn(0f, size.width),
                                                    center.y.fastCoerceIn(0f, size.height)
                                                ),
                                                radius = size.maxDimension
                                            ),
                                            blendMode = BlendMode.Plus
                                        )
                                    }
                                }
                            )
                        }
                    )
                    .clickable(
                        enabled = enabled,
                        interactionSource = pressSource,
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            if (enabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                onClick()
                            }
                        }
                    )
                    .then(
                        if (isInteractive) {
                            Modifier.pointerInput(scope) {
                                val progressAnimationSpec = spring(0.5f, 300f, 0.001f)
                                val offsetAnimationSpec =
                                    spring(1f, 300f, Offset.VisibilityThreshold)
                                val onDragStop: () -> Unit = {
                                    if (enabled) {
                                        scope.launch {
                                            launch {
                                                haptics.performHapticFeedback(
                                                    HapticFeedbackType.Reject
                                                )
                                            }
                                            launch {
                                                progressAnimation.animateTo(
                                                    0f,
                                                    progressAnimationSpec
                                                )
                                            }
                                            launch {
                                                offsetAnimation.animateTo(
                                                    Offset.Zero,
                                                    offsetAnimationSpec
                                                )
                                            }
                                        }
                                    }
                                }
                                inspectDragGestures(
                                    onDragStart = { down ->
                                        pressStartPosition = down.position
                                        if (enabled) {
                                            scope.launch {
                                                launch {
                                                    haptics.performHapticFeedback(
                                                        HapticFeedbackType.SegmentFrequentTick
                                                    )
                                                }
                                                launch {
                                                    progressAnimation.animateTo(
                                                        1f,
                                                        progressAnimationSpec
                                                    )
                                                }
                                                launch { offsetAnimation.snapTo(Offset.Zero) }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        onDragStop()
                                    },
                                    onDragCancel = onDragStop
                                ) { _, dragAmount ->
                                    if (enabled) {
                                        scope.launch {
                                            if (dragAmount.getDistanceSquared() > 350) haptics.performHapticFeedback(
                                                HapticFeedbackType.SegmentFrequentTick
                                            )
                                            offsetAnimation.snapTo(offsetAnimation.value + dragAmount)
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8f.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
