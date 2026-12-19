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

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

@Composable
fun StyledToggle(
    title: String? = null,
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    header: Boolean = false
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    Column(Modifier.padding(vertical = 12.dp)) {
        SettingsCard(title, material, radius = if (header) 64.dp else 16.dp, highlight = header) {
            ToggleRow(label, description.takeIf { material }, checked, enabled, onCheckedChange, 0, 1, header)
        }
        if (!material && description != null) {
            Text(description, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun StyledListScope.StyledToggle(
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    item { index, count ->
        ToggleRow(label, description, checked, enabled, onCheckedChange, index, count)
    }
}

@Composable
internal fun StyledListScope.ToggleOption(
    @StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit,
    @StringRes description: Int? = null, enabled: Boolean = true
) {
    StyledToggle(
        label = stringResource(label), description = description?.let { stringResource(it) },
        checked = checked, enabled = enabled, onCheckedChange = onChange
    )
}

@Composable
private fun ToggleRow(
    label: String, description: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit,
    index: Int, count: Int, header: Boolean = false
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    val haptics = LocalHapticFeedback.current
    val toggle = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch) {
        if (enabled) {
            if (!material) haptics.toggleChanged(it)
            onChange(it)
        }
    }
    SettingsRow(label, description, material, index, count, enabled, toggle, header = header) {
        if (material) Switch(checked, onCheckedChange = null, enabled = enabled)
        else AppleSwitch(checked, enabled, onChange)
    }
}

@Composable
private fun AppleSwitch(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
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
    Box(
        Modifier.size(64.dp, 48.dp).draggable(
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

@Composable
private fun TogglePreview(material: Boolean, list: Boolean) {
    var checked by remember { mutableStateOf(false) }
    val description = "This is an example description for the styled toggle."
    LibrePodsTheme(m3eEnabled = material) {
        if (list) StyledList {
            StyledToggle(
                label = "Apple Styled List", description = if (material) null else description,
                checked = checked, onCheckedChange = { checked = !checked }
            )
        } else {
            StyledToggle(
                label = if (material) "Material" else "Apple", description = description,
                checked = checked, onCheckedChange = { checked = !checked }
            )
        }
    }
}

@Preview(name = "List", group = "Apple")
@Composable
fun StyledToggleAppleListPreview() = TogglePreview(material = false, list = true)

@Preview(name = "Normal", group = "Apple")
@Composable
fun StyledToggleApplePreview() = TogglePreview(material = false, list = false)

@Preview(name = "List", group = "Apple")
@Composable
fun StyledToggleM3EListPreview() = TogglePreview(material = true, list = true)

@Preview(name = "Normal", group = "Material")
@Composable
fun StyledToggleM3EPreview() = TogglePreview(material = true, list = false)
