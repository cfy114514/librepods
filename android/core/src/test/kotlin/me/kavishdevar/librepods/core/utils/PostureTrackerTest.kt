package me.kavishdevar.librepods.core.utils

import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import org.junit.Assert.*
import org.junit.Test

class PostureTrackerTest {
    private var now = 0L
    private val tracker = PostureTracker { now }
    private val level = AppleMotionReport(
        version = 3, flags = 0, sensorTimestampUs = 0UL, quaternion = emptyList(),
        rotationRate = emptyList(), biasCovariance = emptyList(), auxiliaryStatus = null,
        gyroBias = null, userAcceleration = emptyList(), filteredAcceleration = listOf(1f, 0f, 0f),
        quiescentNoise = 0f, quiescentMode = 0, sequence = 0, pitchDegrees = 0f,
        yawDegrees = 0f, dropped = false
    )
    private val tilted = level.copy(filteredAcceleration = listOf(0.866f, 0f, 0.5f))

    private fun read(sample: AppleMotionReport) {
        now += 500L
        tracker.evaluatePosture(sample)
    }

    @Test fun needsFreshGravityToCalibrateAndClearsOnDisconnect() {
        assertFalse(tracker.calibrateUpright())
        repeat(15) { read(tilted) }
        assertEquals(PostureHint.CALIBRATE, tracker.hint.value)
        now += 1_001L
        assertFalse(tracker.calibrateUpright())
        read(tilted)
        assertTrue(tracker.calibrateUpright())
        read(tilted)
        assertEquals(0f, tracker.neckPosture.value.neckFlexionDeg, 0.001f)
        tracker.reset()
        assertFalse(tracker.calibrateUpright())
        read(level)
        assertEquals(PostureHint.CALIBRATE, tracker.hint.value)
    }

    @Test fun shortNodsGapsAndReturningUprightCannotAccumulateAnAlert() {
        read(level)
        assertTrue(tracker.calibrateUpright())
        repeat(10) { read(tilted) }
        assertEquals(PostureHint.MONITORING, tracker.hint.value)
        read(level)
        repeat(10) { read(tilted) }
        now += 2_000
        repeat(10) { read(tilted) }
        assertEquals(PostureHint.MONITORING, tracker.hint.value)
        read(tilted)
        assertEquals(PostureHint.CHECK_ANGLE, tracker.hint.value)
        read(level)
        assertEquals(PostureHint.MONITORING, tracker.hint.value)
        assertFalse(tracker.neckPosture.value.isSlouching)
    }

    @Test fun invalidAndDroppedFramesDoNotBecomeBaselinesOrExtendTilt() {
        for (bad in listOf(emptyList(), listOf(0f, 0f, 0f), listOf(Float.NaN, 0f, 1f), listOf(4f, 0f, 0f))) {
            read(level.copy(filteredAcceleration = bad))
            assertFalse(tracker.calibrateUpright())
        }
        read(level)
        assertTrue(tracker.calibrateUpright())
        repeat(10) { read(tilted) }
        read(tilted.copy(dropped = true))
        assertEquals(PostureHint.WAITING, tracker.hint.value)
        read(tilted)
        assertEquals(PostureHint.MONITORING, tracker.hint.value)
    }
}
