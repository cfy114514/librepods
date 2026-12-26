package me.kavishdevar.librepods.core.data.apple

data class AppleMotionReport(
    val version: Int,
    val flags: Int,
    val sensorTimestampUs: ULong,
    val quaternion: List<Float>,
    val rotationRate: List<Float>,
    val biasCovariance: List<Float>,
    val auxiliaryStatus: Int?,
    val gyroBias: List<Float>?,
    val userAcceleration: List<Float>,
    val filteredAcceleration: List<Float>,
    val quiescentNoise: Float,
    val quiescentMode: Int,
    val sequence: Int,
    val pitchDegrees: Float,
    val yawDegrees: Float,
    val dropped: Boolean,
    /** Local stream generation, including dropped frames a state collector may miss. */
    val continuity: Long = 0
) {
    val hasOrientation: Boolean get() {
        if (dropped || quaternion.size != 4) return false
        val (x, y, z, w) = quaternion
        return x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite() &&
            (x != 0f || y != 0f || z != 0f || w != 1f)
    }

    val pitchRate: Float get() = if (rotationRate.size == 3) rotationRate[2] else Float.NaN
    val yawRate: Float get() = if (rotationRate.size == 3) {
        rotationRate[0] * .78f + rotationRate[1] * .62f
    } else Float.NaN

    fun toDebugString(): String = buildString {
        append("v=$version size=${if (version == 3) 49 else 47} seq=$sequence timestamp=${sensorTimestampUs}us ")
        append(
            "flags=0x${
                flags.toString(16).padStart(4, '0')
            } dropped=$dropped quiescentMode=$quiescentMode "
        )
        append("q(x,y,z,w)=${quaternion.fmt()} pitch=${pitchDegrees.fmt()}° yaw=${yawDegrees.fmt()}° ")
        append("rotationRate(x,y,z)=${rotationRate.fmt()} ")
        append("userAcceleration(x,y,z)=${userAcceleration.fmt()} ")
        append("filteredAcceleration(x,y,z)=${filteredAcceleration.fmt()} ")
        append("biasCovariance=${biasCovariance.fmt()} ")
        append("gyroBias=${gyroBias?.fmt() ?: "unavailable"} ")
        append("auxiliaryStatus=${auxiliaryStatus ?: "unavailable"} quiescentNoise=${quiescentNoise.fmt()}")
    }
}

private fun List<Float>.fmt(): String = joinToString(prefix = "[", postfix = "]") { it.fmt() }
private fun Float.fmt(): String = "%.6f".format(java.util.Locale.US, this)
