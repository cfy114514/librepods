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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.presentation.theme.appleColors
import kotlin.math.abs

@Composable
fun StyledSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) = AppleSwitch(checked, enabled, onCheckedChange, standalone = true)

@Composable
internal fun AppleSwitch(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, standalone: Boolean) {
    val active by rememberUpdatedState(enabled)
    val dark = isSystemInDarkTheme()
    val haptics = LocalHapticFeedback.current
    var initial by remember { mutableStateOf(true) }
    LaunchedEffect(checked) {
        if (!initial) haptics.toggleChanged(checked)
        initial = false
    }
    val fill by animateColorAsState(when {
        enabled && checked -> Color(0xFF34C759)
        !dark -> Color(0xFFD1D1D6)
        enabled || checked -> Color(0xFF5B5B5E)
        else -> Color(0x805B5B5E)
    }, label = "Switch track")
    val settled by animateFloatAsState(if (checked) 1f else 0f, label = "Switch thumb")
    var dragging by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var travel by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { delta ->
        if (active && width > 0f) {
            val previous = position
            position = (position + delta / width).coerceIn(-0.3f, 1.3f)
            travel += abs(delta)
            val next = position >= 0.5f
            if (next != checked) onChange(next)
            if ((previous >= 0.5f) != next) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    // The labelled row supplies the keyboard and accessibility action for an embedded switch.
    val tap = if (standalone) Modifier.toggleable(checked, enabled = enabled, role = Role.Switch) {
        if (active) onChange(it)
    } else Modifier
    Box(
        tap.size(64.dp, 48.dp).draggable(
            drag, Orientation.Horizontal, enabled = enabled, startDragImmediately = true,
            onDragStarted = {
                position = settled
                travel = 0f
                dragging = true
            },
            onDragStopped = {
                dragging = false
                if (active) onChange(if (travel < 10f) !checked else position >= 0.5f)
            }),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(64.dp, 32.dp).onSizeChanged { width = it.width.toFloat() }) {
            val radius = size.height / 2
            drawRoundRect(fill, cornerRadius = CornerRadius(radius))
            val fraction = if (dragging) position.coerceIn(0f, 1f) else settled
            val center = Offset(radius + fraction * (size.width - size.height), radius)
            drawCircle(Color.White, (radius - 2.dp.toPx()).coerceAtLeast(0f), center)
        }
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
