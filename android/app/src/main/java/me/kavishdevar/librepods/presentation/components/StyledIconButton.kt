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

import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.appleColors
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.theme.systemAppleColors

@Composable
fun StyledIconButton(
    modifier: Modifier = Modifier,
    icon: String,
    iconTint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    backdrop: LayerBackdrop = rememberLayerBackdrop(),
    onClick: () -> Unit,
    enabled: Boolean = true,
    materialButtonStyle: MaterialButtonStyle = MaterialButtonStyle.Normal
) {
    when (LocalDesignSystem.current) {
        DesignSystem.Material -> {
            val size = Modifier.size(52.dp)
            val glyph: @Composable () -> Unit = {
                Text(icon, style = TextStyle(fontSize = 20.sp, fontFamily = sfProFamily))
            }
            when (materialButtonStyle) {
                MaterialButtonStyle.Tonal -> FilledTonalIconButton(onClick, size, enabled, content = glyph)
                MaterialButtonStyle.Filled -> FilledIconButton(onClick, size, enabled, content = glyph)
                MaterialButtonStyle.Outlined -> OutlinedIconButton(onClick, size, enabled, content = glyph)
                MaterialButtonStyle.Normal -> IconButton(onClick, size, enabled, content = glyph)
            }
        }
        DesignSystem.Apple -> {
            val haptics = LocalHapticFeedback.current
            val scope = rememberCoroutineScope()
            val press = rememberGlassButtonPress()
            val innerShadowLayer = rememberInnerShadowLayer()
            val density = LocalDensity.current

            val isDarkTheme = isSystemInDarkTheme()
            val shape = RoundedCornerShape(56.dp)
            val overlay = if (isDarkTheme) Color(0xFFAFAFAF) else Color.White
            TextButton(
                onClick = {
                    if (enabled) {
                        scope.launch { haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }
                        onClick()
                    }
                },
                shape = shape,
                modifier = modifier
                    .padding(horizontal = 12.dp)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        highlight = { Highlight.Ambient.copy(alpha = if (isDarkTheme) 1f else 0f) },
                        innerShadow = {
                            if (isDarkTheme) {
                                InnerShadow(
                                    radius = 0.5.dp,
                                    offset = DpOffset(1.dp, 1.dp),
                                    color = Color.White.copy(0.6f),
                                )
                            } else InnerShadow()
                        },
                        layerBlock = {
                            if (enabled) press.transform(this, 0.5f)
                        },
                        onDrawSurface = {
                            if (!enabled) {
                                drawRect(overlay.copy(0.5f))
                                return@drawBackdrop
                            }
                            val progress = press.progress

                            val outline = if (progress > 0f || !isDarkTheme) {
                                shape.createOutline(size, layoutDirection, this)
                            } else null
                            if (outline != null) drawInnerShadow(innerShadowLayer, outline, progress)

                            if (surfaceColor.isSpecified) {
                                drawRect(surfaceColor)
                            }

                            if (!isDarkTheme && outline != null) {
                                drawOutline(
                                    outline = outline,
                                    color = Color.Black.copy(0.4f),
                                    style = Stroke(1f),
                                )
                            }

                            drawRect(overlay.copy(progress.coerceIn(0.15f, 0.35f)))
                        },
                        onDrawFront = { if (enabled) press.highlight(this) },
                        effects = {
                            buttonLens()
                        },
                    )
                    .glassPressGestures(press, enabled, haptics)
                    .size(with(density) { 48.sp.toDp() }),
            ) {
                Text(
                    text = icon,
                    style = TextStyle(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Normal,
                        color = if (iconTint.isSpecified) iconTint else appleColors(isDarkTheme).onSurface,
                        fontFamily = sfProFamily
                    )
                )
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
            systemAppleColors().surfaceContainer,
            RoundedCornerShape(28.dp)
        ), contentAlignment = Alignment.Center) {
        StyledIconButton(
            icon = "􀍟",
            onClick = { }
        )
    }
}
