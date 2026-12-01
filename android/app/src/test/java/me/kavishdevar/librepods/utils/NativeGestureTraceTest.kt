package me.kavishdevar.librepods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeGestureTraceTest {
    private data class Trace(val x: Int, val y: Int, val stepMs: Long, val firstMatch: Int,
                             val axis: Int, val required: Int, val confidence: Double)

    @Test fun matchesKotlinDetectorAcrossResets() {
        val detector = NativeGesture()
        // First matching sample and confidence recorded from the original Kotlin detector.
        val traces = listOf(
            Trace(0, 500, 20, 30, 1, 4, 0.9333333333333333), // fast nod
            Trace(700, 0, 75, 24, 0, 3, 1.0),               // slow shake
            Trace(450, 450, 20, 30, 1, 4, 0.7)              // both axes, exactly at threshold
        )
        for (trace in traces) {
            detector.clear()
            assertEquals(-1, detector.recognize())
            assertTrue(detector.scores[0].isNaN())
            for (sample in 0..trace.firstMatch) {
                val sign = if (sample % 12 < 6) 1 else -1
                val time = 1000L + sample * trace.stepMs
                detector.update(sign * trace.x, sign * trace.y, time, time + 1)
                val expected = if (sample == trace.firstMatch) trace.axis else -1
                assertEquals("sample $sample of $trace", expected, detector.recognize())
            }
            assertEquals(trace.required, detector.scores[1].toInt())
            val score = detector.scores[if (trace.axis == 1) 2 else 3]
            assertEquals(trace.confidence, score, 1e-14)
        }
    }
}
