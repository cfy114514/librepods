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

import kotlinx.coroutines.Job
import me.kavishdevar.librepods.bluetooth.ATTHandles

data class TransparencySettings(
    val enabled: Boolean,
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
    val ownVoiceAmplification: Float? = null
) : StereoHearingSettings {
    override fun equals(other: Any?): Boolean =
        this === other || (other is TransparencySettings && enabled == other.enabled &&
            sameChannels(other) && ownVoiceAmplification == other.ownVoiceAmplification)

    override fun hashCode(): Int = channelHash(enabled.hashCode()) * 31 + ownVoiceAmplification.hashCode()
}

fun parseTransparencySettingsResponse(data: ByteArray): TransparencySettings? {
    val values = NativeHearing.decode(data, hearingAid = false) ?: return null
    val left = HearingChannel(values, 1)
    val right = HearingChannel(values, 13)
    return TransparencySettings(
        enabled = values[0] > 0.5f,
        leftEQ = left.eq, rightEQ = right.eq,
        leftAmplification = left.amplification, rightAmplification = right.amplification,
        leftTone = left.tone, rightTone = right.tone,
        leftConversationBoost = left.conversationBoost, rightConversationBoost = right.conversationBoost,
        leftAmbientNoiseReduction = left.noiseReduction, rightAmbientNoiseReduction = right.noiseReduction,
        netAmplification = ((left.amplification + right.amplification) / 2).coerceIn(-1f, 1f),
        balance = (right.amplification - left.amplification).coerceIn(-1f, 1f),
        ownVoiceAmplification = values.getOrNull(25)
    )
}

private var debounceJob: Job? = null

fun sendTransparencySettings(writer: (ATTHandles, ByteArray) -> Unit, transparencySettings: TransparencySettings) {
    debounceJob = debounceHearingWrite(debounceJob) {
        writer(ATTHandles.TRANSPARENCY, encodeTransparencySettings(transparencySettings))
    }
}

fun encodeTransparencySettings(settings: TransparencySettings): ByteArray =
    NativeHearing.encode(null, settings, settings.enabled, settings.ownVoiceAmplification)
