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

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
internal fun VerticalVolumeSlider(level: Int, maxVolume: Int, height: Dp, onVolumeChange: (Int) -> Unit) {
    val displayFraction = level.toFloat() / maxVolume
    var dragging by remember { mutableStateOf(false) }
    var raw by remember { mutableFloatStateOf(displayFraction) }
    var lastSent by remember { mutableStateOf<Int?>(null) }
    val write by rememberUpdatedState(onVolumeChange)
    val measuredHeight = with(LocalDensity.current) { height.toPx() }
    val current = (if (dragging) raw else displayFraction).coerceIn(0f, 1f)
    val fill by animateFloatAsState(current, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium), label = "Volume")
    val over = if (dragging) ((raw - current) * 2f).coerceIn(-1f, 1f) else 0f
    val stretch by animateFloatAsState(over, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "Stretch")
    val magnitude = abs(stretch)
    val addedHeight = height * min(0.15f, magnitude * 0.3f)
    val width = 145.dp * (1f - magnitude * 0.3f).coerceAtLeast(0.875f)
    val radius = 48.dp * (1f + maxOf(0.5f, magnitude))
    var keyboardLevel by remember(level, maxVolume) { mutableIntStateOf(level) }
    val position = (current * maxVolume).roundToInt()
    val label = stringResource(R.string.volume_control)
    LaunchedEffect(displayFraction, maxVolume) {
        if (dragging && (displayFraction * maxVolume).roundToInt() != lastSent) lastSent = null
    }

    Box(
        Modifier.size(width, height + addedHeight)
            .offset(y = if (magnitude > 0.001f) addedHeight * (-sign(stretch) * 0.25f) else 0.dp)
            .clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..maxVolume.toFloat(), (maxVolume - 1).coerceAtLeast(0))
                setProgress { next ->
                    if (next.isFinite()) write(next.roundToInt().coerceIn(0, maxVolume))
                    next.isFinite()
                }
            }
            .onKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionUp, Key.DirectionRight -> 1
                    Key.DirectionDown, Key.DirectionLeft -> -1
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    keyboardLevel = (keyboardLevel + delta).coerceIn(0, maxVolume)
                    write(keyboardLevel)
                }
                true
            }.focusable()
            .pointerInput(maxVolume) {
                detectTapGestures { point ->
                    raw = 1f - (point.y / size.height).coerceIn(0f, 1f)
                    write((raw * maxVolume).roundToInt())
                }
            }
            .draggable(
                state = rememberDraggableState { delta ->
                    raw -= delta / measuredHeight
                    val value = (raw.coerceIn(0f, 1f) * maxVolume).roundToInt()
                    if (value != lastSent) {
                        lastSent = value
                        write(value)
                    }
                },
                orientation = Orientation.Vertical,
                onDragStarted = { raw = displayFraction; lastSent = null; dragging = true },
                onDragStopped = { dragging = false; lastSent = null }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(fill).background(MaterialTheme.colorScheme.primary))
    }
}
