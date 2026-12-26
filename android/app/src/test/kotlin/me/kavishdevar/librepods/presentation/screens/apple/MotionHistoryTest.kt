package me.kavishdevar.librepods.presentation.screens.apple

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import me.kavishdevar.librepods.core.utils.HeadTracking
import org.junit.Assert.*
import org.junit.Test

class MotionHistoryTest {
    private val random = Random(915)

    @Test fun rollingScaleAndSampleOrderMatchAReferenceAfterEveryEviction() {
        val history = MotionHistory()
        val expected = ArrayDeque<Pair<Float, Float>>()
        repeat(10_000) { i ->
            val sample = when (i % 1000) {
                in 0..299 -> (300f - i % 1000) to 0f
                in 300..599 -> -5f to 5f
                else -> (random.nextFloat() * 12f - 6f) to (random.nextFloat() * 10f - 5f)
            }
            expected.addLast(sample)
            if (expected.size > MotionHistory.CAPACITY) expected.removeFirst()
            history.push(sample.first, sample.second)
            assertEquals(expected.size, history.size)
            var peak = 0f
            for (j in expected.indices) {
                val (x, y) = expected[j]
                peak = maxOf(peak, abs(x), abs(y))
                assertEquals(x, history.yawAt(j), 0f)
                assertEquals(y, history.pitchAt(j), 0f)
            }
            assertEquals(maxOf(2.5f, 1.2f * peak), history.limit, 0f)
        }
    }

    @Test fun staleReportsGapsAndDisconnectionsNeverDrawConnectingSegments() {
        val tracker = HeadTracking()
        val packet = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
        packet.put(9, 5)
        packet.putShort(20, 150)
        packet.putShort(30, -1024)
        tracker.updateFromPayload(packet.array(), null)
        val initial = tracker.motionReport.value!!
        val history = MotionHistory()
        history.accept(initial)
        history.accept(initial.copy(sensorTimestampUs = 200_000uL))
        assertEquals(2, history.size)
        assertEquals(-2f, history.pitchAt(1), 0f)
        history.accept(initial.copy(sensorTimestampUs = 1_400_000uL))
        assertEquals(1, history.size)
        history.accept(initial)
        assertEquals(1, history.size)
        history.accept(initial.copy(continuity = 2))
        assertEquals(1, history.size)
        history.accept(initial.copy(dropped = true))
        assertEquals(0, history.size)
        history.accept(initial.copy(rotationRate = listOf(1f)))
        history.accept(initial.copy(quaternion = listOf(0f, 0f, 0f, 1f)))
        assertEquals(0, history.size)
        history.accept(initial)
        history.accept(null)
        assertEquals(0, history.size)
        assertEquals(3.5f, history.limit, 0f)
    }

    @Test fun globeMatchesIndependentQuaternionRotationAndDrawsFarthestAxisFirst() {
        val orbit = MotionOrbit()
        repeat(512) {
            val q = FloatArray(4) { random.nextFloat() * 2f - 1f }
            val n = sqrt(q.sumOf { it.toDouble() * it }).toFloat()
            for (i in q.indices) q[i] /= n
            orbit.set(q)
            val order = (0..2).map(orbit::axisAtDepth)
            assertEquals(setOf(0, 1, 2), order.toSet())
            assertTrue(order.zipWithNext().all { (a,b) -> orbit.depth(a) <= orbit.depth(b) })
            for (plane in 0..2) for (i in 0 until MotionOrbit.STEPS) {
                val theta = i * 2 * PI / MotionOrbit.STEPS
                val x = if (plane == 0) 0f else cos(theta).toFloat()
                val y = when (plane) { 0 -> cos(theta).toFloat(); 1 -> 0f; else -> sin(theta).toFloat() }
                val z = if (plane == 2) 0f else sin(theta).toFloat()
                val (a,b,c,d) = q
                val tx = 2f * (b * z - c * y)
                val ty = 2f * (c * x - a * z)
                val tz = 2f * (a * y - b * x)
                val factor = .85f * 2.8f / (2.8f - (z + d * tz + a * ty - b * tx) * .6f)
                val projected = orbit.point(plane, i)
                assertEquals((x + d * tx + b * tz - c * ty) * factor, projected.x, .000001f)
                assertEquals(-(y + d * ty + c * tx - a * tz) * factor, projected.y, .000001f)
            }
        }
    }
}
