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
    private var beforeReset by mutableStateOf<CustomEq?>(null)
    private val baseline get() = submitted ?: reported
    val value get() = pending ?: baseline
    val canUndo get() = beforeReset != null && value == flat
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
        pending = pending?.mergeChanges(previous, baseline)
        if (value != flat) beforeReset = null
    }

    override fun report(level: CustomEq) = receive(level, timeout = false)
    override fun unconfirmed(level: CustomEq) = receive(level, timeout = true)

    fun change(band: EqBand, requested: Float): Boolean {
        if (!value.isEnabled() || !requested.isFinite()) return false
        val next = band.set(value, requested.coerceIn(0f, 100f).roundToInt())
        if (next == value) return false
        beforeReset = null
        pending = next.takeUnless { it == baseline }
        return true
    }

    fun resetOrUndo() {
        if (!value.isEnabled()) return
        val restore = beforeReset
        if (restore == null && !canReset) return
        beforeReset = if (restore == null) value else null
        pending = (restore ?: flat).takeUnless { it == baseline }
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
