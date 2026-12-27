package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq

internal enum class EqBand {
    Low, Mid, High;

    fun read(eq: CustomEq) = when (this) {
        Low -> eq.low
        Mid -> eq.mid
        High -> eq.high
    }

    fun set(eq: CustomEq, value: Int) = when (this) {
        Low -> eq.copy(low = value)
        Mid -> eq.copy(mid = value)
        High -> eq.copy(high = value)
    }
}

/** The accessory writes all three levels at once. Preserve edits to one band
 * when a report for a different band arrives during the debounce interval. */
internal class EqualizerEdit(
    initial: CustomEq,
    private val submit: (Int, Int, Int) -> Unit
) : AccessoryEdit<CustomEq> {
    private var reported by mutableStateOf(initial)
    override var pending by mutableStateOf<CustomEq?>(null)
        private set
    override var submitted by mutableStateOf<CustomEq?>(null)
        private set
    private data class Replacement(val before: CustomEq, val after: CustomEq)
    private var replacement by mutableStateOf<Replacement?>(null)
    private val baseline get() = submitted ?: reported
    val value get() = pending ?: baseline
    val canUndo get() = replacement?.after == value
    val canReset get() = value != flat && value.isEnabled()

    private fun CustomEq.mergeChanges(old: CustomEq, latest: CustomEq): CustomEq? {
        if (!latest.isEnabled()) return null
        return latest.copy(
            low = if (low != old.low) low else latest.low,
            mid = if (mid != old.mid) mid else latest.mid,
            high = if (high != old.high) high else latest.high
        ).takeUnless { it == latest }
    }

    private fun receive(level: CustomEq, timeout: Boolean) {
        val previous = baseline
        submitted = if (timeout) null else submitted?.mergeChanges(reported, level)
        reported = level
        // Reset and recall replace the whole curve, including bands that happened
        // to match the previous report when the button was tapped.
        pending = pending?.let { draft ->
            if (draft == replacement?.after && baseline.isEnabled()) draft.takeUnless { it == baseline }
            else draft.mergeChanges(previous, baseline)
        }
        if (!canUndo) replacement = null
    }

    override fun report(level: CustomEq) = receive(level, timeout = false)
    override fun unconfirmed(level: CustomEq) = receive(level, timeout = true)

    fun change(band: EqBand, requested: Float): Boolean {
        if (!value.isEnabled() || !requested.isFinite()) return false
        val next = band.set(value, requested.coerceIn(0f, 100f).roundToInt())
        if (next == value) return false
        replacement = null
        pending = next.takeUnless { it == baseline }
        return true
    }

    fun restore(curve: CustomEq): Boolean {
        if (!value.isEnabled() || !curve.isEnabled() || curve == value) return false
        replacement = Replacement(value, curve)
        pending = curve.takeUnless { it == baseline }
        return true
    }

    fun resetOrUndo() {
        val undo = replacement
        if (undo == null) {
            restore(flat)
        } else {
            replacement = null
            pending = undo.before.takeUnless { it == baseline }
        }
    }

    override fun flush() {
        val next = pending ?: return
        pending = null
        if (!next.isEnabled() || next == baseline) return
        submitted = next
        submit(next.low, next.mid, next.high)
    }

    private companion object {
        val flat = CustomEq(2, 50, 50, 50)
    }
}
