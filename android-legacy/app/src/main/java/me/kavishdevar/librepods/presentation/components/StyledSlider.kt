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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.Wallpapers.GREEN_DOMINATED_EXAMPLE
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import me.kavishdevar.librepods.presentation.theme.AppleSettingsCardShape
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledSlider(
    label: String? = null,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop = rememberLayerBackdrop(),
    snapPoints: List<Float> = emptyList(),
    snapThreshold: Float = 0.05f,
    startIcon: String? = null,
    endIcon: String? = null,
    startLabel: String? = null,
    endLabel: String? = null,
    independent: Boolean = false,
    description: String? = null,
    enabled: Boolean = true,
    index: Int = 0,
    count: Int = 1
) {
    val material = LocalDesignSystem.current == DesignSystem.Material
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var lastDragValue by remember(enabled, material, valueRange) { mutableStateOf<Float?>(null) }
    val onChange: (Float) -> Unit = change@{ target ->
        if (!enabled) return@change
        if (!material) {
            val previous = lastDragValue ?: value
            for (point in snapPoints) {
                if (crossesSnapPoint(previous, target, point)) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            }
            lastDragValue = target
        }
        onValueChange(snapIfClose(target, snapPoints, snapThreshold))
    }

    val accessible = if (label == null) Modifier else Modifier.semantics { contentDescription = label }
    val titled = material || independent
    if (titled) ListHeading(label, material)
    val shape = if (material) settingsRowShape(index, count) else AppleSettingsCardShape
    val glass = if (!material) Modifier.drawBackdrop(
        backdrop, { shape }, effects = { blur(4.dp.toPx()) }
    ) else Modifier
    val fill = if (material || independent) colors.surface else Color.Transparent
    Column(Modifier.fillMaxWidth().then(glass).background(fill, shape).padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (material && description != null) Text(description, style = MaterialTheme.typography.bodyMedium)
        if (startLabel != null || endLabel != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(startLabel.orEmpty(), style = MaterialTheme.typography.labelSmall)
                Text(endLabel.orEmpty(), style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (startIcon != null) Text(startIcon, fontFamily = sfProFamily)
            if (material) {
                Slider(value, onChange, Modifier.weight(1f).then(accessible), enabled = enabled, valueRange = valueRange)
            } else {
                val sliderColors = SliderDefaults.colors(thumbColor = colors.surface, activeTrackColor = colors.primary)
                Column(Modifier.weight(1f)) {
                    Slider(
                        value, onChange, enabled = enabled, valueRange = valueRange, colors = sliderColors,
                        modifier = accessible.pointerInput(enabled, valueRange) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                lastDragValue = null
                            }
                        },
                        onValueChangeFinished = {
                            val last = lastDragValue
                            lastDragValue = null
                            val selected = last?.let { snapIfClose(it, snapPoints, snapThreshold) } ?: value
                            if (enabled) onValueChange((selected * 100).roundToInt() / 100f)
                        },
                        thumb = {
                            val color = if (enabled) colors.primary else colors.outline
                            Box(Modifier.size(28.dp, 20.dp).background(color, RoundedCornerShape(10.dp)))
                        }
                    )
                    if (snapPoints.isNotEmpty()) {
                        Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(3.dp)) {
                            val span = valueRange.endInclusive - valueRange.start
                            for (point in snapPoints) {
                                val fraction = if (span == 0f) 0f else ((point - valueRange.start) / span).coerceIn(0f, 1f)
                                val position = if (layoutDirection == LayoutDirection.Rtl) 1f - fraction else fraction
                                drawCircle(colors.outline, 1.dp.toPx(), Offset(size.width * position, center.y))
                            }
                        }
                    }
                }
            }
            if (endIcon != null) Text(endIcon, fontFamily = sfProFamily)
        }
    }
    if (material) ListDivider(index, count, material = true)
    if (independent && !material && description != null) {
        Text(description, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
    }
}

private fun crossesSnapPoint(from: Float, to: Float, point: Float) =
    (from < point && to >= point) || point in to..<from

private fun snapIfClose(value: Float, points: List<Float>, threshold: Float = 0.05f): Float {
    val nearest = points.minByOrNull { abs(it - value) } ?: value
    return if (abs(nearest - value) <= threshold) nearest else value
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES, wallpaper = GREEN_DOMINATED_EXAMPLE)
@Composable
fun StyledSliderPreview() {
    val a = remember { mutableFloatStateOf(0.5f) }
    LibrePodsTheme(
        m3eEnabled = true
    ) {
        StyledScaffold(
            title = "test",
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(72.dp))
                for (caption in listOf(null, "Small label")) {
                    StyledSlider(
                        label = caption, description = caption?.let { "This is a somewhat long descriptionRes" },
                        value = a.floatValue, onValueChange = { a.floatValue = it },
                        valueRange = 0f..2f, snapPoints = listOf(1f), snapThreshold = 0.1f,
                        independent = true, startIcon = "A", endIcon = "B"
                    )
                }
            }
        }
    }
}
