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
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.design.glassLens
import me.kavishdevar.librepods.utils.inspectDragGestures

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
    backdrop: Backdrop = emptyBackdrop(),
    isInteractive: Boolean = true,
    tint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    maxScale: Float = 0.1f,
    enabled: Boolean = true,
    materialButtonStyle: MaterialButtonStyle = MaterialButtonStyle.Tonal,
    content: @Composable RowScope.() -> Unit,
) {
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
            val interactive = enabled && isInteractive
            val source = remember(enabled) { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val progress by animateFloatAsState(
                if (interactive && pressed) 1f else 0f,
                animationSpec = spring(0.7f, 400f),
                label = "Button press"
            )
            var origin by remember(interactive) { mutableStateOf(Offset.Zero) }
            var movement by remember(interactive) { mutableStateOf(Offset.Zero) }
            val shape = RoundedCornerShape(28.dp)
            val base = if (enabled && surfaceColor.isSpecified) surfaceColor
                else MaterialTheme.colorScheme.surfaceContainerHigh
            val ink = if (enabled && !interactive && pressed)
                lerp(base, MaterialTheme.colorScheme.onSurface, 0.12f) else base
            val expansion = if (maxScale.isFinite()) maxScale.coerceIn(0f, 0.2f) else 0.1f
            val transform: GraphicsLayerScope.() -> Unit = {
                applyPressMotion(progress, movement, expansion, stretch = 0.04f, travel = 0.08f)
            }
            val surface = if (!LocalGlassEffects.current || !enabled) {
                val motion = if (interactive) Modifier.graphicsLayer(transform) else Modifier
                motion.background(ink.copy(alpha = 1f), shape)
            } else {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        if (interactive) {
                            vibrancy()
                            blur(2.dp.toPx())
                            glassLens(
                                refractionHeight = 12.dp.toPx(),
                                refractionAmount = 24.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true
                            )
                        } else {
                            blur(16.dp.toPx())
                        }
                    },
                    highlight = { if (interactive) Highlight.Default else Highlight.Ambient.copy(alpha = 0f) },
                    layerBlock = if (interactive) transform else null,
                    onDrawSurface = {
                        if (tint.isSpecified) {
                            drawRect(tint, blendMode = BlendMode.Hue)
                            drawRect(tint.copy(alpha = 0.75f))
                        } else {
                            drawRect(Color.White.copy(alpha = 0.1f))
                        }
                        drawRect(ink)
                    },
                    onDrawFront = {
                        val amount = progress.coerceIn(0f, 1f)
                        if (interactive && amount > 0f && size.minDimension > 0f) {
                            drawRect(Color.White.copy(0.1f * amount), blendMode = BlendMode.Plus)
                            val center = origin + movement
                            val highlight = Color.White.copy(0.15f * amount)
                            drawRect(
                                Brush.radialGradient(
                                    0f to highlight, 0.5f to highlight, 1f to Color.Transparent,
                                    center = Offset(
                                        center.x.coerceIn(0f, size.width),
                                        center.y.coerceIn(0f, size.height)
                                    ),
                                    radius = size.maxDimension
                                ),
                                blendMode = BlendMode.Plus
                            )
                        }
                    }
                )
            }

            val pointer = if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                inspectDragGestures(
                    onDragStart = { down ->
                        origin = down.position
                        movement = Offset.Zero
                    }
                ) { _, change -> movement += change }
            }
            Row(
                modifier = modifier
                    .clickable(
                        enabled = enabled,
                        interactionSource = source,
                        indication = null,
                        role = Role.Button,
                        onClick = materialClick(onClick, enabled)
                    )
                    .then(surface)
                    .then(pointer)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
