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

import android.util.Log
import androidx.compose.runtime.MutableState
import kotlinx.coroutines.Job
import me.kavishdevar.librepods.bluetooth.ATTHandles

private const val TAG = "HearingAidUtils"

data class HearingAidSettings(
    override val leftEQ: FloatArray,
    override val rightEQ: FloatArray,
    override val leftAmplification: Float,
    override val rightAmplification: Float,
    override val leftTone: Float,
    override val rightTone: Float,
    override val leftConversationBoost: Boolean,
    override val rightConversationBoost: Boolean,
    override val leftAmbientNoiseReduction: Float,
    override val rightAmbientNoiseReduction: Float,
    val netAmplification: Float,
    val balance: Float,
    val ownVoiceAmplification: Float
) : StereoHearingSettings {
    override fun equals(other: Any?): Boolean =
        this === other || (other is HearingAidSettings &&
            sameChannels(other) && ownVoiceAmplification == other.ownVoiceAmplification)

    override fun hashCode(): Int = channelHash(0) * 31 + ownVoiceAmplification.hashCode()
}

fun parseHearingAidSettingsResponse(data: ByteArray): HearingAidSettings? {
    val values = NativeHearing.decode(data, hearingAid = true) ?: return null
    val left = HearingChannel(values, 1)
    val right = HearingChannel(values, 13)
    return HearingAidSettings(
        leftEQ = left.eq, rightEQ = right.eq,
        leftAmplification = left.amplification, rightAmplification = right.amplification,
        leftTone = left.tone, rightTone = right.tone,
        leftConversationBoost = left.conversationBoost, rightConversationBoost = right.conversationBoost,
        leftAmbientNoiseReduction = left.noiseReduction, rightAmbientNoiseReduction = right.noiseReduction,
        netAmplification = ((left.amplification + right.amplification) / 2).coerceIn(-1f, 1f),
        balance = (right.amplification - left.amplification).coerceIn(-1f, 1f),
        ownVoiceAmplification = values[25]
    )
}

fun sendHearingAidSettings(
    currentData: ByteArray,
    hearingAidSettings: HearingAidSettings,
    debounceJob: MutableState<Job?>,
    sender: (ATTHandles, ByteArray) -> Unit
) {
    debounceJob.value = debounceHearingWrite(debounceJob.value) {
        Log.d(TAG, "Current data before update: ${currentData.joinToString(" ") { String.format("%02X", it) }}")
        val data = encodeHearingAidSettings(currentData, hearingAidSettings)
        if (data == null) {
            Log.w(TAG, "Current data size ${currentData.size} too small, cannot send settings")
        } else {
            Log.d(TAG, "Sending updated settings: ${data.joinToString(" ") { String.format("%02X", it) }}")
            sender(ATTHandles.HEARING_AID, data)
        }
    }
}

/** Preserve the device header and any trailing fields without mutating its cached state. */
fun encodeHearingAidSettings(currentData: ByteArray, settings: HearingAidSettings): ByteArray? {
    if (currentData.size < 104) return null
    return NativeHearing.encode(currentData, settings, false, settings.ownVoiceAmplification)
}
