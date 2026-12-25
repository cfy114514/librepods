package me.kavishdevar.librepods.presentation.components.primitives

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Keep Android in charge of user preferences and device-specific feedback mappings. */
@Composable
internal fun materialClick(onClick: () -> Unit, enabled: Boolean = true): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return {
        if (enabled) {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        }
    }
}

/** One tick when entering or crossing a snap point, even if a drag skips several at once. */
internal class SliderTicks(private val points: List<Float>, var value: Float) {
    private var lastTick = -100L

    fun move(to: Float, now: Long = SystemClock.uptimeMillis()): Boolean {
        val from = value
        value = to
        if (now - lastTick < 100L) return false
        if (points.none { (from < it && to >= it) || (from > it && to <= it) }) return false
        lastTick = now
        return true
    }
}
