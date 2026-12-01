package me.kavishdevar.librepods.data

internal object NativeHearing {
    init { System.loadLibrary("librepods_core") }

    external fun decode(frame: ByteArray, hearingAid: Boolean): FloatArray?

    private external fun write(
        frame: ByteArray, hearingAid: Boolean, enabled: Boolean, leftEQ: FloatArray, rightEQ: FloatArray,
        controls: FloatArray, hasVoice: Boolean, voice: Float
    )

    fun encode(source: ByteArray?, settings: StereoHearingSettings, enabled: Boolean, voice: Float?): ByteArray {
        val frame = source?.copyOf() ?: ByteArray(if (voice == null) 100 else 104)
        with(settings) {
            val controls = floatArrayOf(
                leftAmplification, leftTone, if (leftConversationBoost) 1f else 0f, leftAmbientNoiseReduction,
                rightAmplification, rightTone, if (rightConversationBoost) 1f else 0f, rightAmbientNoiseReduction
            )
            write(frame, source != null, enabled, leftEQ, rightEQ, controls, voice != null, voice ?: 0f)
        }
        return frame
    }
}
