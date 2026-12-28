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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.sectionHeader
import me.kavishdevar.librepods.presentation.icons.LocalIcons

@Composable
fun StyledListItem(
    modifier: Modifier = Modifier,
    title: String? = null,
    onClick: (() -> Unit)?,
    content: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    index: Int = 0,
    count: Int = 1,
    showChevron: Boolean = true,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor // because having just containerColor uses a deprecated overload
        )
    }
) {
    val design = LocalDesign.current
    val m3eEnabled = design.system == DesignSystem.Material
    Column {
        title?.let {
            Box(
                modifier = Modifier
                    .background(if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 8.dp else 4.dp)
            ) {
                Text(
                    text = it,
                    color = if (m3eEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.sectionHeader,
                    style = MaterialTheme.typography.bodyMediumEmphasized
                )
            }
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(
                    if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp)
                )
                .clip(RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp))
        ) {
            StyledListItemContent(
                onClick = onClick,
                content = content,
                supportingContent = supportingContent,
                height = height,
                enabled = enabled,
                index = index,
                count = count,
                orientation = orientation,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                showChevron = showChevron,
                colors = colors
            )
        }
    }
}

@Composable
fun StyledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    title: String? = null,
    contentText: String,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    index: Int = 0,
    count: Int = 1,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    val m3eEnabled = design.system == DesignSystem.Material
    Column {
        title?.let {
            Box(
                modifier = Modifier
                    .background(if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 8.dp else 4.dp)
            ) {
                Text(
                    text = it,
                    color = if (m3eEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.sectionHeader,
                    style = MaterialTheme.typography.bodyMediumEmphasized
                )
            }
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(
                    if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp)
                )
                .clip(RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp))
        ) {
            StyledListItemContent(
                onClick = onClick,
                content = {
                    when (design.system) {
                        DesignSystem.Apple -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        DesignSystem.Material -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                            )
                        }
                    }
                },
                supportingContent = null,
                height = height,
                enabled = enabled,
                index = index,
                count = count,
                orientation = orientation,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                colors = colors
            )
        }
    }
}

@Composable
fun StyledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    title: String? = null,
    contentText: String,
    supportingContent: @Composable () -> Unit,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    index: Int = 0,
    count: Int = 1,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    val m3eEnabled = design.system == DesignSystem.Material
    Column {
        title?.let {
            Box(
                modifier = Modifier
                    .background(if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 8.dp else 4.dp)
            ) {
                Text(
                    text = it,
                    color = if (m3eEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.sectionHeader,
                    style = MaterialTheme.typography.bodyMediumEmphasized
                )
            }
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(
                    if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp)
                )
                .clip(RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp))
        ) {
            StyledListItemContent(
                onClick = onClick,
                content = {
                    when (design.system) {
                        DesignSystem.Apple -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        DesignSystem.Material -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                            )
                        }
                    }
                },
                supportingContent = supportingContent,
                height = height,
                enabled = enabled,
                index = index,
                count = count,
                orientation = orientation,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                colors = colors
            )
        }
    }
}

@Composable
fun StyledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    title: String? = null,
    contentText: String,
    supportingText: String? = null,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    index: Int = 0,
    count: Int = 1,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    val m3eEnabled = design.system == DesignSystem.Material
    Column {
        title?.let {
            Box(
                modifier = Modifier
                    .background(if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 8.dp else 4.dp)
            ) {
                Text(
                    text = it,
                    color = if (m3eEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.sectionHeader,
                    style = MaterialTheme.typography.bodyMediumEmphasized
                )
            }
        }
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(
                    if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp)
                )
                .clip(RoundedCornerShape(if (m3eEnabled) 16.dp else 28.dp))
        ) {
            StyledListItemContent(
                onClick = onClick,
                content = {
                    when (design.system) {
                        DesignSystem.Apple -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        DesignSystem.Material -> {
                            Text(
                                text = contentText,
                                style = MaterialTheme.typography.bodyMediumEmphasized,
                            )
                        }
                    }
                },
                supportingContent = if (supportingText != null && (design.system == DesignSystem.Material || orientation == StyledListItemOrientation.Horizontal)) {
                    @Composable {
                        Text(
                            text = supportingText,
                            style = if (design.system == DesignSystem.Apple && orientation == StyledListItemOrientation.Horizontal) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(0.7f),
                        )
                    }
                } else null,
                height = height,
                enabled = enabled,
                index = index,
                count = count,
                orientation = orientation,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                colors = colors
            )
        }
        if (supportingText != null && design.system == DesignSystem.Apple && orientation == StyledListItemOrientation.Vertical) {
            Box(
                modifier = Modifier
                    .background(if (m3eEnabled) Color.Transparent else if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = if (m3eEnabled) 8.dp else 4.dp)
            ) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(0.7f),
                )
            }
        }
    }
}

@Composable
fun StyledListScope.styledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentText: String,
    enabled: Boolean = onClick != null,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    item { index, count ->
        StyledListItemContent(
            onClick = onClick,
            content = {
                when (design.system) {
                    DesignSystem.Apple -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DesignSystem.Material -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMediumEmphasized,
                        )
                    }
                }
            },
            enabled = enabled,
            index = index,
            count = count,
            orientation = orientation,
            modifier = modifier,
            selected = selected,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            colors = colors
        )
    }
}

@Composable
fun StyledListScope.styledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = onClick != null,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    item { index, count ->
        StyledListItemContent(
            onClick = onClick,
            content = content,
            supportingContent = supportingContent,
            enabled = enabled,
            index = index,
            count = count,
            orientation = orientation,
            modifier = modifier,
            selected = selected,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            colors = colors
        )
    }
}

@Composable
fun StyledListScope.styledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentText: String,
    supportingContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = onClick != null,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    item { index, count ->
        StyledListItemContent(
            onClick = onClick,
            content = {
                when (design.system) {
                    DesignSystem.Apple -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DesignSystem.Material -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMediumEmphasized,
                        )
                    }
                }
            },
            supportingContent = supportingContent,
            enabled = enabled,
            index = index,
            count = count,
            orientation = orientation,
            modifier = modifier,
            selected = selected,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            colors = colors
        )
    }
}

@Composable
fun StyledListScope.styledListItem(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentText: String,
    supportingText: String? = null,
    enabled: Boolean = onClick != null,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current
    item { index, count ->
        StyledListItemContent(
            onClick = onClick,
            content = {
                when (design.system) {
                    DesignSystem.Apple -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DesignSystem.Material -> {
                        Text(
                            text = contentText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            supportingContent = if (supportingText != null) {
                   @Composable {
                        Text(
                            text = supportingText,
                            style = if (design.system == DesignSystem.Apple && orientation == StyledListItemOrientation.Horizontal) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                            // Keep the contrast provided by the selected Material surface.
                            color = if (design.system == DesignSystem.Material) LocalContentColor.current
                                else MaterialTheme.colorScheme.onSurface.copy(0.7f),
                        )
                    }
                } else null,
            enabled = enabled,
            index = index,
            count = count,
            orientation = orientation,
            modifier = modifier,
            selected = selected,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            colors = colors
        )
    }
}

// TODO: get rid of this, Apple dynamically arranges
enum class StyledListItemOrientation{
    Horizontal,
    Vertical
}

@Composable
private fun AppleRowDivider(leading: IntState?, trailing: IntState?) {
    val inset = with(LocalDensity.current) {
        Modifier.padding(start = (leading?.intValue ?: 0).toDp(), end = (trailing?.intValue ?: 0).toDp())
    }
    HorizontalDivider(thickness = 1.dp, color = Color(0x40888888), modifier = inset)
}

@Composable
internal fun StyledListItemContent(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
    content: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    index: Int,
    count: Int,
    orientation: StyledListItemOrientation = StyledListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    colors: ListItemColors = if (onClick == null) {
        ListItemDefaults.segmentedColors().run {
            copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = contentColor,
                disabledSupportingContentColor = supportingContentColor,
                disabledTrailingContentColor = trailingContentColor
            )
        }
    } else ListItemDefaults.segmentedColors().run {
        copy(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = disabledContainerColor
        )
    }
) {
    val design = LocalDesign.current

    val haptics = LocalHapticFeedback.current

    when (design.system) {
        DesignSystem.Apple -> {
            val surfaceColor = colors.containerColor
            val pressedColor = MaterialTheme.colorScheme.surfaceContainerLow

            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val animatedBackgroundColor by animateColorAsState(
                targetValue = if (pressed && enabled) pressedColor else surfaceColor,
                animationSpec = tween(durationMillis = 500)
            )
            val rowSelection = selected
            val rowAction = if (onClick == null) Modifier else Modifier
                .clickable(
                    enabled = enabled,
                    indication = null,
                    interactionSource = interaction
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onClick()
                }
                .semantics { if (rowSelection != null) this.selected = rowSelection }

            val trailingContentDefault: @Composable () -> Unit = {
                if (trailingContent == null) {
                    if (onClick != null) {
                        val iconModifier = Modifier
                            .padding(start = if (supportingContent != null) 6.dp else 0.dp)
                            .size(14.dp)
                        if (selected != null) {
                            val visibility = animateFloatAsState(
                                targetValue = if (selected) 1f else 0f,
                                animationSpec = tween(durationMillis = 300),
                                label = "List selection"
                            )
                            Icon(
                                imageVector = LocalIcons.current.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = iconModifier.graphicsLayer { alpha = visibility.value }
                            )
                        } else {
                            Icon(
                                imageVector = LocalIcons.current.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                modifier = iconModifier
                            )
                        }
                    }
                } else {
                    trailingContent()
                }
            }

            // Only the divider needs measured widths. Margins follow the slots
            // immediately, even when content is added or removed from a reused row.
            val divider = index + 1 != count
            val leadingWidth = if (divider && leadingContent != null) remember { mutableIntStateOf(0) } else null
            val trailingWidth = if (divider && trailingContent != null) remember { mutableIntStateOf(0) } else null

            Column (
                modifier = modifier
                    .background(
                        animatedBackgroundColor,
                        when {
                            (index == 0 && count == 1) -> {
                                RoundedCornerShape(28.dp)
                            }

                            (index == 0) -> {
                                RoundedCornerShape(
                                    topStart = 28.dp,
                                    topEnd = 28.dp,
                                    bottomStart = 0.dp,
                                    bottomEnd = 0.dp
                                )
                            }

                            (index + 1 == count) -> {
                                RoundedCornerShape(
                                    topStart = 0.dp,
                                    topEnd = 0.dp,
                                    bottomStart = 28.dp,
                                    bottomEnd = 28.dp
                                )
                            }

                            else -> {
                                RectangleShape
                            }
                        }
                    )
                    .then(rowAction)
                    .heightIn(min = height)
                    .padding(start = if (leadingContent == null) 16.dp else 8.dp,
                        end = if (trailingContent == null) 16.dp else 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = height)
                        .padding(vertical = if (orientation == StyledListItemOrientation.Vertical) 12.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leadingContent != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = if (leadingWidth == null) Modifier
                                else Modifier.onSizeChanged { leadingWidth.intValue = it.width }
                        ) {
                            leadingContent()
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                    if (orientation == StyledListItemOrientation.Horizontal && supportingContent != null) {
                        // Reserve the actual accessory widths first. Two unweighted
                        // groups keep their natural widths or flow onto separate lines.
                        FlowRow(
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.padding(end = 12.dp)) { content() }
                            Box { supportingContent() }
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.weight(1f)
                        ) {
                            content()
                            if (supportingContent != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                supportingContent()
                            }
                        }
                    }

                    if (trailingContent != null || (onClick != null && (showChevron || selected != null))) {
                        Box(
                            modifier = if (trailingWidth == null) Modifier
                                else Modifier.onSizeChanged { trailingWidth.intValue = it.width }
                        ) {
                            trailingContentDefault()
                        }
                    }
                }
                if (divider) AppleRowDivider(leadingWidth, trailingWidth)
            }
        }

        DesignSystem.Material -> {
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
            val shapes = ListItemDefaults.shapes().copy(
                shape = defaultShape,
                pressedShape = RoundedCornerShape(24.dp),
                selectedShape = RoundedCornerShape(24.dp),
                hoveredShape = RoundedCornerShape(24.dp),
            )
            val item = modifier.heightIn(min = 64.dp)
            val trailing: (@Composable () -> Unit)? = when {
                trailingContent != null -> trailingContent
                onClick == null || selected == false -> null
                selected == true -> ({ Icon(LocalIcons.current.Check, null, Modifier.size(24.dp)) })
                !showChevron -> null
                else -> ({
                    val inset = supportingContent != null && orientation == StyledListItemOrientation.Horizontal
                    Icon(LocalIcons.current.ChevronRight, null, Modifier.size(24.dp).padding(start = if (inset) 6.dp else 0.dp))
                })
            }
            Column {
                // Each overload exposes a different accessibility role. A placeholder
                // onClick or selected=false would turn ordinary rows into radio buttons.
                when {
                    onClick == null -> SegmentedListItem(
                        shapes = shapes, modifier = item, enabled = enabled, colors = colors,
                        leadingContent = leadingContent, trailingContent = trailing,
                        supportingContent = supportingContent, content = content,
                        verticalAlignment = Alignment.CenterVertically
                    )
                    selected == null -> SegmentedListItem(
                        onClick = materialClick(onClick, enabled),
                        shapes = shapes, modifier = item, enabled = enabled, colors = colors,
                        leadingContent = leadingContent, trailingContent = trailing,
                        supportingContent = supportingContent, content = content,
                        verticalAlignment = Alignment.CenterVertically
                    )
                    else -> SegmentedListItem(
                        selected = selected, onClick = materialClick(onClick, enabled),
                        shapes = shapes, modifier = item, enabled = enabled, colors = colors,
                        leadingContent = leadingContent, trailingContent = trailing,
                        supportingContent = supportingContent, content = content,
                        verticalAlignment = Alignment.CenterVertically
                    )
                }
                if (index+1 != count) {
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        }
    }
}
