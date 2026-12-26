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

import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.utils.inspectDragGestures
import kotlin.math.abs
import kotlin.math.tanh

@Composable
fun StyledIconButton(
    modifier: Modifier = Modifier,
    surfaceColor: Color = Color.Unspecified,
    hazeInput: HazeInput = HazeInput.Content,
    onClick: () -> Unit,
    enabled: Boolean = true,
    materialButtonStyle: MaterialButtonStyle = MaterialButtonStyle.Normal,
    content: @Composable () -> Unit,
) {
    val design = LocalDesign.current

    when (design.system) {
        DesignSystem.Material -> {
            val click = materialClick(onClick, enabled)
            when (materialButtonStyle) {
                MaterialButtonStyle.Tonal -> {
                    FilledTonalIconButton(
                        onClick = click,
                        enabled = enabled,
                        modifier = modifier.size(52.dp)
                    ) {
                        content()
                    }
                }
                MaterialButtonStyle.Filled -> {
                    FilledIconButton(
                        onClick = click,
                        enabled = enabled,
                        modifier = modifier.size(52.dp)
                    ) {
                        content()
                    }
                }
                MaterialButtonStyle.Outlined -> {
                    OutlinedIconButton(
                        onClick = click,
                        enabled = enabled,
                        modifier = modifier.size(52.dp)
                    ) {
                        content()
                    }
                }
                MaterialButtonStyle.Normal -> {
                    IconButton(
                        onClick = click,
                        enabled = enabled,
                        modifier = modifier.size(52.dp)
                    ) {
                        content()
                    }
                }
            }
        }
        DesignSystem.Apple -> {
            val source = remember(enabled) { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val progress by animateFloatAsState(
                if (enabled && pressed) 1f else 0f,
                animationSpec = spring(0.7f, 400f),
                label = "Icon press"
            )
            var offset by remember(enabled) { mutableStateOf(Offset.Zero) }
            val isDarkTheme = MaterialTheme.colorScheme.surfaceContainer.luminance() < 0.5f
            val tintColor = if (surfaceColor.isSpecified) surfaceColor else MaterialTheme.colorScheme.surfaceContainerHigh

            val background = if (LocalGlassEffects.current) {
                val style = if (isDarkTheme) GlassStyle.regular else GlassStyle.clear
                Modifier.hazeGlass(
                    input = hazeInput,
                    style = style.then {
                        shape(CircleShape)
                        lightPosition(BiasAlignment(horizontalBias = -1.2f, verticalBias = -1.5f))
                        edgeShadow(Color.Black.copy(alpha = 0.2f))
                        edgeSoftness(if (isDarkTheme) 1.5.dp else 1.25.dp)
                        tint(tintColor.copy(alpha = if (isDarkTheme) 0.8f else 0.4f))
                    }
                )
            } else Modifier.background(tintColor, CircleShape)

            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .padding(horizontal = 12.dp)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        interactionSource = source,
                        indication = null,
                        onClick = materialClick(onClick, enabled)
                    )
                    .graphicsLayer {
                        // Read pointer movement during drawing. A single spring returns the
                        // scale and offset to rest without a coroutine for each move event.
                        val amount = progress.coerceIn(0f, 1.08f)
                        val extent = size.minDimension.coerceAtLeast(1f)
                        val x = tanh(offset.x / extent)
                        val y = tanh(offset.y / extent)
                        translationX = extent * 0.16f * x * amount
                        translationY = extent * 0.16f * y * amount
                        scaleX = lerp(1f, 1.16f + 0.08f * abs(x), amount)
                        scaleY = lerp(1f, 1.16f + 0.08f * abs(y), amount)
                        alpha = if (enabled) 1f else 0.38f
                    }
                    .then(background)
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        inspectDragGestures(onDragStart = { offset = Offset.Zero }) { _, delta ->
                            offset += delta
                        }
                    }
                    .size(48.dp),
            ) {
                Box(
                    modifier = Modifier.padding(8.dp)
                ) {
                    content()
                }
            }
        }
    }
}

@Preview(uiMode = UI_MODE_NIGHT_NO, name = "Light")
@Preview(uiMode = UI_MODE_NIGHT_YES, name = "Dark")
@Composable
fun StyledIconButtonPreview() {
    Box(modifier = Modifier
        .height(120.dp)
        .width(200.dp)
        .background(
            MaterialTheme.colorScheme.surfaceContainer,
            RoundedCornerShape(28.dp)
        ), contentAlignment = Alignment.Center) {
        StyledIconButton(
            onClick = { }
        ) {
            Icon(
                imageVector = LocalIcons.current.Settings,
                contentDescription = "Settings",
            )
        }
    }
}
