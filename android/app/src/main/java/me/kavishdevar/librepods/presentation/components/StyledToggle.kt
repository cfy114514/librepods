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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.theme.systemAppleColors
import kotlin.io.encoding.ExperimentalEncodingApi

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
    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        SettingsCard(title, m3eEnabled, radius = if (header) 64.dp else 16.dp, highlight = header) {
            StyledToggleContent(
                label = label, description = if (m3eEnabled) description else null,
                checked = checked, enabled = enabled, onCheckedChange = onCheckedChange,
                index = 0, count = 1, header = m3eEnabled && header
            )
        }
        if (description != null && !m3eEnabled) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description, style = TextStyle(
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                    fontFamily = sfProFamily,
                ), modifier = Modifier.padding(horizontal = 16.dp)
            )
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
        StyledToggleContent(
            label = label,
            description = description,
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            index = index,
            count = count
        )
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StyledToggleContent(
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    header: Boolean = false
) {
    val currentChecked by rememberUpdatedState(checked)

    val textColor = systemAppleColors().onSurface

    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material

    if (m3eEnabled) {
        val color = if (header && enabled) MaterialTheme.colorScheme.onPrimaryContainer else Color.Unspecified
        val outerPadding = if (header) 8.dp else 4.dp
        val innerPadding = if (header) 2.dp else 4.dp
        val sidePadding = if (header) 8.dp else 0.dp
        Column {
            SegmentedListItem(
                shapes = segmentedItemShapes(index, count),
                onClick = { onCheckedChange(!currentChecked) },
                trailingContent = {
                    Switch(
                        checked = currentChecked,
                        onCheckedChange = onCheckedChange,
                        modifier = Modifier.padding(end = sidePadding),
                        enabled = enabled
                    )
                },
                supportingContent = description?.let {
                    {
                        SegmentedText(it, headline = false, top = innerPadding, bottom = outerPadding,
                            horizontal = sidePadding, color = color)
                    }
                },
                content = {
                    SegmentedText(label, headline = true, top = outerPadding, bottom = innerPadding,
                        horizontal = sidePadding, color = color)
                },
                enabled = enabled,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 64.dp),
                colors = if (header) ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else ListItemDefaults.segmentedColors()
            )
            ListDivider(index, count, material = true)
        }
    } else {
        val isPressed = remember { mutableStateOf(false) }
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        shape = RoundedCornerShape(28.dp),
                        color = if (isPressed.value) Color(0xFFE0E0E0) else Color.Transparent
                    )
                    .padding(16.dp)
                    .pressFeedback(onPressed = { isPressed.value = it })
                    .quietClick {
                        if (enabled) {
                            scope.launch { haptics.toggleChanged(!currentChecked) }
                            onCheckedChange(!currentChecked)
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                ListText(
                    label, MaterialTheme.typography.labelMedium, textColor, description, textColor.copy(0.8f),
                    modifier = Modifier.weight(1f).padding(end = 4.dp)
                )

                StyledSwitch(
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = { if (enabled) onCheckedChange(it) }
                )
            }
            ListDivider(index, count, material = false, start = 12.dp, end = 12.dp)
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
