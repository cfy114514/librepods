package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.IslandSettings

internal data class IslandFrame(val width: Float, val height: Float, val radius: Float, val border: Float)

private val FrameConverter = TwoWayConverter<IslandFrame, AnimationVector4D>(
    convertToVector = { AnimationVector4D(it.width, it.height, it.radius, it.border) },
    convertFromVector = { IslandFrame(it.v1, it.v2, it.v3, it.v4) }
)

/** One spring coordinates all four dimensions. A settings preview tracks the
 * slider directly, so it cannot keep restarting an unfinished entrance. */
@Composable
internal fun islandFrame(
    settings: IslandSettings,
    state: IslandState,
    expandedHeight: Float,
    compactHeight: Float,
    sample: Boolean,
    onClosed: () -> Unit
): IslandFrame {
    val target = if (state == IslandState.EXPANDED) {
        IslandFrame(settings.expandedWidth, expandedHeight, settings.expandedBorderRadius, settings.expandedBorderWidth)
    } else {
        IslandFrame(if (state == IslandState.CLOSE) 0f else settings.compactWidth, compactHeight,
            settings.compactBorderRadius, settings.compactBorderWidth)
    }
    if (sample) return target
    val frame = remember { Animatable(IslandFrame(0f, compactHeight, 0f, 0f), FrameConverter) }
    val closed by rememberUpdatedState(onClosed)
    LaunchedEffect(state, target, settings.useMaterialStyle) {
        if (state == IslandState.CLOSE) {
            // Release the window promptly even when shrinking from a very wide tablet.
            frame.animateTo(target, tween(if (settings.useMaterialStyle) 160 else 220))
            closed()
        } else {
            frame.animateTo(target, spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = if (settings.useMaterialStyle) Spring.StiffnessMedium else Spring.StiffnessMediumLow,
                visibilityThreshold = IslandFrame(0.5f, 0.5f, 0.5f, 0.25f)
            ))
        }
    }
    return frame.value
}

@Composable
internal fun Modifier.islandGestures(
    state: IslandState,
    keepCompact: Boolean,
    onTouch: (Boolean) -> Unit,
    changeState: (IslandState) -> Unit
): Modifier {
    val touch by rememberUpdatedState(onTouch)
    val change by rememberUpdatedState(changeState)
    return this
        .semantics {
            dismiss {
                change(IslandState.CLOSE)
                true
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touch(true)
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                } finally {
                    touch(false)
                }
            }
        }
        .pointerInput(state, keepCompact) {
            val threshold = 12.dp.toPx()
            var travel = 0f
            detectVerticalDragGestures(
                onDragStart = { travel = 0f },
                onDragEnd = {
                    val next = when {
                        travel > threshold -> IslandState.EXPANDED
                        travel >= -threshold -> state
                        keepCompact && state == IslandState.EXPANDED -> IslandState.COMPACT
                        else -> IslandState.CLOSE
                    }
                    if (state != IslandState.CLOSE && state != next) change(next)
                }
            ) { _, amount -> travel += amount }
        }
}
