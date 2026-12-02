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

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.bluetooth.ATTHandles

internal data class HearingChannel(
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
        var hash = eq.contentHashCode()
        hash = hash * 31 + amplification.hashCode()
        hash = hash * 31 + tone.hashCode()
        hash = hash * 31 + conversationBoost.hashCode()
        return hash * 31 + noiseReduction.hashCode()
    }
}

internal data class HearingSettings(
    val left: HearingChannel, val right: HearingChannel,
    val enabled: Boolean = false, val ownVoiceAmplification: Float? = null
) {
    val netAmplification get() = ((left.amplification + right.amplification) / 2).coerceIn(-1f, 1f)
    val balance get() = (right.amplification - left.amplification).coerceIn(-1f, 1f)
}

internal fun parseHearingAidSettingsResponse(data: ByteArray) = decodeHearingSettings(data, hearingAid = true)
internal fun parseTransparencySettingsResponse(data: ByteArray) = decodeHearingSettings(data, hearingAid = false)

private fun decodeHearingSettings(data: ByteArray, hearingAid: Boolean): HearingSettings? {
    val values = NativeHearing.decode(data, hearingAid) ?: return null
    return HearingSettings(
        HearingChannel(values, 1), HearingChannel(values, 13),
        enabled = !hearingAid && values[0] > 0.5f, ownVoiceAmplification = values.getOrNull(25)
    )
}

/** Preserve the device header and any trailing fields without mutating its cached state. */
internal fun encodeHearingAidSettings(currentData: ByteArray, settings: HearingSettings): ByteArray? =
    if (currentData.size < 104) null else NativeHearing.encode(currentData, settings)

internal fun encodeTransparencySettings(settings: HearingSettings): ByteArray = NativeHearing.encode(null, settings)

private var debounceJob: Job? = null

internal fun sendTransparencySettings(writer: (ATTHandles, ByteArray) -> Unit, settings: HearingSettings) {
    debounceJob?.cancel()
    debounceJob = CoroutineScope(Dispatchers.IO).launch {
        delay(100)
        try { writer(ATTHandles.TRANSPARENCY, encodeTransparencySettings(settings)) }
        catch (error: IOException) { error.printStackTrace() }
    }
}
