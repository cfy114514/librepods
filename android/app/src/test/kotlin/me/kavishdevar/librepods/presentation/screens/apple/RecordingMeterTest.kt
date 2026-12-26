package me.kavishdevar.librepods.presentation.screens.apple

import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingMeterTest {
    private fun sample(n: Int, level: Float = (n % 101) / 100f) =
        MicrophoneState(isActive = true, packetsReceived = n.toLong(), durationMs = n * 50L, level = level)

    @Test fun oneHourAtTheRecorderPublishLimitKeepsOnlyTheLastTwelveSecondsInOrder() {
        val meter = RecordingMeter()
        for (i in 1..72_000) {
            meter.accept(sample(i))
            assertEquals(i.coerceAtMost(240), meter.size)
            assertEquals(i / 20L, meter.seconds)
        }
        for (age in 0 until 240) assertEquals(sample(72_000 - age).level, meter.newest(age), 0f)
    }

    @Test fun restorationHonorsTheTakeAndDoesNotDuplicateTheLastReading() {
        for (length in listOf(0, 1, 239, 240, 241, 513)) {
            val meter = RecordingMeter()
            for (i in 1..length) meter.accept(sample(i))
            val saved = meter.snapshot("sample")
            assertNull(RecordingMeter.restore("another", saved))
            val restored = checkNotNull(RecordingMeter.restore("sample", saved))
            assertEquals(-1L, restored.seconds)
            if (length > 0) restored.accept(sample(length))
            assertEquals(meter.size, restored.size)
            for (age in 0 until meter.size) assertEquals(meter.newest(age), restored.newest(age), 0f)
            restored.accept(sample(length + 1))
            assertEquals(sample(length + 1).level, restored.newest(0), 0f)
        }
    }

    @Test fun resetDoesNotMixCapturesAndMalformedLevelsCannotReachDrawing() {
        val meter = RecordingMeter()
        meter.accept(sample(12))
        meter.accept(sample(1, Float.NaN))
        assertEquals(1, meter.size)
        assertEquals(0f, meter.newest(0), 0f)
        meter.accept(sample(2, 2f))
        assertEquals(1f, meter.newest(0), 0f)
        meter.accept(MicrophoneState())
        assertEquals(-1L, meter.seconds)
        assertNull(RecordingMeter.restore("take", listOf(0f, 0f)))
        assertNull(RecordingMeter.restore("take", listOf("take", 4L, 1L, floatArrayOf(Float.NaN))))
        assertNull(RecordingMeter.restore("take", listOf("take", 4L, 1L, FloatArray(241))))
    }
}
