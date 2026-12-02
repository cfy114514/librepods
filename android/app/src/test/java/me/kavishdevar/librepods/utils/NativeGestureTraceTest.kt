package me.kavishdevar.librepods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun directionalFeedbackUsesStrictThresholdVerticalTiesAndFullSignedDeltas() {
        val detector = NativeGesture()
        fun sample(horizontal: Int, vertical: Int) = detector.feedback(horizontal, vertical)
        fun expect(vertical: Boolean, delta: Double, feedback: DirectionalFeedback) {
            assertTrue(feedback.isPresent)
            assertEquals(vertical, feedback.vertical)
            assertEquals(delta, feedback.value, 0.0)
        }

        assertFalse(sample(600, -600).isPresent)
        expect(true, 601.0, sample(-1, 1))
        expect(true, -603.0, sample(-602, -602))
        expect(false, 752.0, sample(150, -604))
        expect(true, -601.0, sample(-451, -1205))
        assertFalse(sample(-451, -1205).isPresent)

        detector.clear()
        assertFalse(sample(0, 0).isPresent)
        expect(false, -2_147_483_648.0, sample(Int.MIN_VALUE, 0))
        expect(false, 4_294_967_295.0, sample(Int.MAX_VALUE, 0))
        expect(false, -4_294_967_295.0, sample(Int.MIN_VALUE, 0))
    }
}
