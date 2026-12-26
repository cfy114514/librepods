package me.kavishdevar.librepods.core.utils

import com.google.protobuf.ByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HeadTrackingTest {
    private fun frame(version: Int, flags: Int = 0): ByteArray {
        val message = ByteArray(if (version == 3) 58 else 56)
        ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(9, version.toByte())
            putShort(10, flags.toShort())
            putLong(12, 0xFFEEDDCCBBAA9988uL.toLong())
            putShort(20, 128)
            putShort(26, Short.MIN_VALUE)
            putShort(28, 512)
            putShort(30, Short.MAX_VALUE)
            putShort(32, -1)
            put(34, 0x81.toByte())
            put(35, -127)
            put(36, 127)
            put(37, -128)
            putShort(38, -1024)
            putShort(46, 1024)
            putFloat(50, -0.375f)
            putShort(54, -2)
        }
        return message
    }

    @Test fun signedRatesUnsignedTimestampsAndVersionedFieldsDecodeInsideASlice() {
        for (version in listOf(3, 4, 5, 6, 255)) {
            val input = frame(version, 0x8200)
            val packet = ByteString.copyFrom(ByteArray(17) { -1 } + input + ByteArray(19))
            val tracker = HeadTracking()
            assertTrue(tracker.updateFromPayload(packet.substring(17, 17 + input.size), null))
            val sample = tracker.motionReport.value!!
            assertEquals(version, sample.version)
            assertEquals(0xFFEEDDCCBBAA9988uL, sample.sensorTimestampUs)
            assertEquals(65534, sample.sequence)
            assertEquals(listOf(-64f, 1f, Short.MAX_VALUE / 512f), sample.rotationRate)
            assertEquals(listOf(-1f, 0f, 0f), sample.userAcceleration)
            assertEquals(listOf(0f, 1f, 0f), sample.filteredAcceleration)
            assertEquals(2, sample.quiescentMode)
            assertEquals(-0.375f, sample.quiescentNoise, 0f)
            assertEquals(if (version > 5) 129 else null, sample.auxiliaryStatus)
            val variance = if (version < 5) listOf(65535, 0x8181, 0x807f) else List(3) { 65535 }
            assertEquals(variance.map { it / 8388608f }, sample.biasCovariance)
            val bias = if (version >= 5) listOf(-1f, 1f, -128f / 127f) else null
            assertEquals(bias, sample.gyroBias)
        }
    }

    @Test fun missingOrAllZeroGyroBiasRemainsAbsent() {
        for (frame in listOf(frame(5), frame(6, 0x200).apply { fill(0, 35, 38) })) {
            val tracker = HeadTracking()
            assertTrue(tracker.updateFromPayload(frame))
            assertNull(tracker.motionReport.value!!.gyroBias)
        }
    }

    @Test fun malformedFramesCannotExtendASequenceOrChangeTheLastOrientation() {
        val tracker = HeadTracking()
        assertTrue(tracker.updateFromPayload(frame(3)))
        assertTrue(tracker.posture.calibrateUpright())
        val good = tracker.motionReport.value!!
        val previous = tracker.headQuaternion.value.copyOf()
        var discarded = 0
        for (size in 0..128) for (v in listOf(0, 1, 2, 3, 4, 5, 6, 255)) {
            if (v == 3 && size == 58 || v >= 4 && size == 56) continue
            val payload = ByteArray(size)
            if (size > 9) payload[9] = v.toByte()
            assertFalse(tracker.updateFromPayload(payload))
            discarded++
        }
        assertSame(good, tracker.motionReport.value)
        assertArrayEquals(previous, tracker.headQuaternion.value, 0f)
        assertEquals(PostureHint.WAITING, tracker.posture.hint.value)
        assertFalse(tracker.posture.calibrateUpright())
        assertTrue(tracker.updateFromPayload(frame(4)))
        assertEquals(good.continuity + discarded, tracker.motionReport.value!!.continuity)
        assertEquals(PostureHint.MONITORING, tracker.posture.hint.value)
    }

    @Test fun transportBuffersAreNeverRetainedAndRecenterAlwaysGivesANeutralPose() {
        val tracker = HeadTracking()
        val random = Random(3441)
        repeat(2_048) { i ->
            val input = frame(3 + i % 5)
            random.nextBytes(input, 20, 26)
            val original = input.copyOf()
            assertTrue(tracker.updateFromPayload(input, null))
            val first = tracker.motionReport.value!!
            val old = first.quaternion.toList()
            input.fill(0)
            assertEquals(old, first.quaternion)
            assertTrue(abs(old.sumOf { (it * it).toDouble() } - 1) < .000001)
            tracker.recenter()
            assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), tracker.headQuaternion.value, 0f)
            assertTrue(tracker.updateFromPayload(original, null))
            assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), tracker.headQuaternion.value, .000001f)
        }
    }
}
