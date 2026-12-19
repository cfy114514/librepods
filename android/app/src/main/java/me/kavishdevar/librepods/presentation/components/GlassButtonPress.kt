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

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.lens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.utils.inspectDragGestures
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

internal fun HapticFeedback.toggleChanged(checked: Boolean) =
    performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

@Composable
internal fun rememberGlassButtonPress(): GlassButtonPress {
    val scope = rememberCoroutineScope()
    return remember(scope) { GlassButtonPress(scope) }
}

internal fun Modifier.glassPressGestures(press: GlassButtonPress, enabled: Boolean, haptics: HapticFeedback): Modifier =
    pointerInput(press.scope) { press.handleGestures(this, enabled, haptics) }

internal class GlassButtonPress(val scope: CoroutineScope) {
    private val pressure = Animatable(0f)
    private val offset = Animatable(Offset.Zero, Offset.VectorConverter)
    private val pressSpring = spring(0.5f, 300f, 0.001f)
    private val offsetSpring = spring(1f, 300f, Offset.VisibilityThreshold)
    private var origin by mutableStateOf(Offset.Zero)
    val progress get() = pressure.value.fastCoerceIn(0f, 1f)

    private val highlightPaint by lazy(LazyThreadSafetyMode.NONE) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = RuntimeShader("""
                layout(color) uniform half4 color;
                uniform float radius;
                uniform float2 offset;
                half4 main(float2 coord) {
                    float dist = distance(coord, offset);
                    return color * smoothstep(radius, radius * 0.5, dist);
                }
            """)
            shader to ShaderBrush(shader)
        } else null
    }

    fun transform(layer: GraphicsLayerScope, maxScale: Float) = with(layer) {
        val scale = lerp(1f, 1f + maxScale, pressure.value)
        val drag = offset.value
        val limit = size.minDimension
        if (drag == Offset.Zero && limit > 0f) {
            translationX = 0f
            translationY = 0f
            scaleX = scale
            scaleY = scale
            return@with
        }
        translationX = limit * tanh(0.05f * drag.x / limit)
        translationY = limit * tanh(0.05f * drag.y / limit)
        val angle = atan2(drag.y, drag.x)
        val stretchX = 0.1f * abs(cos(angle) * drag.x / size.maxDimension)
        val stretchY = 0.1f * abs(sin(angle) * drag.y / size.maxDimension)
        scaleX = scale + stretchX * (size.width / size.height).fastCoerceAtMost(1f)
        scaleY = scale + stretchY * (size.height / size.width).fastCoerceAtMost(1f)
    }

    fun highlight(canvas: DrawScope) = with(canvas) {
        val amount = progress
        if (amount <= 0f) return@with
        val paint = highlightPaint
        if (paint != null) {
            val (shader, brush) = paint
            drawRect(Color.White.copy(0.1f * amount), blendMode = BlendMode.Plus)
            val position = origin + offset.value
            shader.setColorUniform("color", Color.White.copy(0.15f * amount).toArgb())
            shader.setFloatUniform("radius", size.maxDimension)
            shader.setFloatUniform("offset", position.x.fastCoerceIn(0f, size.width), position.y.fastCoerceIn(0f, size.height))
            drawRect(brush, blendMode = BlendMode.Plus)
        } else {
            drawRect(Color.White.copy(0.25f * amount), blendMode = BlendMode.Plus)
        }
    }

    suspend fun handleGestures(input: PointerInputScope, enabled: Boolean, haptics: HapticFeedback) {
        fun release() {
            if (enabled) scope.launch {
                launch { haptics.performHapticFeedback(HapticFeedbackType.Reject) }
                launch { pressure.animateTo(0f, pressSpring) }
                launch { offset.animateTo(Offset.Zero, offsetSpring) }
            }
        }
        input.inspectDragGestures(
            onDragStart = { down ->
                if (enabled) {
                    origin = down.position
                    scope.launch {
                        launch { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
                        launch { pressure.animateTo(1f, pressSpring) }
                        launch { offset.snapTo(Offset.Zero) }
                    }
                }
            },
            onDragEnd = { release() },
            onDragCancel = ::release,
        ) { _, amount ->
            if (enabled) scope.launch {
                if (amount.getDistanceSquared() > 350) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                offset.snapTo(offset.value + amount)
            }
        }
    }
}

@Composable
internal fun rememberGlassInnerShadow(): GlassInnerShadow {
    val layer = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { 4.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Decal) }
    SideEffect {
        layer.compositingStrategy = CompositingStrategy.Offscreen
        layer.renderEffect = blur
    }
    return remember(layer) { GlassInnerShadow(layer) }
}

internal class GlassInnerShadow(private val layer: GraphicsLayer) {
    private var recordedOutline: Outline? = null
    private var recordedRadius = 0f

    fun draw(canvas: DrawScope, outline: Outline, opacity: Float) = with(canvas) {
        if (opacity <= 0f) return@with
        val radius = 4.dp.toPx()
        val layerSize = size.toIntSize()
        layer.alpha = opacity
        if (outline != recordedOutline || layerSize != layer.size || radius != recordedRadius) {
            layer.record(Density(density, fontScale), layoutDirection, layerSize) {
                drawOutline(outline, Color.Black.copy(0.2f))
                translate(0f, radius) {
                    drawOutline(outline, Color.Transparent, blendMode = BlendMode.Clear)
                }
            }
            recordedOutline = outline
            recordedRadius = radius
        }
        drawLayer(layer)
    }
}

internal fun BackdropEffectScope.buttonLens(progress: Float = 1f) {
    lens(
        refractionHeight = 6.dp.toPx() * progress, refractionAmount = size.height / 2f * progress,
        depthEffect = true, chromaticAberration = true
    )
}
