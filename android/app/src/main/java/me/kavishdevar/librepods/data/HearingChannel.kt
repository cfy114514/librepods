package me.kavishdevar.librepods.data

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The decoded native frame contains one header float followed by a channel for each ear. */
internal class HearingChannel(values: FloatArray, start: Int) {
    val eq = values.copyOfRange(start, start + 8)
    val amplification = values[start + 8]
    val tone = values[start + 9]
    val conversationBoost = values[start + 10] > 0.5f
    val noiseReduction = values[start + 11]
}

/** Fields transmitted for each side in both hearing characteristics. */
internal interface StereoHearingSettings {
    val leftEQ: FloatArray
    val rightEQ: FloatArray
    val leftAmplification: Float
    val rightAmplification: Float
    val leftTone: Float
    val rightTone: Float
    val leftConversationBoost: Boolean
    val rightConversationBoost: Boolean
    val leftAmbientNoiseReduction: Float
    val rightAmbientNoiseReduction: Float
}

internal fun StereoHearingSettings.sameChannels(other: StereoHearingSettings): Boolean =
    leftAmplification == other.leftAmplification && rightAmplification == other.rightAmplification &&
        leftTone == other.leftTone && rightTone == other.rightTone &&
        leftConversationBoost == other.leftConversationBoost && rightConversationBoost == other.rightConversationBoost &&
        leftAmbientNoiseReduction == other.leftAmbientNoiseReduction && rightAmbientNoiseReduction == other.rightAmbientNoiseReduction &&
        leftEQ.contentEquals(other.leftEQ) && rightEQ.contentEquals(other.rightEQ)

internal fun StereoHearingSettings.channelHash(seed: Int): Int {
    var hash = seed
    hash = hash * 31 + leftAmplification.hashCode()
    hash = hash * 31 + rightAmplification.hashCode()
    hash = hash * 31 + leftTone.hashCode()
    hash = hash * 31 + rightTone.hashCode()
    hash = hash * 31 + leftConversationBoost.hashCode()
    hash = hash * 31 + rightConversationBoost.hashCode()
    hash = hash * 31 + leftAmbientNoiseReduction.hashCode()
    hash = hash * 31 + rightAmbientNoiseReduction.hashCode()
    hash = hash * 31 + leftEQ.contentHashCode()
    return hash * 31 + rightEQ.contentHashCode()
}

internal fun debounceHearingWrite(previous: Job?, write: () -> Unit): Job {
    previous?.cancel()
    return CoroutineScope(Dispatchers.IO).launch {
        delay(100)
        try { write() } catch (error: IOException) { error.printStackTrace() }
    }
}
