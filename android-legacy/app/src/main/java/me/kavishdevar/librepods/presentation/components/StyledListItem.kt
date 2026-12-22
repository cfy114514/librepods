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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

@Composable
fun StyledListItem(
    modifier: Modifier = Modifier,
    title: String? = null,
    name: String,
    onClick: (() -> Unit)?,
    description: String? = null,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    orientation: ListItemOrientation = ListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    Column {
        SettingsCard(title, material, radius = 16.dp, modifier = modifier.fillMaxWidth(), headingPadding = 8.dp) {
            LinkRow(name, description, enabled, orientation, onClick, leadingContent, trailingContent,
                minHeight = height)
        }
    }
}

@Composable
fun StyledListScope.StyledListItem(
    modifier: Modifier = Modifier,
    name: String,
    onClick: (() -> Unit)? = null,
    description: String? = null,
    enabled: Boolean = onClick != null,
    orientation: ListItemOrientation = ListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    item { index, count ->
        LinkRow(name, description, enabled, orientation, onClick, leadingContent, trailingContent,
            modifier = modifier, selected = selected, index = index, count = count)
    }
}

enum class ListItemOrientation { Horizontal, Vertical }

@Composable
private fun LinkRow(
    label: String, description: String?, enabled: Boolean, orientation: ListItemOrientation, onClick: (() -> Unit)?,
    leading: (@Composable () -> Unit)?, trailing: (@Composable () -> Unit)?, modifier: Modifier = Modifier,
    selected: Boolean? = null, minHeight: Dp = 58.dp, index: Int = 0, count: Int = 1
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    val haptics = LocalHapticFeedback.current
    val click: () -> Unit = {
        if (enabled && onClick != null) {
            if (!material) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        }
    }
    val action = when {
        selected != null -> Modifier.selectable(
            selected,
            enabled = enabled && onClick != null,
            role = Role.RadioButton,
            onClick = click
        )
        onClick != null -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = click)
        !enabled -> Modifier.semantics { disabled() }
        else -> Modifier
    }
    val displayEnabled = enabled || onClick == null
    SettingsRow(
        label, description, material, index, count, displayEnabled, action,
        modifier = modifier, height = minHeight, leading = leading,
        inlineDescription = !material && orientation == ListItemOrientation.Horizontal
    ) {
        if (trailing != null) trailing()
        else if (onClick != null && selected != false) {
            Icon(if (selected == true) Icons.Default.Check else Icons.AutoMirrored.Default.KeyboardArrowRight, null)
        }
    }
}

@Composable
internal fun SettingsRow(
    label: String, description: String?, material: Boolean, index: Int, count: Int, enabled: Boolean,
    action: Modifier, modifier: Modifier = Modifier, height: Dp = 58.dp, header: Boolean = false,
    leading: (@Composable () -> Unit)? = null, inlineDescription: Boolean = false, trailing: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = if (material) settingsRowShape(index, count) else RectangleShape
    val fill = if (material && header) colors.primaryContainer else colors.surface
    val ink = if (material && header) colors.onPrimaryContainer else colors.onSurface
    val primary = ink.copy(alpha = if (enabled) 1f else 0.38f)
    val secondary = ink.copy(alpha = if (enabled) 0.72f else 0.38f)
    Row(
        modifier.fillMaxWidth().clip(shape).background(fill).then(action).heightIn(min = height).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val labelStyle = if (material) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.bodyMedium
            Text(label, style = labelStyle, color = primary)
            if (!inlineDescription && description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = secondary)
            }
        }
        if (inlineDescription && description != null) {
            Text(description, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
                color = secondary, textAlign = TextAlign.End)
        }
        trailing()
    }
    ListDivider(index, count, material, start = if (leading == null) 0.dp else 12.dp)
}
