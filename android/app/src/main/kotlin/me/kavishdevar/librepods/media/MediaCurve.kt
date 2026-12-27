// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Slots 0..7 are left, 8..15 right. Levels, trims and balance use half-dB steps. */
internal class MediaCurve private constructor(
    private val shape: List<Int>?,
    val strength: Int,
    private val trims: List<Int>,
    val balance: Int
) {
    companion object {
        val centers = listOf(250, 500, 1000, 2000, 3000, 4000, 6000, 8000)
        // DynamicsProcessing expects upper edges, not center frequencies.
        val edges = centers.indices.map { i ->
            if (i == centers.lastIndex) 24000f else sqrt(centers[i].toFloat() * centers[i + 1])
        }
        const val MAX_CUT = 20
        const val MAX_BALANCE = 60
        private const val RESOLUTION = 16
        const val ENCODED_SIZE = 36
        val flat = MediaCurve(null, 4, List(16) { 0 }, 0)

        fun decode(data: ByteArray): MediaCurve? {
            if (data.size != ENCODED_SIZE || data[0].toInt() != 1) return null
            val flags = data[1].toInt()
            val strength = data[2].toInt()
            val balance = data[3].toInt()
            val shape = List(16) { data[it + 4].toInt() }
            val trims = List(16) { data[it + 20].toInt() }
            if (flags !in 0..1 || strength !in 0..MAX_CUT || abs(balance) > MAX_BALANCE ||
                shape.any { it !in 0..RESOLUTION } || trims.any { abs(it) > MAX_CUT } ||
                (flags == 0 && (shape.any { it != 0 } || trims.any { it > 0 }))
            ) return null
            return MediaCurve(shape.takeIf { flags == 1 }, strength, trims, balance)
        }
    }

    val imported get() = shape != null
    val hasEdits get() = balance != 0 || trims.any { it != 0 }
    val neutral get() = balance == 0 && trims.indices.all { level(it) == 0 }

    // Activation belongs to a live connection. It can never be restored from a file.
    override fun equals(other: Any?) = this === other || (other is MediaCurve &&
        shape == other.shape && strength == other.strength && trims == other.trims && balance == other.balance)
    override fun hashCode() = (((shape.hashCode() * 31 + strength) * 31 + trims.hashCode()) * 31) + balance

    // Share one reference across ears. Keep only a quantised relative contour, never
    // dB HL values or a prescription for positive gain.
    fun importThresholds(values: List<Float>): MediaCurve? {
        if (values.size != 16 || values.any { !it.isFinite() || it !in -20f..120f }) return null
        val top = values.max()
        val span = max(40f, top - values.min())
        val contour = values.map { ((top - it) * RESOLUTION / span).roundToInt().coerceIn(0, RESOLUTION) }
        return MediaCurve(contour, strength, trims, balance)
    }

    private fun auto(slot: Int) = -(strength * (shape?.get(slot) ?: 0).toFloat() / RESOLUTION).roundToInt()
    fun level(slot: Int) = (auto(slot) + trims[slot]).coerceIn(-MAX_CUT, 0)

    // The first 20 dB cut only the opposite side. In the last 10 dB, taper the
    // existing difference to reach the 30 dB limit without boosting above unity.
    private fun balanced(side: Int, band: Int): Int {
        val favored = if (balance <= 0) 0 else 1
        val near = level(favored * 8 + band)
        val far = level((1 - favored) * 8 + band)
        val shift = abs(balance)
        val headroom = (MAX_BALANCE - shift).coerceAtMost(MAX_CUT)
        val gap = shift + ((near - far) * headroom.toFloat() / MAX_CUT).roundToInt()
        val reduced = (near - gap).coerceAtLeast(-MAX_BALANCE)
        return if (side == favored) reduced + gap else reduced
    }

    fun gain(side: Int, band: Int): Float {
        require(side in 0..1 && band in centers.indices)
        return balanced(side, band) / 2f
    }

    /** Compare the resulting stereo gains. Near the balance limit one
     * slider may change both channels, and trims can also cancel out. */
    fun changedBands(previous: MediaCurve): Int {
        var mask = 0
        for (band in centers.indices) {
            for (side in 0..1) {
                if (balanced(side, band) != previous.balanced(side, band)) {
                    mask = mask or (1 shl (side * 8 + band))
                }
            }
        }
        return mask
    }

    fun changes(side: Int): IntRange {
        val steps = centers.indices.map { balanced(side, it) - level(side * 8 + it) }
        return steps.min()..steps.max()
    }

    fun setLevel(slot: Int, value: Int): MediaCurve {
        require(slot in trims.indices)
        if (level(slot) == value) return this
        val next = trims.toMutableList()
        next[slot] = value.coerceIn(-MAX_CUT, 0) - auto(slot)
        return MediaCurve(shape, strength, next, balance)
    }

    fun setBalance(value: Int) =
        MediaCurve(shape, strength, trims, value.coerceIn(-MAX_BALANCE, MAX_BALANCE))
    fun setStrength(value: Int) = MediaCurve(shape, value.coerceIn(0, MAX_CUT), trims, balance)
    fun reset() = MediaCurve(shape, strength, List(16) { 0 }, 0)

    fun copyLevels(from: Int): MediaCurve {
        require(from in 0..1)
        return centers.indices.fold(this) { curve, band ->
            curve.setLevel((1 - from) * 8 + band, level(from * 8 + band))
        }
    }

    fun encode(): ByteArray = ByteArray(ENCODED_SIZE).apply {
        this[0] = 1
        this[1] = if (imported) 1 else 0
        this[2] = strength.toByte()
        this[3] = balance.toByte()
        for (slot in 0..15) {
            this[slot + 4] = (shape?.get(slot) ?: 0).toByte()
            this[slot + 20] = trims[slot].toByte()
        }
    }
}

// Android channel-mask order: FL FR FC LFE BL BR [SL SR] [TFL TFR TBL TBR].
internal object MixerLayout {
    fun supported(count: Int) = count == 2 || count == 6 || count == 8 || count == 12
    fun side(count: Int, index: Int): Int? {
        require(supported(count) && index in 0 until count)
        return if (index == 2 || index == 3) null else index % 2
    }
}
