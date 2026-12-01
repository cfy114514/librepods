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

package me.kavishdevar.librepods.presentation.screens

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.visible
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.EqualizerScale
import me.kavishdevar.librepods.data.NativeEqualizer
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import me.kavishdevar.librepods.presentation.viewmodel.demoState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

// Android Studio renders interactive previews on the desktop JVM, outside the APK.
private object PreviewEqualizerScale : EqualizerScale {
    override fun offset(level: Int, limit: Float) = lerp(limit, -limit, level.toFloat() / 100)
    override fun level(offset: Float, limit: Float) = 100 - ((offset / (2 * limit) + 0.5f) * 100).roundToInt()
    override fun drag(offset: Float, delta: Float, limit: Float) = (offset + delta).coerceIn(-limit, limit)
}

@Composable
private fun equalizerScale(): EqualizerScale =
    if (LocalInspectionMode.current) PreviewEqualizerScale else NativeEqualizer

@Composable
fun EqualizerRoute(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()


    SettingsHost { topPadding, bottomPadding ->
        EqualizerScreen(
            state = state,
            topPadding = topPadding,
            bottomPadding = bottomPadding,
            setCustomEqEnabled = viewModel::setCustomEqEnabled,
            setCustomEq = viewModel::setCustomEq
        )
    }
}

@OptIn(FlowPreview::class)
@Composable
fun EqualizerScreen(
    state: AirPodsUiState,
    topPadding: Dp = 16.dp,
    bottomPadding: Dp = 16.dp,
    setCustomEqEnabled: (Boolean) -> Unit,
    setCustomEq: (Int, Int, Int) -> Unit
) {
    val customEq = state.customEq

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        val height = 200.dp
        val maxOffset = with(LocalDensity.current) { height.toPx() } / 2

        val scale = equalizerScale()
        val offsets = remember(state.customEq) {
            listOf(customEq.low, customEq.mid, customEq.high).map { level ->
                mutableFloatStateOf(scale.offset(level, maxOffset))
            }
        }

        LaunchedEffect(offsets) {
            snapshotFlow { offsets.map { it.floatValue } }
                .debounce(100.milliseconds)
                .collect { (low, mid, high) ->
                    setCustomEq(scale.level(low, maxOffset), scale.level(mid, maxOffset), scale.level(high, maxOffset))
                }
        }

        Spacer(modifier = Modifier.height(topPadding))

        val enabled = customEq.isEnabled()

        ChoiceList(
            listOf(stringResource(R.string.recommended), stringResource(R.string.custom)),
            selected = { (it == 1) == enabled }
        ) { setCustomEqEnabled(it == 1) }

        Spacer(modifier = Modifier.height(12.dp))

        Crossfade (
            customEq.isEnabled()
        ) { visible ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .visible(visible),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                EqualizerCard(
                    lowOffset = offsets[0],
                    midOffset = offsets[1],
                    highOffset = offsets[2]
                )

                val resetButtonEnabled = remember { derivedStateOf { !offsets.all { it.floatValue == 0f } } }

                StyledButton(
                    onClick = {
                        val neutral = scale.offset(50, maxOffset)
                        offsets.forEach { it.floatValue = neutral }
                    },
                    backdrop = rememberLayerBackdrop(),
                    modifier = Modifier.fillMaxWidth(),
                    isInteractive = false,
                    enabled = resetButtonEnabled.value
                ) {
                    Text(
                        text = stringResource(R.string.reset),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(bottomPadding))
    }
}


private val eqColors = listOf(
    Color(0xFFFFA300), Color(0xFFFCE600), Color(0xFF00FAAF), Color(0xFF00FAFF), Color(0xFF00B5FF)
)

@Composable
fun EqualizerCard(
    lowOffset: MutableState<Float>,
    midOffset: MutableState<Float>,
    highOffset: MutableState<Float>
) {
    val scale = equalizerScale()
    val bands = listOf(lowOffset, midOffset, highOffset)
    val height = 200.dp
    val maxOffset = with(LocalDensity.current) { height.toPx() } / 2

    val surface = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(28.dp))
    Column(modifier = surface) {
        val dashColor = if (isSystemInDarkTheme()) Color(0x80AAAAAA) else Color(0x809D9D9D)
        val backdrop = rememberLayerBackdrop()
        Column(modifier = surface) {
            Spacer(modifier = Modifier.height(42.dp))
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                fun colorFromY(y: Float): Color {
                    val position = ((y + maxOffset) / (2f * maxOffset)).coerceIn(0f, 1f) * eqColors.lastIndex
                    val lower = (kotlin.math.ceil(position).toInt() - 1).coerceAtLeast(0)
                    return lerp(eqColors[lower], eqColors[lower + 1], position - lower)
                }

                fun pathBrush(startY: Float, endY: Float): Brush {
                    val stops = Array(21) { index ->
                        val fraction = index / 20f
                        fraction to colorFromY(lerp(startY, endY, fraction))
                    }
                    return Brush.linearGradient(colorStops = stops)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .layerBackdrop(backdrop)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(height)
                            .padding(horizontal = 20.dp)
                    ) {
                        Row(Modifier.fillMaxSize()) {
                            repeat(bands.size) {
                                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                                    val count = (height / 10.dp).toInt()
                                    val width = minOf(0.75.dp.roundToPx().toFloat(), size.width)
                                    val x = ((size.width - width) / 2).roundToInt().toFloat()
                                    val dashHeight = 9.dp.roundToPx()
                                    val spacing = dashHeight + 2.dp.roundToPx()
                                    for (index in 1..count) {
                                        val top = (index - 1) * spacing
                                        if (top >= size.height) break
                                        val pixels = minOf(dashHeight.toFloat(), size.height - top)
                                        val alpha = 1f - 2f * abs(0.5f - index.toFloat() / count)
                                        drawRoundRect(dashColor.copy(alpha), Offset(x, top.toFloat()),
                                            Size(width, pixels), CornerRadius(minOf(width, pixels) / 2))
                                    }
                                }
                            }
                        }

                        val backgroundColor = MaterialTheme.colorScheme.surface

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                        ) {
                            val width = size.width
                            val low = lowOffset.value
                            val mid = midOffset.value
                            val high = highOffset.value

                            fun endSegment(startX: Float, endX: Float, band: Float) {
                                val start = Offset(startX, band + maxOffset)
                                val end = Offset(endX, band + maxOffset)
                                drawLine(backgroundColor, start, end, strokeWidth = 10f)
                                drawLine(colorFromY(band), start, end, strokeWidth = 8f)
                            }

                            fun curve(startX: Float, endX: Float, startBand: Float, endBand: Float) {
                                val startY = startBand + maxOffset
                                val endY = endBand + maxOffset
                                val path = Path().apply {
                                    moveTo(startX, startY)
                                    cubicTo(startX + 108f, startY, endX - 108f, endY, endX, endY)
                                }
                                drawPath(path, backgroundColor, style = Stroke(width = 10f))
                                drawPath(path, pathBrush(startBand, endBand), style = Stroke(width = 8f))
                            }

                            endSegment(0f, width * (1 / 6f), low)
                            curve(width / 6f, width * 0.5f, low, mid)
                            curve(width * 0.5f, width * 5 / 6f, mid, high)
                            endSegment(width * (5 / 6f), width, high)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp, horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (label in listOf("Low", "Mid", "High")) {
                            Text(
                                text = label.uppercase(),
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontFamily = FontFamily(Font(R.font.sf_pro)),
                                    fontWeight = FontWeight.Bold,
                                    color = (if (isSystemInDarkTheme()) Color.White else Color.Black).copy(0.2f),
                                    textAlign = TextAlign.Center
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .padding(horizontal = 20.dp),

                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (band in bands) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                            BandHandle(band, maxOffset, backdrop, scale, ::colorFromY)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BandHandle(
    band: MutableState<Float>,
    maxOffset: Float,
    backdrop: LayerBackdrop,
    scale: EqualizerScale,
    colorFromY: (Float) -> Color
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier.offset { IntOffset(0, band.value.roundToInt()) },
        contentAlignment = Alignment.Center
    ) {
        Crossfade(pressed) { active ->
            val glass = if (active) {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    highlight = { Highlight.Ambient },
                    onDrawSurface = {
                        drawCircle(Color.White.copy(0.2f), radius = size.height)
                        drawCircle(colorFromY(band.value), style = Stroke(2.dp.value), radius = size.height / 2)
                    },
                    effects = { lens(refractionHeight = 32.dp.value, refractionAmount = size.height) }
                )
            } else Modifier
            Box(Modifier.size(96.dp).then(glass))
        }
        Box(
            Modifier.size(18.dp)
                .background(colorFromY(band.value), CircleShape)
                .border(2.5.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        band.value = scale.drag(band.value, delta, maxOffset)
                    },
                    onDragStarted = { pressed = true },
                    onDragStopped = { pressed = false }
                )
        )
    }
}

@Preview(name = "Apple")
@Composable
fun EqualizerScreenPreviewApple() {
    SettingsPreview(material = false) { EqualizerScreen(demoState, setCustomEqEnabled = {}, setCustomEq = { _, _, _ -> }) }
}

@Preview(name = "Material")
@Composable
fun EqualizerScreenPreviewMaterial() {
    SettingsPreview(material = true) {
        var state by remember { mutableStateOf(demoState) }
        EqualizerScreen(
            state = state,
            setCustomEqEnabled = { state = state.copy(customEq = state.customEq.copy(state = if (it) 2 else 1)) },
            setCustomEq = { low, mid, high -> state = state.copy(customEq = state.customEq.copy(low = low, mid = mid, high = high)) }
        )
    }
}
