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

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.sectionHeader
import me.kavishdevar.librepods.presentation.icons.LocalIcons

@Composable
fun StyledToggle(
    modifier: Modifier = Modifier,
    title: String? = null,
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    header: Boolean = false,
    colors: ListItemColors = if (header) ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) else ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
) {
    val design = LocalDesign.current
    val m3eEnabled = design.system == DesignSystem.Material

    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        title?.let {
            Text(
                text = it,
                color = if (m3eEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.sectionHeader,
                style = MaterialTheme.typography.bodyMediumEmphasized,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 12.dp else 4.dp)
            )
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(
                    if (m3eEnabled) if (header) MaterialTheme.colorScheme.primaryContainer else Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(if (m3eEnabled) (if (header) 64.dp else 16.dp) else 28.dp)
                )
                .clip(RoundedCornerShape(if (m3eEnabled) (if (header) 64.dp else 16.dp) else 28.dp))
        ) {
            if (m3eEnabled) {
                StyledToggleContent(
                    modifier = Modifier,
                    label = label,
                    description = description,
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = onCheckedChange,
                    index = 0,
                    count = 1,
                    header = header,
                    colors = colors
                )
            } else {
                StyledToggleContent(
                    modifier = Modifier,
                    label = label,
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = onCheckedChange,
                    index = 0,
                    count = 1,
                    colors = colors
                )
            }
        }
        if (description != null && !m3eEnabled) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
fun StyledListScope.styledToggle(
    modifier: Modifier = Modifier,
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    colors: ListItemColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
) {
    item { index, count ->
        StyledToggleContent(
            modifier = modifier,
            label = label,
            description = description,
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            index = index,
            count = count,
            colors = colors
        )
    }
}

@Composable
private fun StyledToggleContent(
    modifier: Modifier,
    label: String,
    description: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    header: Boolean = false,
    colors: ListItemColors = if (header) ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) else ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
) {
    val currentChecked by rememberUpdatedState(checked)
    // Keep the switch next to its title and let long explanations flow below both.
    val largeText = LocalDensity.current.fontScale > 1.3f
    val wideDetails = description != null && largeText
    val detailsStyle = MaterialTheme.typography.bodySmall.let {
        if (wideDetails) it.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph) else it
    }

    val design = LocalDesign.current

    val m3eEnabled = design.system == DesignSystem.Material
    // The expanded Material face leaves little room next to the switch.
    // Keep the same size at normal width and reserve hyphenation for details.
    val labelStyle = when {
        !m3eEnabled -> MaterialTheme.typography.bodyMedium
        largeText -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
        else -> MaterialTheme.typography.bodyMediumEmphasized
    }.copy(lineBreak = LineBreak.Heading)

    if (m3eEnabled) {
        val haptics = LocalHapticFeedback.current
        val change: (Boolean) -> Unit = { next ->
            if (enabled && next != currentChecked) {
                haptics.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onCheckedChange(next)
            }
        }
        val defaultShape = when {
            count == 1 -> RoundedCornerShape(24.dp)

            index == 0 -> RoundedCornerShape(
                topStart = 24.dp,
                topEnd = 24.dp,
                bottomStart = 8.dp,
                bottomEnd = 8.dp
            )

            index == count - 1 -> RoundedCornerShape(
                topStart = 8.dp,
                topEnd = 8.dp,
                bottomStart = 24.dp,
                bottomEnd = 24.dp
            )

            else -> RoundedCornerShape(8.dp)
        }
        val switch: @Composable () -> Unit = {
            Switch(
                checked = currentChecked,
                onCheckedChange = change,
                modifier = Modifier.clearAndSetSemantics {}.padding(end = if (header) 8.dp else 0.dp),
                enabled = enabled,
                thumbContent = if (LocalAccessibilitySettings.current.differentiateWithoutColor) {
                    {
                        Icon(
                            imageVector = if (currentChecked) LocalIcons.current.Check else LocalIcons.current.Close,
                            contentDescription = null,
                            tint = if (currentChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null
            )
        }
        Column(modifier = modifier) {
            SegmentedListItem(
                shapes = ListItemDefaults.shapes().copy(
                    shape = defaultShape,
                    pressedShape = RoundedCornerShape(24.dp),
                    selectedShape = RoundedCornerShape(24.dp),
                    hoveredShape = RoundedCornerShape(24.dp),
                ),
                onClick = { change(!currentChecked) },
                trailingContent = if (wideDetails) null else switch,
                supportingContent = description?.let {
                    {
                        Text(
                            text = it,
                            style = detailsStyle,
                            modifier = Modifier
                                .padding(
                                    top = if (header) 2.dp else 4.dp,
                                    bottom = if (header) 8.dp else 4.dp
                                )
                                .padding(horizontal = if (header) 8.dp else 0.dp),
                            color = if (header && enabled) MaterialTheme.colorScheme.onPrimaryContainer else Color.Unspecified
                        )
                    }
                },
                content = {
                    ToggleHeading(wideDetails, switch) {
                        Text(
                            text = label,
                            style = labelStyle,
                            modifier = Modifier
                                .padding(
                                    top = if (header) 8.dp else 4.dp,
                                    bottom = if (header) 2.dp else 4.dp
                                )
                                .padding(horizontal = if (header) 8.dp else 0.dp),
                            color = if (header && enabled) MaterialTheme.colorScheme.onPrimaryContainer else Color.Unspecified
                        )
                    }
                },
                enabled = enabled,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 64.dp).semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(currentChecked)
                },
                colors = colors
            )
            if (index+1 != count) {
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    } else {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val switch: @Composable () -> Unit = {
            StyledSwitch(
                checked = checked,
                enabled = enabled,
                handleTap = false,
                onCheckedChange = {
                    if (enabled) {
                        onCheckedChange(it)
                    }
                },
                backgroundColor = colors.containerColor
            )
        }
        Column(modifier = modifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        shape = RoundedCornerShape(28.dp),
                        color = if (pressed) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent
                    )
                    .toggleable(
                        value = currentChecked,
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange
                    )
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = if (wideDetails) 0.dp else 12.dp)
                ) {
                    ToggleHeading(wideDetails, switch) {
                        Text(
                            text = label,
                            style = labelStyle,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    if (description != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = description,
                            style = detailsStyle,
                            color = MaterialTheme.colorScheme.onBackground.copy(0.8f)
                        )
                    }
                }

                if (!wideDetails) switch()
            }
            if (index+1 != count) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = Color(0x40888888),
                    modifier = Modifier
                        .padding(start = 12.dp,end = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun ToggleHeading(inlineSwitch: Boolean, switch: @Composable () -> Unit, title: @Composable () -> Unit) {
    if (inlineSwitch) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 12.dp)) { title() }
            switch()
        }
    } else {
        title()
    }
}

@Preview(name = "List", group = "Apple")
@Composable
fun StyledToggleAppleListPreview() {
    val checked = remember { mutableStateOf(false) }
    LibrePodsTheme(design = Design(system = DesignSystem.Apple)) {
        StyledList {
            styledToggle(
                label = "Apple Styled List",
                description = "This is an example description for the styled toggle.",
                checked = checked.value,
                onCheckedChange = { checked.value = !checked.value }
            )
        }
    }
}

@Preview(name = "Normal", group = "Apple")
@Composable
fun StyledToggleApplePreview() {
    val checked = remember { mutableStateOf(false) }
    LibrePodsTheme(design = Design(system = DesignSystem.Apple)) {
        StyledToggle(
            label = "Apple",
            description = "This is an example description for the styled toggle.",
            checked = checked.value,
            onCheckedChange = { checked.value = !checked.value }
        )
    }
}

@Preview(name = "List", group = "Apple")
@Composable
fun StyledToggleM3EListPreview() {
    val checked = remember { mutableStateOf(false) }
    LibrePodsTheme(design = Design(system = DesignSystem.Material)) {
        StyledList {
            styledToggle(
                label = "Apple Styled List",
//                description = "This is an example description for the styled toggle.",
                checked = checked.value,
                onCheckedChange = { checked.value = !checked.value }
            )
        }
    }
}

@Preview(name = "Normal", group = "Material")
@Composable
fun StyledToggleM3EPreview() {
    val checked = remember { mutableStateOf(false) }
    LibrePodsTheme(design = Design(system = DesignSystem.Material)) {
        StyledToggle(
            label = "Material",
            description = "This is an example description for the styled toggle.",
            checked = checked.value,
            onCheckedChange = { checked.value = !checked.value }
        )
    }
}
