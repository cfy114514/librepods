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

@file:Suppress("unused")

package me.kavishdevar.librepods.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val SelectedColorBlue = Color(0xFF0A84FF)
internal val UnselectedColor = Color(0x593C3C3E)

@Composable
fun ControlCenterButton(
    label: String,
    icon: Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconAreaSize: Dp,
    isSelected: Boolean,
    backgroundBrush: Brush? = null
) {
    val targetBackgroundColor = if (isSelected) SelectedColorBlue else UnselectedColor
    val backgroundColor by animateColorAsState(
        targetValue = targetBackgroundColor,
        label = "ButtonBackground"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val fill = if (backgroundBrush != null) Modifier.background(backgroundBrush) else Modifier.background(backgroundColor)
        ControlCenterIcon(
            icon = icon, size = 32.dp, description = null, onClick = onClick,
            modifier = Modifier.size(iconAreaSize).clip(CircleShape).then(fill)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
internal fun ControlCenterIcon(icon: Painter, size: Dp, description: String?, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.quietClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(size))
    }
}

@Composable
internal fun Modifier.quietClick(onClick: () -> Unit): Modifier =
    clickable(onClick = onClick, indication = null, interactionSource = remember { MutableInteractionSource() })

internal fun Modifier.pressFeedback(
    enabled: Boolean = true, onPressed: (Boolean) -> Unit, onTap: (() -> Unit)? = null
): Modifier = pointerInput(Unit) {
    detectTapGestures(
        onPress = {
            if (enabled) {
                onPressed(true)
                tryAwaitRelease()
                onPressed(false)
            }
        },
        onTap = onTap?.let { click -> { if (enabled) click() } }
    )
}
