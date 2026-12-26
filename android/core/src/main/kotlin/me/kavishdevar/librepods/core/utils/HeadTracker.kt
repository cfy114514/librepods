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

package me.kavishdevar.librepods.core.utils

import com.google.protobuf.ByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import kotlin.math.atan2
import kotlin.math.sqrt

class HeadTracking {
    val posture = PostureTracker()
    private companion object {
        private const val SERVICE_HEADER_SIZE = 9
        private const val LEGACY_VERSION = 3
        private const val LEGACY_REPORT_SIZE = 49
        private const val COMPACT_REPORT_SIZE = 47
        private const val DROP_FLAG = 0x0080
        private const val GYRO_BIAS_FLAG = 0x0200
    }

    private val _motionReport = MutableStateFlow<AppleMotionReport?>(null)
    private var continuity = 0L
    val motionReport = _motionReport.asStateFlow()

    private val _referenceQuaternion = MutableStateFlow<FloatArray?>(null)
    val referenceQuaternion = _referenceQuaternion.asStateFlow()

    private val _headQuaternion = MutableStateFlow(floatArrayOf(0f, 0f, 0f, 1f))
    val headQuaternion = _headQuaternion.asStateFlow()

    @Synchronized fun recenter() {
        _motionReport.value?.quaternion?.let { rawQ ->
            if (!(rawQ[0] == 0f && rawQ[1] == 0f && rawQ[2] == 0f && rawQ[3] == 1f)) {
                _referenceQuaternion.value = rawQ.toFloatArray()
            }
        }
    }

    fun updateFromPayload(payload: ByteArray, threshold: Int? = 20): Boolean =
        decode(ByteBuffer.wrap(payload), threshold)

    internal fun updateFromPayload(payload: ByteString, threshold: Int?): Boolean =
        decode(payload.asReadOnlyByteBuffer(), threshold)

    private fun discard(threshold: Int?): Boolean {
        continuity++
        if (threshold != null) posture.forgetReading()
        return false
    }

    /** Absolute offsets are relative to the current message, including for a protobuf slice.
     * Nothing in the published report retains the transport buffer. */
    @Synchronized private fun decode(payload: ByteBuffer, threshold: Int?): Boolean {
        val size = payload.remaining() - SERVICE_HEADER_SIZE
        if (size != LEGACY_REPORT_SIZE && size != COMPACT_REPORT_SIZE) return discard(threshold)
        val start = payload.position() + SERVICE_HEADER_SIZE
        val data = payload.order(ByteOrder.LITTLE_ENDIAN)
        fun s8(offset: Int) = data[start + offset].toInt()
        fun u8(offset: Int) = s8(offset) and 0xFF
        fun s16(offset: Int) = data.getShort(start + offset).toInt()
        fun u16(offset: Int) = s16(offset) and 0xFFFF
        fun vector16(offset: Int, scale: Float): List<Float> = floatArrayOf(
            s16(offset) * scale, s16(offset + 2) * scale, s16(offset + 4) * scale
        ).asList()

        val version = u8(0)
        val valid = (version == LEGACY_VERSION && size == LEGACY_REPORT_SIZE) ||
            (version >= 4 && size == COMPACT_REPORT_SIZE)
        if (!valid) return discard(threshold)

        val flags = u16(1)
        if (flags and DROP_FLAG != 0) return discard(threshold)

        val qx = s16(11) / 32767f
        val qy = s16(13) / 32767f
        val qz = s16(15) / 32767f
        val qw = sqrt((1f - qx * qx - qy * qy - qz * qz).coerceAtLeast(0f))
        // Zero input yields the identity (qw = 1), so the norm is always nonzero.
        val norm = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        val x = qx / norm
        val y = qy / norm
        val z = qz / norm
        val w = qw / norm
        val pitch = Math.toDegrees(atan2(2.0 * (w * x + y * z), 1.0 - 2.0 * (x * x + y * y))).toFloat()
        val yaw = Math.toDegrees(atan2(2.0 * (w * z + x * y), 1.0 - 2.0 * (y * y + z * z))).toFloat()

        val variance = u16(23) * (1f / 8388608f)
        val covariance = if (version < 5) {
            floatArrayOf(variance, u16(25) * (1f / 8388608f), u16(27) * (1f / 8388608f))
        } else {
            floatArrayOf(variance, variance, variance)
        }
        val bias = if (version >= 5 && flags and GYRO_BIAS_FLAG != 0 &&
            (s8(26) != 0 || s8(27) != 0 || s8(28) != 0)
        ) floatArrayOf(s8(26) / 127f, s8(27) / 127f, s8(28) / 127f).asList() else null

        val parsed = AppleMotionReport(
            version = version,
            flags = flags,
            sensorTimestampUs = data.getLong(start + 3).toULong(),
            quaternion = floatArrayOf(x, y, z, w).asList(),
            rotationRate = vector16(17, 1f / 512f),
            biasCovariance = covariance.asList(),
            auxiliaryStatus = if (version > 5) u8(25) else null,
            gyroBias = bias,
            userAcceleration = vector16(29, 1f / 1024f),
            filteredAcceleration = vector16(35, 1f / 1024f),
            quiescentNoise = data.getFloat(start + 41),
            quiescentMode = when {
                flags and 0x4000 != 0 -> 1
                flags and 0x8000 != 0 -> 2
                else -> 0
            },
            sequence = u16(45),
            pitchDegrees = pitch,
            yawDegrees = yaw,
            dropped = false,
            continuity = continuity
        )
        _motionReport.value = parsed
        if (x != 0f || y != 0f || z != 0f || w != 1f) updateHeadQuaternion(x, y, z, w)
        if (threshold != null) posture.evaluatePosture(parsed, threshold)
        return true
    }

    private fun updateHeadQuaternion(x: Float, y: Float, z: Float, w: Float) {
        val reference = _referenceQuaternion.value ?: floatArrayOf(x, y, z, w).also {
            _referenceQuaternion.value = it
        }
        // Relative rotation = conjugate(reference) * sample, then map sensor to head axes.
        val rx = -reference[0]
        val ry = -reference[1]
        val rz = -reference[2]
        val rw = reference[3]
        val sx = rw * x + rx * w + ry * z - rz * y
        val sy = rw * y - rx * z + ry * w + rz * x
        val sz = rw * z + rx * y - ry * x + rz * w
        val sw = rw * w - rx * x - ry * y - rz * z
        _headQuaternion.value = floatArrayOf(-sz, -(sx * .78f + sy * .62f), -sx * .62f + sy * .78f, sw)
    }

    @Synchronized fun reset() {
        continuity++
        _motionReport.value = null
        _referenceQuaternion.value = null
        _headQuaternion.value = floatArrayOf(0f, 0f, 0f, 1f)
        posture.reset()
    }
}
