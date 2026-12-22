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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

enum class MaterialButtonStyle {
    Tonal,
    Normal,
    Outlined,
    Filled
}

@Composable
fun StyledButton(
    onClick: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    isInteractive: Boolean = true,
    tint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    maxScale: Float = 0.1f,
    enabled: Boolean = true,
    materialButtonStyle: MaterialButtonStyle = MaterialButtonStyle.Tonal, // picking tonal because most usages assume a transparent/gray background, tonal will give a slightly less vibrant background
    content: @Composable RowScope.() -> Unit,
) {
    when (LocalDesignSystem.current) {
        DesignSystem.Material -> {
            val size = modifier.height(48.dp)
            when (materialButtonStyle) {
                MaterialButtonStyle.Filled -> Button(onClick, size, content = content)
                MaterialButtonStyle.Outlined -> OutlinedButton(onClick, size, content = content)
                MaterialButtonStyle.Normal -> TextButton(onClick, size, content = content)
                MaterialButtonStyle.Tonal -> FilledTonalButton(
                    onClick, size,
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = surfaceColor),
                    content = content
                )
            }
        }
        DesignSystem.Apple -> {
            val isInteractive = enabled && isInteractive
            val haptics = LocalHapticFeedback.current
            val press = if (isInteractive) rememberGlassButtonPress() else null
            var isPressed by remember { mutableStateOf(false) }
            val click = {
                if (enabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onClick()
                }
            }
            val surface: DrawScope.() -> Unit = {
                if (tint.isSpecified) {
                    drawRect(tint, blendMode = BlendMode.Hue)
                    drawRect(tint.copy(alpha = 0.75f))
                } else {
                    drawRect(Color.White.copy(0.1f))
                }
                if (enabled && surfaceColor.isSpecified) {
                    val color = if (!isInteractive && isPressed) Color(
                        surfaceColor.red * 0.5f, surfaceColor.green * 0.5f,
                        surfaceColor.blue * 0.5f, surfaceColor.alpha
                    ) else surfaceColor
                    drawRect(color)
                } else if (enabled && !isInteractive && isPressed) {
                    drawRect(Color.Black.copy(alpha = 0.4f))
                    drawRect(Color.White.copy(alpha = 0.2f))
                }
            }
            val shape = RoundedCornerShape(28.dp)
            val glass = if (press != null) {
                Modifier.drawBackdrop(
                    backdrop, { shape },
                    effects = {
                        vibrancy()
                        blur(2f.dp.toPx())
                        lens(12f.dp.toPx(), 24f.dp.toPx(), depthEffect = true, chromaticAberration = true)
                    },
                    layerBlock = { press.transform(this, maxScale) },
                    onDrawSurface = surface,
                    onDrawFront = { press.highlight(this) }
                )
            } else {
                Modifier.drawBackdrop(
                    backdrop, { shape },
                    effects = { blur(16f.dp.toPx()) },
                    highlight = { Highlight.Ambient.copy(alpha = 0f) },
                    layerBlock = null, onDrawSurface = surface, onDrawFront = null
                )
            }
            Row(
                modifier
                    .then(glass)
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = click)
                    .then(
                        if (press != null) Modifier.glassPressGestures(press, enabled, haptics)
                        else Modifier.pressFeedback(onPressed = { isPressed = it }, onTap = click)
                    )
                    .height(48f.dp)
                    .padding(horizontal = 16f.dp),
                horizontalArrangement = Arrangement.spacedBy(8f.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}
