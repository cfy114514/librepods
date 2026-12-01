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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.theme.AppleSettingsCardCornerRadius
import me.kavishdevar.librepods.presentation.theme.AppleSettingsCardShape
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.sfProFamily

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
    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material
    Column {
        SettingsCard(title, m3eEnabled, radius = 16.dp, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp), headingPadding = 8.dp) {
            StyledListItemContent(
                name = name,
                onClick = onClick,
                description = description,
                height = height,
                enabled = enabled,
                index = 0,
                count = 1,
                orientation = orientation,
                leadingContent = leadingContent,
                trailingContent = trailingContent
            )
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
        StyledListItemContent(
            name = name,
            onClick = onClick,
            description = description,
            enabled = enabled,
            index = index,
            count = count,
            orientation = orientation,
            modifier = modifier,
            selected = selected,
            leadingContent = leadingContent,
            trailingContent = trailingContent
        )
    }
}

enum class ListItemOrientation{
    Horizontal,
    Vertical
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StyledListItemContent(
    modifier: Modifier = Modifier,
    name: String,
    onClick: (() -> Unit)?,
    description: String? = null,
    height: Dp = 58.dp,
    enabled: Boolean = true,
    index: Int,
    count: Int,
    orientation: ListItemOrientation = ListItemOrientation.Horizontal,
    selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val isDarkTheme = isSystemInDarkTheme()
    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceDimColor = MaterialTheme.colorScheme.surfaceDim
    var backgroundColor by remember { mutableStateOf(surfaceColor) }
    val animatedBackgroundColor by animateColorAsState(targetValue = backgroundColor, animationSpec = tween(durationMillis = 500))
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    when (LocalDesignSystem.current) {
        DesignSystem.Apple -> {
            Column (
                modifier = Modifier
                    .background(
                        animatedBackgroundColor,
                        when {
                            index == 0 && count == 1 -> AppleSettingsCardShape
                            index == 0 -> RoundedCornerShape(topStart = AppleSettingsCardCornerRadius, topEnd = AppleSettingsCardCornerRadius)
                            index == count - 1 -> RoundedCornerShape(bottomStart = AppleSettingsCardCornerRadius, bottomEnd = AppleSettingsCardCornerRadius)
                            else -> RectangleShape
                        }
                    )
                    .pressFeedback(enabled, onPressed = { backgroundColor = if (it) surfaceDimColor else surfaceColor }) {
                        scope.launch { haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }
                        onClick?.invoke()
                    }
                    .heightIn(min = height)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = height)
                        .padding(vertical = if (orientation == ListItemOrientation.Vertical) 12.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leadingContent != null) {
                        leadingContent()
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    val descriptionColor = MaterialTheme.colorScheme.onSurface.copy(if (isDarkTheme) 0.6f else 0.8f)
                    ListText(
                        name, MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurface,
                        description = description.takeIf { orientation == ListItemOrientation.Vertical },
                        descriptionColor = descriptionColor, arrangement = Arrangement.Center
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    if (orientation == ListItemOrientation.Horizontal && description != null) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = descriptionColor
                        )
                    }

                    if (trailingContent != null) trailingContent()
                    else if (onClick != null) AppleListIndicator(selected, description != null)
                }
                ListDivider(index, count, material = false, start = if (leadingContent != null) 12.dp else 0.dp)
            }
        }

        DesignSystem.Material -> {
            Column {
                SegmentedListItem(
                    modifier = modifier.heightIn(min = 64.dp),
                    shapes = segmentedItemShapes(index, count),
                    onClick = onClick ?: {},
                    leadingContent = leadingContent,
                    trailingContent = trailingContent ?: {
                        if (onClick != null) when (selected) {
                            true -> Icon(Icons.Default.Check, contentDescription = null)
                            null -> Icon(Icons.AutoMirrored.Default.KeyboardArrowRight, contentDescription = null)
                            false -> Unit
                        }
                    },
                    supportingContent = {
                        if (description != null) SegmentedText(description, headline = false, bottom = 4.dp)
                    },
                    content = {
                        SegmentedText(name, headline = true, top = 4.dp, bottom = if (description == null) 4.dp else 0.dp)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    colors = if (onClick == null) {
                            ListItemDefaults.segmentedColors().run {
                                copy(
                                    disabledContentColor = contentColor,
                                    disabledSupportingContentColor = supportingContentColor,
                                    disabledTrailingContentColor = trailingContentColor
                                )
                            }
                        } else ListItemDefaults.segmentedColors(),
                    enabled = onClick != null && enabled,
                    selected = selected ?: false
                )
                ListDivider(index, count, material = true)
            }
        }
    }
}

@Composable
private fun AppleListIndicator(selected: Boolean?, hasDescription: Boolean) {
    if (selected == null) {
        Text(
            "􀯻", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(0.6f),
            modifier = Modifier.padding(start = if (hasDescription) 6.dp else 0.dp)
        )
    } else {
        val alpha by animateFloatAsState(if (selected) 1f else 0f, tween(durationMillis = 300))
        Text(
            "􀆅", modifier = Modifier.padding(end = 4.dp),
            style = TextStyle(fontSize = 20.sp, fontFamily = sfProFamily, color = MaterialTheme.colorScheme.primary.copy(alpha = alpha))
        )
    }
}

@Composable
internal fun ListText(
    label: String, style: TextStyle, color: Color,
    description: String?, descriptionColor: Color,
    modifier: Modifier = Modifier, arrangement: Arrangement.Vertical = Arrangement.Top
) {
    Column(modifier, verticalArrangement = arrangement) {
        Text(label, style = style, color = color)
        if (description != null) {
            Spacer(Modifier.height(4.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = descriptionColor)
        }
    }
}

@Composable
internal fun SegmentedText(
    text: String, headline: Boolean, top: Dp = 0.dp, bottom: Dp = 0.dp,
    horizontal: Dp? = null, color: Color = Color.Unspecified
) {
    val verticalPadding = Modifier.padding(top = top, bottom = bottom)
    Text(
        text, color = color,
        style = if (headline) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.bodySmall,
        modifier = if (horizontal == null) verticalPadding else verticalPadding.padding(horizontal = horizontal)
    )
}
