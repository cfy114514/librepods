package me.kavishdevar.librepods.data

internal object NativeHearing {
    init { System.loadLibrary("librepods_core") }

    external fun decode(frame: ByteArray, hearingAid: Boolean): FloatArray?

    private external fun writeFrame(
        frame: ByteArray, hearingAid: Boolean, enabled: Boolean, leftEQ: FloatArray, rightEQ: FloatArray,
        leftAmplification: Float, leftTone: Float, leftBoost: Boolean, leftNoise: Float,
        rightAmplification: Float, rightTone: Float, rightBoost: Boolean, rightNoise: Float,
        hasVoice: Boolean, voice: Float
    )

    fun encode(source: ByteArray?, settings: HearingSettings): ByteArray {
        val hearingAid = source != null
        val voice = if (hearingAid) checkNotNull(settings.ownVoiceAmplification) else settings.ownVoiceAmplification
        val frame = source?.copyOf() ?: ByteArray(if (voice == null) 100 else 104)
        with(settings) {
            writeFrame(
                frame, hearingAid, !hearingAid && enabled, left.eq, right.eq,
                left.amplification, left.tone, left.conversationBoost, left.noiseReduction,
                right.amplification, right.tone, right.conversationBoost, right.noiseReduction,
                voice != null, voice ?: 0f
            )
        }
        return frame
    }
}
