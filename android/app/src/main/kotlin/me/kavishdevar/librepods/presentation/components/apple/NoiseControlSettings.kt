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

package me.kavishdevar.librepods.presentation.components.apple

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import kotlin.math.roundToInt
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.FontFamilyOption
import me.kavishdevar.librepods.data.app.FontSettings
import me.kavishdevar.librepods.data.listeningModeOptions
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.design.glassHighlight
import me.kavishdevar.librepods.presentation.design.glassLens
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel

@Composable
fun NoiseControlSettings(
    modifier: Modifier = Modifier,
    showOffListeningMode: Boolean,
    noiseControlModeValue: Int,
    onNoiseControlModeChanged: (Int) -> Unit,
    adaptiveStrength: Int = 0,
    onAdaptiveStrengthChanged: ((Int) -> Unit)? = null,
    showLabels: Boolean = true,
    supportsAdaptive: Boolean = true
) {
    val modes = remember(showOffListeningMode, supportsAdaptive) {
        listeningModeOptions(showOffListeningMode, supportsAdaptive)
    }
    // A cached report can predate model identification. Don't select a different
    // mode in its place, including while waiting for a command to be confirmed.
    val current = noiseControlModeValue.takeIf { it in modes }
    val material = LocalDesign.current.system == DesignSystem.Material

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = maxWidth
        val stacked = showLabels && needsRows(modes, available / modes.size)
        Column {
            if (material && showLabels) {
                Text(
                    text = stringResource(R.string.listening_mode),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmallEmphasized,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)
                )
            }
            when {
                stacked -> StackedModes(modes, current, material, onNoiseControlModeChanged)
                material -> MaterialModes(modes, current, showLabels, onNoiseControlModeChanged)
                else -> {
                    // Compact controls have no room for a separate strength slider.
                    // Leave the other options at least one touch target wide.
                    val span = if (showLabels || current != 4 || onAdaptiveStrengthChanged == null) 1f
                        else (available / 48.dp - (modes.size - 1)).coerceIn(1f, 3f)
                    AppleModes(
                        modes, current, span, adaptiveStrength.coerceIn(0, 100),
                        onNoiseControlModeChanged, onAdaptiveStrengthChanged,
                        showLabels
                    )
                }
            }
            if (showLabels && !stacked) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp).semantics { hideFromAccessibility() }) {
                    for (mode in modes) {
                        Text(
                            text = stringResource(listeningLabel(mode)),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun needsRows(modes: List<Int>, width: Dp): Boolean {
    if (width < 48.dp) return true
    val measurer = rememberTextMeasurer()
    val cell = Constraints(maxWidth = with(LocalDensity.current) { width.toPx().toInt() })
    val style = MaterialTheme.typography.labelSmall
    // Android scales small and large text differently. Measure the real labels.
    for (mode in modes) {
        val label = stringResource(listeningLabel(mode))
        if (measurer.measure(label, style, maxLines = 2, constraints = cell).hasVisualOverflow) return true
    }
    return false
}

@Composable
private fun ModeIcon(mode: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(
        painter = painterResource(listeningIcon(mode)),
        contentDescription = null,
        modifier = modifier.size(36.dp),
        tint = tint
    )
}

/** In compact panes with enlarged text, the whole label is also a touch target. */
@Composable
private fun StackedModes(modes: List<Int>, current: Int?, material: Boolean, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(if (material) 24.dp else 16.dp)).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(if (material) 2.dp else 0.dp)
    ) {
        for (mode in modes) {
            val label = stringResource(listeningLabel(mode))
            val checked = mode == current
            if (material) {
                ToggleButton(
                    checked = checked,
                    onCheckedChange = { if (it) choose(mode) },
                    colors = ToggleButtonDefaults.colors(containerColor = colors.surfaceContainerHigh),
                    shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
                ) {
                    ModeRowContent(mode, label, checked)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(if (checked) colors.primaryContainer else colors.surfaceContainerHigh)
                        .selectable(checked, role = Role.RadioButton) { if (!checked) choose(mode) }
                        .semantics { contentDescription = label }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModeRowContent(mode, label, checked)
                }
            }
        }
    }
}

@Composable
private fun RowScope.ModeRowContent(mode: Int, label: String, checked: Boolean) {
    ModeIcon(mode, Modifier.size(32.dp))
    Text(
        label, Modifier.weight(1f).padding(horizontal = 8.dp),
        style = MaterialTheme.typography.bodyMedium.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)
    )
    if (checked) Icon(LocalIcons.current.Check, contentDescription = null, modifier = Modifier.size(20.dp))
}

@Composable
private fun MaterialModes(modes: List<Int>, current: Int?, showLabels: Boolean, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically
    ) {
        modes.forEachIndexed { index, mode ->
            val label = stringResource(listeningLabel(mode))
            ToggleButton(
                checked = current == mode,
                onCheckedChange = { if (it) choose(mode) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = if (showLabels) colors.surfaceContainerHigh else colors.surfaceContainerLow
                ),
                contentPadding = PaddingValues(4.dp),
                modifier = Modifier.weight(1f).height(52.dp).semantics { contentDescription = label }
            ) {
                ModeIcon(mode)
            }
        }
    }
}

// Use logical slots throughout. Only the input and the translated thumb need
// converting to physical coordinates. Adaptive is the only variable-width slot.
private class ModeTrack(val modes: List<Int>, val span: Float) {
    val size = modes.size - 1 + span
    private val adaptive = modes.indexOf(4)
    private val travel = span - 1f

    fun offset(mode: Int, level: Int): Float = when {
        mode == 4 -> adaptive + travel * level / 100f
        mode == modes.last() -> size - 1f
        else -> modes.indexOf(mode).toFloat()
    }

    fun modeAt(position: Float): Int = when {
        position >= size - 1f -> modes.last()
        position >= adaptive && adaptive >= 0 -> 4
        else -> modes[position.toInt().coerceIn(modes.indices)]
    }

    fun levelAt(position: Float): Int =
        ((position - adaptive - 0.5f) * 100f / travel).roundToInt().coerceIn(0, 100)

    fun at(x: Float, width: Int, rtl: Boolean): Float {
        val fraction = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        return size * if (rtl) 1f - fraction else fraction
    }
}

@Composable
private fun AppleModes(
    modes: List<Int>,
    current: Int?,
    span: Float,
    strength: Int,
    onChoose: (Int) -> Unit,
    onLevel: ((Int) -> Unit)?,
    showLabels: Boolean
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme
    val backdrop = rememberLayerBackdrop()
    val glass = LocalGlassEffects.current
    val track = remember(modes, span) { ModeTrack(modes, span) }
    val choose by rememberUpdatedState(onChoose)
    val changeLevel by rememberUpdatedState(onLevel)
    val level by rememberUpdatedState(strength)
    var finger by remember(track, current, rtl) { mutableStateOf<Float?>(null) }
    val shape = RoundedCornerShape(percent = 100)
    val underThumb = finger?.let(track::modeAt) ?: current

    fun adjust(next: Int) {
        if (next != level) changeLevel?.invoke(next)
    }

    val drag = if (current == null) Modifier else Modifier.pointerInput(track, current, rtl) {
        detectHorizontalDragGestures(
            onDragCancel = { finger = null },
            onDragEnd = {
                // A preview must not send each mode along the path to the accessory.
                finger?.let { position ->
                    val target = track.modeAt(position)
                    if (target != current) choose(target)
                    else if (target == 4 && span > 1f) adjust(track.levelAt(position))
                }
                finger = null
            }
        ) { change, _ ->
            change.consume()
            finger = track.at(change.position.x, size.width, rtl)
        }
    }

    Box(
        modifier = Modifier.fillMaxWidth()
            .then(if (showLabels) Modifier.height(60.dp) else Modifier.fillMaxHeight())
            .then(drag)
    ) {
        Row(
            Modifier.matchParentSize().layerBackdrop(backdrop).clip(shape)
                .background(if (showLabels) colors.surfaceContainerHigh else colors.surfaceContainerLow)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (mode in modes) {
                val label = stringResource(listeningLabel(mode))
                val active = current == mode
                val slot = Modifier.weight(if (mode == 4) span else 1f).fillMaxHeight()
                    .semantics { contentDescription = label }
                if (mode == 4 && active && span > 1f) {
                    Row(
                        modifier = slot.background(colors.surfaceBright, shape)
                            .semantics {
                                selected = true
                                progressBarRangeInfo = ProgressBarRangeInfo(strength.toFloat(), 0f..100f)
                                setProgress { value ->
                                    if (!value.isFinite()) return@setProgress false
                                    val next = value.roundToInt().coerceIn(0, 100)
                                    if (next == level) return@setProgress false
                                    adjust(next)
                                    true
                                }
                            }
                            .focusable()
                            .pointerInput(track, rtl) {
                                detectTapGestures { tap ->
                                    val at = track.at(tap.x, size.width, rtl) * span / track.size
                                    adjust(track.levelAt(modes.indexOf(4) + at))
                                }
                            }
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(LocalIcons.current.CircleDotted, null, Modifier.size(16.dp), tint = colors.onSurface)
                        Icon(LocalIcons.current.Circle, null, Modifier.size(16.dp), tint = colors.onSurface)
                    }
                } else {
                    Box(
                        modifier = slot.selectable(active, role = Role.RadioButton) { if (!active) choose(mode) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (mode != underThumb) ModeIcon(mode, tint = colors.onSurface)
                    }
                }
            }
        }

        if (current != null) {
            val preview = finger
            val left = preview?.minus(0.5f)?.coerceIn(0f, track.size - 1f)
            val offset by animateFloatAsState(
                targetValue = left ?: track.offset(current, strength),
                animationSpec = if (preview == null) spring() else snap(),
                label = "listening mode position"
            )
            val scale by animateFloatAsState(if (preview == null) 1f else 1.08f, label = "thumb scale")
            Box(
                modifier = Modifier
                    .fillMaxWidth(1f / track.size).fillMaxHeight()
                    .graphicsLayer {
                        translationX = (if (rtl) -1f else 1f) * offset.coerceIn(0f, track.size - 1f) * size.width
                        scaleX = scale
                        scaleY = scale
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        highlight = { glassHighlight(glass) },
                        shape = { shape },
                        effects = {
                            if (glass) glassLens(
                                refractionHeight = 12.dp.toPx(), refractionAmount = 36.dp.toPx(),
                                depthEffect = true, chromaticAberration = true
                            )
                        },
                    )
                    .background(colors.primary.copy(alpha = if (glass) 0.08f else 0.16f), shape),
                contentAlignment = Alignment.Center
            ) {
                if (preview == null) {
                    AnimatedContent(current, label = "listening mode") { ModeIcon(it, tint = colors.primary) }
                } else {
                    ModeIcon(track.modeAt(preview), tint = colors.primary)
                }
            }
        }
    }
}

@Preview
@Composable
fun NoiseControlSettingsPreview() {
    var showOff by remember { mutableStateOf(true) }
    var mode by remember { mutableIntStateOf(4) }
    var strength by remember { mutableIntStateOf(30) }
    LibrePodsTheme(
        darkTheme = true,
        design = Design(system = DesignSystem.Apple),
        fontSettings = FontSettings(fontFamilyOption = FontFamilyOption.Inter)
    ) {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(vertical = 32.dp, horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            NoiseControlSettings(
                showOffListeningMode = showOff,
                noiseControlModeValue = mode,
                onNoiseControlModeChanged = { mode = it }
            )
            NoiseControlSettings(
                Modifier.height(64.dp), showOff, mode, { mode = it },
                strength, { strength = it }, showLabels = false
            )
            StyledButton(onClick = { showOff = !showOff }) {
                Text("Allow Off ($showOff)", color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
