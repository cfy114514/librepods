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

package me.kavishdevar.librepods.data

import kotlin.math.abs
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle

data class HearingChannel(
    val eq: FloatArray, val amplification: Float, val tone: Float,
    val conversationBoost: Boolean, val noiseReduction: Float
) {
    constructor(values: FloatArray, start: Int) : this(
        values.copyOfRange(start, start + 8), values[start + 8], values[start + 9],
        values[start + 10] > 0.5f, values[start + 11]
    )

    override fun equals(other: Any?): Boolean =
        this === other || (other is HearingChannel && eq.contentEquals(other.eq) &&
            amplification == other.amplification && tone == other.tone &&
            conversationBoost == other.conversationBoost && noiseReduction == other.noiseReduction)

    override fun hashCode(): Int {
        // The scalar comparisons above consider either sign of zero equal.
        fun Float.scalarHash() = if (this == 0f) 0 else hashCode()
        var hash = eq.contentHashCode()
        hash = hash * 31 + amplification.scalarHash()
        hash = hash * 31 + tone.scalarHash()
        hash = hash * 31 + conversationBoost.hashCode()
        return hash * 31 + noiseReduction.scalarHash()
    }
}

data class HearingSettings(
    val left: HearingChannel, val right: HearingChannel,
    val enabled: Boolean = false, val ownVoiceAmplification: Float? = null
) {
    val netAmplification get() = ((left.amplification + right.amplification) / 2).coerceIn(-1f, 1f)
    val balance get() = (right.amplification - left.amplification).coerceIn(-2f, 2f)
    val sharedGainLimit get() = 1f - abs(balance) / 2f
}

private fun HearingChannel.valid(): Boolean =
    eq.size == 8 && eq.all(Float::isFinite) && amplification in -1f..1f && tone in -1f..1f &&
        noiseReduction in 0f..1f

private fun HearingSettings.valid(): Boolean = left.valid() && right.valid() &&
    ownVoiceAmplification?.isFinite() != false

private fun HearingChannel.validChangesFrom(original: HearingChannel) = eq.indices.all { band ->
    eq[band] == original.eq[band] || eq[band] in 0f..100f
}

/** Reject partial frames before JNI. Earlier transparency firmware omits the last float. */
fun decodeHearingSettings(handle: ATTHandle, data: ByteArray): HearingSettings? {
    val aid = handle == ATTHandle.HEARING_AID
    when (handle) {
        ATTHandle.LOUD_SOUND_REDUCTION -> return null
        ATTHandle.TRANSPARENCY -> if (data.size != 100 && data.size !in 104..512) return null
        ATTHandle.HEARING_AID -> if (data.size !in 104..512 || data[0].toInt() != 2 ||
            data[1].toInt() != 2 || (data[2].toInt() != 0x60 && data[2].toInt() != 0x64) ||
            data[3].toInt() != 0) return null
    }
    val values = NativeHearing.decode(data, aid) ?: return null
    if (!aid && values[0] != 0f && values[0] != 1f) return null
    if (values[11] != 0f && values[11] != 1f || values[23] != 0f && values[23] != 1f) return null
    return HearingSettings(
        HearingChannel(values, 1), HearingChannel(values, 13),
        enabled = !aid && values[0] > 0.5f, ownVoiceAmplification = values.getOrNull(25)
    ).takeIf { it.valid() }
}

/** Retain asymmetric values and unknown trailing fields, even when editing a shared slider. */
fun encodeHearingSettings(handle: ATTHandle, original: ByteArray, settings: HearingSettings): ByteArray? {
    val baseline = decodeHearingSettings(handle, original) ?: return null
    if (!settings.valid() || (baseline.ownVoiceAmplification == null) != (settings.ownVoiceAmplification == null)) return null
    if (baseline == settings) return original.copyOf()
    val aid = handle == ATTHandle.HEARING_AID
    if (aid && (!settings.left.validChangesFrom(baseline.left) ||
            !settings.right.validChangesFrom(baseline.right))) return null
    val encoded = NativeHearing.encode(if (aid) original else null, settings)
    // Flags are float words on the wire. Their Boolean representation loses
    // the sign of zero, so leave an untouched field byte-for-byte identical.
    fun preserveFlag(word: Int) {
        val start = word * Float.SIZE_BYTES
        original.copyInto(encoded, start, start, start + Float.SIZE_BYTES)
    }
    if (!aid && settings.enabled == baseline.enabled) preserveFlag(0)
    if (settings.left.conversationBoost == baseline.left.conversationBoost) preserveFlag(11)
    if (settings.right.conversationBoost == baseline.right.conversationBoost) preserveFlag(23)
    return original.copyOf().also { result -> encoded.copyInto(result) }
}

fun HearingSettings.withLevels(gain: Float = netAmplification, pan: Float = balance): HearingSettings {
    if (!gain.isFinite() || !pan.isFinite() || (gain == netAmplification && pan == balance)) return this
    // Moving the shared gain must not collapse the separation between ears.
    // Limit the center before applying the offset, even at a channel's ceiling.
    val half = pan.coerceIn(-2f, 2f) / 2f
    val room = 1f - abs(half)
    val center = gain.coerceIn(-room, room)
    return copy(
        left = left.copy(amplification = (center - half).coerceIn(-1f, 1f)),
        right = right.copy(amplification = (center + half).coerceIn(-1f, 1f))
    )
}
