package me.kavishdevar.librepods.data

internal object NativeHearing {
    init { System.loadLibrary("librepods_core") }

    external fun decode(frame: ByteArray, hearingAid: Boolean): FloatArray?

    private external fun encodeFrame(
        frame: ByteArray?, enabled: Boolean, leftEQ: FloatArray, rightEQ: FloatArray,
        leftAmplification: Float, leftTone: Float, leftBoost: Boolean, leftNoise: Float,
        rightAmplification: Float, rightTone: Float, rightBoost: Boolean, rightNoise: Float,
        hasVoice: Boolean, voice: Float
    ): ByteArray

    fun encode(source: ByteArray?, settings: HearingSettings): ByteArray = with(settings) {
        val voice = ownVoiceAmplification
        if (source != null) checkNotNull(voice)
        encodeFrame(
            source?.copyOf(), enabled, left.eq, right.eq,
            left.amplification, left.tone, left.conversationBoost, left.noiseReduction,
            right.amplification, right.tone, right.conversationBoost, right.noiseReduction,
            voice != null, voice ?: 0f
        )
    }
}
