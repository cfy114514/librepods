package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs

/** Measured distance, height and velocity are in dp, dp and dp/s respectively. */
internal fun shouldDismissCard(distance: Float, height: Float, velocity: Float): Boolean {
    val threshold = (height * 0.3f).coerceIn(48f, 96f)
    return velocity > -1000f && (distance >= threshold || (distance >= 20f && velocity >= 1000f))
}

@Stable
internal class CardDrag {
    var offset by mutableFloatStateOf(0f)
    var returning by mutableStateOf(false)
    var dismissed by mutableStateOf(false)
        private set

    fun dismiss() {
        returning = false
        dismissed = true
    }
}

@Composable
internal fun rememberCardDrag(): CardDrag {
    val drag = remember { CardDrag() }
    LaunchedEffect(drag.returning) {
        if (drag.returning) {
            animate(drag.offset, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                if (drag.returning) drag.offset = value
            }
            drag.returning = false
        }
    }
    return drag
}

internal fun Modifier.pullToDismiss(drag: CardDrag, scroll: ScrollState) = this
    .semantics {
        dismiss {
            drag.dismiss()
            true
        }
    }
    .pointerInput(drag, scroll) {
        awaitEachGesture {
            // Decide at down. A swipe that scrolls back to the top belongs to the content
            // all the way through release, including any overshoot.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (scroll.value != 0 || scroll.isScrollInProgress || drag.dismissed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            var tracker: VelocityTracker? = null
            var start = 0f
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    if (tracker == null) {
                        if (!change.pressed || delta.y < -slop || abs(delta.x) > maxOf(slop, delta.y)) break
                        if (delta.y <= slop) continue
                        drag.returning = false
                        start = drag.offset - slop
                        tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    }
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    drag.offset = (start + delta.y).coerceIn(0f, size.height.toFloat())
                    if (!change.pressed) {
                        val velocity = tracker.calculateVelocity().y / density
                        if (shouldDismissCard(drag.offset / density, size.height / density, velocity)) drag.dismiss()
                        break
                    }
                }
            } finally {
                if (tracker != null && !drag.dismissed) drag.returning = true
            }
        }
    }
    .graphicsLayer { translationY = drag.offset }
