package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.IntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalIsCurrentEntry = compositionLocalOf { false }
internal val LocalPaneMotion = compositionLocalOf<PaneMotion?> { null }
internal val LocalNavigateBack = compositionLocalOf<(() -> Unit)?> { null }

/** A single owner for a pane's motion. Drag deltas stay synchronous, only settling needs a job. */
internal class PaneMotion(
    private val scope: CoroutineScope,
    width: IntState,
    entering: Boolean,
    private val onDismiss: () -> Unit,
    private val canLeave: () -> Boolean
) {
    private enum class Phase { Idle, Entering, Drag, Predictive, Returning, Leaving }
    private var phase = if (entering) Phase.Entering else Phase.Idle
    private var animation: Job? = null

    // A fraction keeps in-flight animations in sync with window resizing. Negative means back.
    var progress by mutableFloatStateOf(if (entering) 1f else 0f)
        private set
    val widthPx by width
    val moving by derivedStateOf { progress != 0f }

    fun enter() {
        if (phase == Phase.Entering) animateTo(0f, 220)
    }

    private fun animateTo(target: Float, duration: Int) {
        animation?.cancel()
        animation = scope.launch {
            animate(progress, target, animationSpec = tween(duration)) { value, _ ->
                progress = value.coerceIn(-1f, 1f)
            }
            progress = target
            if (phase == Phase.Leaving) onDismiss() else phase = Phase.Idle
        }
    }

    private fun begin(next: Phase) {
        if (phase == Phase.Leaving || phase == Phase.Predictive || phase == Phase.Drag) return
        animation?.cancel()
        phase = next
        progress = -abs(progress)
    }

    fun startDrag() = begin(Phase.Drag)

    fun dragBy(delta: Float) {
        if (phase != Phase.Drag || widthPx <= 0) return
        progress = (progress - delta / widthPx).coerceIn(-1f, 0f)
    }

    fun stopDrag(velocity: Float, flingThreshold: Float) {
        if (phase != Phase.Drag) return
        val dismiss = velocity > -flingThreshold && progress < 0f &&
            (progress < -0.35f || velocity > flingThreshold)
        settle(dismiss)
    }

    fun startPredictive() = begin(Phase.Predictive)

    fun predict(fraction: Float) {
        if (phase == Phase.Predictive) progress = -fraction.coerceIn(0f, 1f)
    }

    fun finishPredictive(confirmed: Boolean) {
        if (phase == Phase.Predictive) settle(confirmed)
    }

    fun requestBack() {
        if (phase != Phase.Leaving && phase != Phase.Predictive) settle(true)
    }

    private fun settle(dismiss: Boolean) {
        val leaving = dismiss && canLeave()
        phase = if (leaving) Phase.Leaving else Phase.Returning
        progress = -abs(progress)
        animateTo(if (leaving) -1f else 0f, 150)
    }
}
