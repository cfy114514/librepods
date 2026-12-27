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

import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.design.glassHighlight
import android.content.res.Configuration
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import me.kavishdevar.librepods.presentation.design.glassLens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons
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
            onDragEnd = { change ->
                isDragging = false
                val velocity = velocityTracker.calculateVelocity()
                updateVelocity(velocity)
                velocityTracker.addPointerInputChange(change)
                velocityTracker.resetTracking()
                endPressingAnimation()
                settleVelocity()
            },
            onDragCancel = {
                isDragging = false
                velocityTracker.resetTracking()
                endPressingAnimation()
                settleVelocity()
            }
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

    private fun settleVelocity() {
        animationScope.launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
    }

    fun startPressingAnimation() {
        animationScope.launch {
            launch { progressAnimation.animateTo(1f, progressAnimationSpec) }
            launch { scaleXAnimation.animateTo(maxScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(maxScale, scaleYAnimationSpec) }
        }
    }

    fun endPressingAnimation() {
        animationScope.launch {
            launch { progressAnimation.animateTo(0f, progressAnimationSpec) }
            launch { scaleXAnimation.animateTo(1f, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(1f, scaleYAnimationSpec) }
        }
    }
}

@Composable
private fun SliderEndpoints(
    start: String?,
    end: String?,
    modifier: Modifier = Modifier,
    material: Boolean = false
) {
    val style = if (material) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    val color = if (material) Color.Unspecified else MaterialTheme.colorScheme.onSurface
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (start != null) Text(start, Modifier.weight(1f), color = color, style = style)
        if (end != null) Text(end, Modifier.weight(1f), color = color, style = style, textAlign = TextAlign.End)
    }
}

@Composable
fun StyledSlider(
    label: String? = null,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    backdrop: Backdrop? = null,
    snapPoints: List<Float> = emptyList(),
    snapThreshold: Float = 0.05f,
    startImageVector: ImageVector? = null,
    endImageVector: ImageVector? = null,
    startLabel: String? = null,
    endLabel: String? = null,
    independent: Boolean = false,
    description: String? = null,
    enabled: Boolean = true,
    index: Int = 0,
    count: Int = 1,
    colors: ListItemColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
    progressDescription: String? = null
) {
    val design = LocalDesign.current

    when (design.system) {
        DesignSystem.Material -> {
            val haptics = LocalHapticFeedback.current
            val ticks = remember(snapPoints) { SliderTicks(snapPoints, value) }
            SideEffect { ticks.value = value }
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

            Column {
                label?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmallEmphasized,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .padding(top = 4.dp, bottom = 12.dp)
                    )
                }
                SegmentedListItem(
                    shapes = ListItemDefaults.shapes().copy(
                        shape = defaultShape,
                        pressedShape = RoundedCornerShape(24.dp),
                        selectedShape = RoundedCornerShape(24.dp),
                        hoveredShape = RoundedCornerShape(24.dp),
                    ),
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 58.dp),
                    content = {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            description?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }

                            if (startLabel != null || endLabel != null) {
                                SliderEndpoints(startLabel, endLabel, material = true)
                            }
                        }
                    },
                    supportingContent = {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                startImageVector?.let {
                                    Icon(
                                        imageVector = it,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }

                                Slider(
                                    modifier = Modifier.weight(1f).semantics {
                                        if (!label.isNullOrBlank()) contentDescription = label
                                        if (progressDescription != null) stateDescription = progressDescription
                                    },
                                    value = value,
                                    onValueChange = { newValue ->
                                        val snapped =
                                            if (snapPoints.isNotEmpty()) {
                                                snapIfClose(
                                                    newValue,
                                                    snapPoints,
                                                    snapThreshold
                                                )
                                            } else {
                                                newValue
                                            }

                                        if (enabled && snapPoints.isNotEmpty() && ticks.move(snapped)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        }
                                        onValueChange(snapped)
                                    },
                                    valueRange = valueRange,
                                    enabled = enabled
                                )

                                endImageVector?.let {
                                    Spacer(Modifier.width(12.dp))
                                    Icon(
                                        imageVector = it,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    },
                    colors = colors
                )

                if (index + 1 != count) {
                    Spacer(
                        modifier = Modifier.height(2.dp)
                    )
                }
            }
        }

        DesignSystem.Apple -> {
            val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            val trackColor =
                if (isDarkTheme) Color(0xFF787880).copy(0.36f)
                else Color(0xFF787878).copy(0.2f)
            val accentColor =
                if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    trackColor
                }

            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            // Row and Box already mirror start alignment. Layer translations and pointer
            // deltas are physical pixels, so mirror only those, once.
            val direction = if (rtl) -1f else 1f
            val span = valueRange.endInclusive - valueRange.start
            val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f

            val sliderBackdrop = rememberLayerBackdrop()
            val trackWidthState = remember { mutableFloatStateOf(0f) }
            val thumb = if (enabled && span > 0f) {
                val background = if (backdrop == null) sliderBackdrop else rememberCombinedBackdrop(backdrop, sliderBackdrop)
                Modifier
                    .sliderDrag(value, valueRange, trackWidthState, snapPoints, snapThreshold, onValueChange)
                    .sliderThumb(background)
            } else Modifier.background(trackColor, RoundedCornerShape(28.dp))

            val content = @Composable {
                Column(
                    Modifier
                        .fillMaxWidth(if (startImageVector == null && endImageVector == null) 0.95f else 1f)
                        .semantics {
                            if (!label.isNullOrBlank()) contentDescription = label
                            if (progressDescription != null) stateDescription = progressDescription
                            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange)
                            if (!enabled || span <= 0f) disabled()
                            else setProgress { requested ->
                                if (!requested.isFinite()) return@setProgress false
                                val next = snapIfClose(requested.coerceIn(valueRange), snapPoints, snapThreshold)
                                if (next == value) return@setProgress false
                                onValueChange(next)
                                true
                            }
                        }
                        .padding(vertical = 12.dp)
                ) {
                    if (startLabel != null || endLabel != null) {
                        SliderEndpoints(startLabel, endLabel, modifier = Modifier.padding(horizontal = 8.dp))
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().then(
                            if (startImageVector == null && endImageVector == null) Modifier.padding(horizontal = 8.dp)
                            else Modifier
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        startImageVector?.let {
                            Icon(it, contentDescription = null, tint = accentColor,
                                modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
                        }
                        // Place both children in the actual space between the icons. Text can wrap,
                        // change size or disappear without moving the thumb relative to its track.
                        Box(
                            Modifier.weight(1f).onSizeChanged { trackWidthState.floatValue = it.width.toFloat() },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .layerBackdrop(sliderBackdrop)
                                    .drawBehind {
                                        val radius = 3.dp.toPx()
                                        val corner = CornerRadius(radius)
                                        val top = center.y - radius
                                        drawRoundRect(trackColor, Offset(0f, top), Size(size.width, 2 * radius), corner)
                                        val width = size.width * fraction
                                        if (width > 0f) {
                                            val x = if (rtl) size.width - width else 0f
                                            drawRoundRect(accentColor, Offset(x, top), Size(width, 2 * radius), corner)
                                        }
                                        val dot = 1.dp.toPx()
                                        for (point in snapPoints) {
                                            if (point !in valueRange || span <= 0f) continue
                                            val at = (point - valueRange.start) / span
                                            val x = (if (rtl) 1f - at else at) * (size.width - 2 * dot) + dot
                                            drawCircle(trackColor, dot, Offset(x, size.height - dot))
                                        }
                                    }
                            )
                            Box(
                                Modifier
                                    .graphicsLayer {
                                        val inset = size.width / 4f
                                        val travel = (trackWidthState.floatValue - 2 * inset).coerceAtLeast(0f)
                                        val center = (fraction * trackWidthState.floatValue).coerceIn(inset, inset + travel)
                                        translationX = direction * (center - size.width / 2f)
                                    }
                                    .then(thumb)
                                    .size(40.dp, 24.dp)
                            )
                        }
                        endImageVector?.let {
                            Icon(it, contentDescription = null, tint = accentColor,
                                modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
                        }
                    }
                }
            }

            if (independent) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (label != null) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.containerColor, RoundedCornerShape(28.dp))
                            .padding(horizontal = 8.dp, vertical = 0.dp)
                            .heightIn(min = 58.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        content()
                    }

                    if (description != null) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Light),
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            modifier = Modifier
                                .padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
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

@Composable
private fun Modifier.sliderDrag(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    trackWidth: FloatState,
    snapPoints: List<Float>,
    snapThreshold: Float,
    onValueChange: (Float) -> Unit
): Modifier {
    val haptics = LocalHapticFeedback.current
    val ticks = remember(snapPoints) { SliderTicks(snapPoints, value) }
    var lastValue by remember { mutableFloatStateOf(value) }
    return draggable(
        state = rememberDraggableState { delta ->
            val width = trackWidth.floatValue
            if (width <= 0f) return@rememberDraggableState
            // Keep the unsnapped value across deltas, including several in one frame.
            val span = range.endInclusive - range.start
            lastValue = (lastValue + span * delta / width).coerceIn(range)
            val next = snapIfClose(lastValue, snapPoints, snapThreshold).coerceIn(range)
            if (snapPoints.isNotEmpty() && ticks.move(next)) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            onValueChange(next)
        },
        orientation = Orientation.Horizontal,
        reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
        startDragImmediately = true,
        onDragStarted = {
            lastValue = value
            ticks.value = value
        },
        onDragStopped = {
            val final = snapIfClose(lastValue, snapPoints, snapThreshold).coerceIn(range)
            val rounded = ((final * 100).roundToInt() / 100f).coerceIn(range)
            if (rounded != final) onValueChange(rounded)
        }
    )
}

@Composable
private fun Modifier.sliderThumb(backdrop: Backdrop): Modifier {
    val glassEnabled = LocalGlassEffects.current
    val motion = rememberMomentumAnimation(maxScale = 1.5f)
    return then(motion.modifier).drawBackdrop(
        backdrop, { RoundedCornerShape(28.dp) },
        highlight = { glassHighlight(glassEnabled, Highlight.Ambient).copy(alpha = motion.progress) },
        shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(0.05f)) },
        innerShadow = {
            val progress = motion.progress
            InnerShadow(radius = 4.dp * progress, alpha = progress)
        },
        layerBlock = {
            val velocity = motion.velocity / 5000f
            scaleX = motion.scaleX / (1f - (velocity * 0.75f).fastCoerceIn(-0.15f, 0.15f))
            scaleY = motion.scaleY * (1f - (velocity * 0.25f).fastCoerceIn(-0.15f, 0.15f))
        },
        onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - motion.progress)) },
        effects = {
            val progress = motion.progress
            blur(8.dp.toPx() * (1f - progress))
            if (glassEnabled) glassLens(
                refractionHeight = 6.dp.toPx() * progress,
                refractionAmount = size.height / 2f * progress,
                depthEffect = true,
                chromaticAberration = true
            )
        }
    )
}

private fun snapIfClose(value: Float, points: List<Float>, threshold: Float = 0.05f): Float {
    val nearest = points.minByOrNull { abs(it - value) } ?: value
    return if (abs(nearest - value) <= threshold) nearest else value
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun StyledSliderPreview() {
    val a = remember { mutableFloatStateOf(0.5f) }
    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Material
        )
    ) {
        StyledScaffold(
            title = "test",
            navigateBack = null
        ) { topPadding, bottomPadding ->
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(modifier = Modifier.height(topPadding))
                StyledSlider(
                    value = a.floatValue,
                    onValueChange = {
                        a.floatValue = it
                    },
                    valueRange = 0f..2f,
                    snapPoints = listOf(1f),
                    snapThreshold = 0.1f,
                    independent = true,
                    startImageVector = LocalIcons.current.LeftCircleFill,
                    endImageVector = LocalIcons.current.RightCircleFill,
                )
                StyledSlider(
                    label = "Small label",
                    description = "This is a somewhat long descriptionRes",
                    value = a.floatValue,
                    onValueChange = {
                        a.floatValue = it
                    },
                    valueRange = 0f..2f,
                    snapPoints = listOf(1f),
                    snapThreshold = 0.1f,
                    independent = true,
                    startImageVector = LocalIcons.current.SpeakerMin,
                    endImageVector = LocalIcons.current.SpeakerMax,
                )
                val sliderValue = remember { mutableFloatStateOf(50f) }
                StyledSlider(
                    label = stringResource(R.string.customize_adaptive_audio),
                    value = sliderValue.floatValue,
                    onValueChange = { sliderValue.floatValue = it },
                    valueRange = 0f..100f,
                    snapPoints = listOf(0f, 50f, 100f),
                    startImageVector = LocalIcons.current.SpeakerMin,
                    endImageVector = LocalIcons.current.SpeakerMax,
                    independent = true,
                    description = stringResource(R.string.adaptive_audio_description),
                )
                Spacer(modifier = Modifier.height(bottomPadding))
            }
        }
    }
}
