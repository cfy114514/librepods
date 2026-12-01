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
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.Wallpapers.GREEN_DOMINATED_EXAMPLE
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.presentation.theme.AppleSettingsCardShape
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.appleColors
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.utils.inspectDragGestures
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun rememberMomentumAnimation(
    maxScale: Float,
    progressAnimationSpec: FiniteAnimationSpec<Float> =
        spring(1f, 1000f, 0.01f),
    velocityAnimationSpec: FiniteAnimationSpec<Float> =
        spring(0.5f, 250f, 5f),
    scaleXAnimationSpec: FiniteAnimationSpec<Float> =
        spring(0.4f, 400f, 0.01f),
    scaleYAnimationSpec: FiniteAnimationSpec<Float> =
        spring(0.6f, 400f, 0.01f)
): MomentumAnimation {
    val animationScope = rememberCoroutineScope()
    return remember(
        maxScale,
        animationScope,
        progressAnimationSpec,
        velocityAnimationSpec,
        scaleXAnimationSpec,
        scaleYAnimationSpec
    ) {
        MomentumAnimation(
            maxScale = maxScale,
            animationScope = animationScope,
            progressAnimationSpec = progressAnimationSpec,
            velocityAnimationSpec = velocityAnimationSpec,
            scaleXAnimationSpec = scaleXAnimationSpec,
            scaleYAnimationSpec = scaleYAnimationSpec
        )
    }
}

class MomentumAnimation(
    val maxScale: Float,
    private val animationScope: CoroutineScope,
    private val progressAnimationSpec: FiniteAnimationSpec<Float>,
    private val velocityAnimationSpec: FiniteAnimationSpec<Float>,
    private val scaleXAnimationSpec: FiniteAnimationSpec<Float>,
    private val scaleYAnimationSpec: FiniteAnimationSpec<Float>
) {

    private val velocityTracker = VelocityTracker()

    private val progressAnimation = Animatable(0f)
    private val velocityAnimation = Animatable(0f)
    private val scaleXAnimation = Animatable(1f)
    private val scaleYAnimation = Animatable(1f)

    val progress: Float get() = progressAnimation.value
    val velocity: Float get() = velocityAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value

    var isDragging: Boolean by mutableStateOf(false)
        private set

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = {
                isDragging = true
                velocityTracker.resetTracking()
                startPressingAnimation()
            },
            onDragEnd = ::finishDrag,
            onDragCancel = { finishDrag() }
        ) { change, _ ->
            isDragging = true
            velocityTracker.addPointerInputChange(change)
            val velocity = velocityTracker.calculateVelocity()
            updateVelocity(velocity)
        }
    }

    private fun updateVelocity(velocity: Velocity) {
        animationScope.launch { velocityAnimation.animateTo(velocity.x, velocityAnimationSpec) }
    }

    private fun finishDrag(change: PointerInputChange? = null) {
        isDragging = false
        if (change != null) {
            updateVelocity(velocityTracker.calculateVelocity())
            velocityTracker.addPointerInputChange(change)
        }
        velocityTracker.resetTracking()
        endPressingAnimation()
        animationScope.launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
    }

    fun startPressingAnimation() = animatePress(1f, maxScale)
    fun endPressingAnimation() = animatePress(0f, 1f)

    private fun animatePress(target: Float, scale: Float) {
        animationScope.launch {
            launch { progressAnimation.animateTo(target, progressAnimationSpec) }
            launch { scaleXAnimation.animateTo(scale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(scale, scaleYAnimationSpec) }
        }
    }
}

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
    fun selectNearSnapPoint(target: Float) = onValueChange(snapIfClose(target, snapPoints, snapThreshold))
    when (LocalDesignSystem.current) {
        DesignSystem.Material -> {

            Column {
                ListHeading(label, material = true)
                SegmentedListItem(
                    shapes = segmentedItemShapes(index, count),
                    onClick = {}, enabled = enabled, modifier = Modifier.heightIn(min = 58.dp),
                    content = {
                        Column(Modifier.fillMaxWidth()) {
                            description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            if (startLabel != null || endLabel != null) Row(Modifier.fillMaxWidth()) {
                                startLabel?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                                Spacer(Modifier.weight(1f))
                                endLabel?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    },
                    supportingContent = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            startIcon?.let {
                                Text(it, fontFamily = sfProFamily)
                                Spacer(Modifier.width(12.dp))
                            }
                            Slider(
                                modifier = Modifier.weight(1f), value = value, valueRange = valueRange,
                                enabled = enabled, onValueChange = ::selectNearSnapPoint
                            )
                            endIcon?.let {
                                Spacer(Modifier.width(12.dp))
                                Text(it, fontFamily = sfProFamily)
                            }
                        }
                    }
                )
                ListDivider(index, count, material = true)
            }
        }

        DesignSystem.Apple -> {
            val isDarkTheme = isSystemInDarkTheme()
            val colors = appleColors(isDarkTheme)
            val trackColor =
                if (isDarkTheme) Color(0xFF787880).copy(0.36f)
                else Color(0xFF787878).copy(0.2f)
            val accentColor = if (enabled) colors.primary else trackColor

            fun fractionOf(point: Float) =
                ((point - valueRange.start) / (valueRange.endInclusive - valueRange.start)).fastCoerceIn(0f, 1f)
            val fraction = fractionOf(value)

            val sliderBackdrop = rememberLayerBackdrop()
            val track = remember { SliderTrack() }
            val hasIcons = startIcon != null || endIcon != null
            val hasLabels = startLabel != null || endLabel != null
            val density = LocalDensity.current
            val haptics = LocalHapticFeedback.current
            var lastDragValue by remember { mutableFloatStateOf(value) }

            val momentumAnimation = rememberMomentumAnimation(maxScale = 1.5f)

            fun dragBy(delta: Float) {
                if (track.width <= 0f) return
                val position = fraction + delta / track.width
                val target = lerp(valueRange.start, valueRange.endInclusive, position)
                    .fastCoerceIn(valueRange.start, valueRange.endInclusive)
                for (point in snapPoints) {
                    if (crossesSnapPoint(lastDragValue, target, point)) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }
                lastDragValue = target
                selectNearSnapPoint(target)
            }

            val content = @Composable {
                Box(
                    Modifier
                        .fillMaxWidth(if (hasIcons) 1f else 0.95f)
                ) {
                    Box(
                        Modifier
                            .padding(vertical = 4.dp)
                            .layerBackdrop(sliderBackdrop)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(1f)
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (hasLabels) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, color = colors.onSurface, fontFamily = sfProFamily)
                                    Text(startLabel.orEmpty(), style = style)
                                    Text(endLabel.orEmpty(), style = style)
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .then(
                                        if (hasIcons) Modifier else Modifier.padding(horizontal = 8.dp)
                                    ),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                                ) {
                                    val iconStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, color = accentColor, fontFamily = sfProFamily)
                                    val iconPadding = Modifier.padding(horizontal = 12.dp)
                                    if (startIcon != null) {
                                        Text(startIcon, style = iconStyle, modifier = iconPadding.onGloballyPositioned {
                                            track.leadingIconWidth = it.size.width.toFloat()
                                        })
                                    }
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .onSizeChanged {
                                                track.width = it.width.toFloat()
                                            }
                                            .onGloballyPositioned {
                                                track.centerY =
                                                    it.positionInParent().y + it.size.height / 2f
                                            }
                                    ) {
                                        val shape = Modifier.clip(RoundedCornerShape(28.dp))
                                        Box(shape.background(trackColor).height(6.dp).fillMaxWidth())
                                        Box(shape.background(accentColor).height(6.dp).layout { measurable, constraints ->
                                            val child = measurable.measure(constraints)
                                            val width = (fraction * constraints.maxWidth).fastRoundToInt()
                                            layout(width, child.height) { child.place(0, 0) }
                                        })
                                    }
                                    if (endIcon != null) Text(endIcon, style = iconStyle, modifier = iconPadding)
                                }
                                if (snapPoints.isNotEmpty() && startLabel != null && endLabel != null) Spacer(
                                    modifier = Modifier.height(4.dp)
                                )
                                if (snapPoints.isNotEmpty()) {
                                    val width = track.width - with(density) {
                                        if (startIcon != null && endIcon != null) 6.dp.toPx() * 2 else 22.dp.toPx()
                                    }
                                    val offset = with(density) {
                                        if (startIcon != null) track.leadingIconWidth + 34.dp.toPx() else 14.dp.toPx()
                                    }
                                    Box(Modifier.fillMaxWidth()) {
                                        snapPoints.forEach { point ->
                                            val position = offset + fractionOf(point) * width
                                            Box(Modifier.graphicsLayer { translationX = position - 4.dp.toPx() }
                                                .size(2.dp).background(trackColor, CircleShape))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val thumb = if (enabled) {
                        Modifier.draggable(
                            rememberDraggableState(::dragBy), Orientation.Horizontal,
                            startDragImmediately = true,
                            onDragStarted = { lastDragValue = value },
                            onDragStopped = { onValueChange((value * 100).roundToInt() / 100f) }
                        ).glassThumb(rememberCombinedBackdrop(backdrop, sliderBackdrop), momentumAnimation)
                    } else Modifier.background(trackColor, RoundedCornerShape(28.dp))

                    Box(Modifier.graphicsLayer {
                        val start = with(density) {
                            if (startIcon != null) track.leadingIconWidth + 24.dp.toPx() else 8.dp.toPx()
                        }
                        translationX = track.thumbX(fraction, start, size.width)
                        translationY = if (hasLabels) {
                            track.centerY + with(density) { 26.dp.toPx() } + size.height / 2f
                        } else {
                            track.centerY + with(density) { 8.dp.toPx() }
                        }
                    }.then(thumb).size(40.dp, 24.dp))
                }
            }

            if (independent) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    SliderCaption(label, 14.sp, FontWeight.Bold, colors.onSurface)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surface, AppleSettingsCardShape)
                            .padding(horizontal = 8.dp, vertical = 0.dp)
                            .heightIn(min = 58.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        content()
                    }

                    SliderCaption(description, 12.sp, FontWeight.Light, colors.onSurface)
                }
            } else {
                if (label != null) Log.w(
                    "StyledSlider",
                    "Label is ignored when independent is false"
                )
                if (description != null) Log.w(
                    "StyledSlider",
                    "Description is ignored when independent is false"
                )
                content()
            }
        }
    }
}

private class SliderTrack {
    var width by mutableFloatStateOf(0f)
    var centerY by mutableFloatStateOf(0f)
    var leadingIconWidth by mutableFloatStateOf(0f)

    fun thumbX(fraction: Float, start: Float, thumbWidth: Float): Float =
        (start + fraction * width - thumbWidth / 2f)
            .fastCoerceIn(start - thumbWidth / 4f, start + width - thumbWidth * 3f / 4f)
}

private fun crossesSnapPoint(from: Float, to: Float, point: Float) =
    (from < point && to >= point) || point in to..<from

private fun Modifier.glassThumb(backdrop: Backdrop, motion: MomentumAnimation): Modifier =
    then(motion.modifier).drawBackdrop(
        backdrop, { RoundedCornerShape(28.dp) },
        highlight = { Highlight.Ambient.copy(alpha = motion.progress) },
        shadow = { thumbShadow },
        innerShadow = { InnerShadow(radius = 4.dp * motion.progress, alpha = motion.progress) },
        layerBlock = {
            val velocity = motion.velocity / 5000f
            scaleX = motion.scaleX / (1f - (velocity * 0.75f).fastCoerceIn(-0.15f, 0.15f))
            scaleY = motion.scaleY * (1f - (velocity * 0.25f).fastCoerceIn(-0.15f, 0.15f))
        },
        onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - motion.progress)) },
        effects = {
            val progress = motion.progress
            blur(8.dp.toPx() * (1f - progress))
            buttonLens(progress)
        }
    )

@Composable
private fun SliderCaption(text: String?, size: TextUnit, weight: FontWeight, color: Color) {
    if (text != null) Text(
        text, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
        style = TextStyle(fontSize = size, fontWeight = weight, color = color.copy(alpha = 0.6f), fontFamily = sfProFamily)
    )
}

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
