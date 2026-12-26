package me.kavishdevar.librepods.core.utils

import kotlin.coroutines.CoroutineContext
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import org.junit.Assert.*
import org.junit.Test

class HeadGesturePatternTest {
    private val pattern = HeadGesturePattern()
    private fun accept(report: AppleMotionReport) = pattern.accept(report)

    private val still = AppleMotionReport(
        version = 3, flags = 0, sensorTimestampUs = 0UL, quaternion = listOf(0.1f, 0f, 0f, 0.995f),
        rotationRate = listOf(0f, 0f, 0f), biasCovariance = emptyList(), auxiliaryStatus = null,
        gyroBias = null, userAcceleration = emptyList(), filteredAcceleration = emptyList(),
        quiescentNoise = 0f, quiescentMode = 0, sequence = 0, pitchDegrees = 0f,
        yawDegrees = 0f, dropped = false
    )

    private fun sample(timeMs: Long, vertical: Float, horizontal: Float) = still.copy(
        sensorTimestampUs = (timeMs * 1_000L).toULong(),
        rotationRate = listOf(horizontal / .78f, 0f, vertical)
    )

    @Test fun recognizesTheSparseRingingTraceReportedIn821() {
        val vertical = listOf(419, -927, 461, 486, -1290, 639)
        val result = vertical.mapIndexedNotNull { index, rate ->
            accept(sample(index * 200L, rate / 512f, 0f))
        }
        assertEquals(listOf(true), result)
    }

    @Test fun equalAndOppositeSamplesAtFiveHertzStillCountAsFourPeaks() {
        val result = List(4) { index ->
            accept(sample(index * 200L, 0f, if (index % 2 == 0) 2f else -2f))
        }
        assertEquals(listOf(null, null, null, false), result)
    }

    @Test fun strongerSideToSideMotionWithCoupledNoddingIsNotAnAnswer() {
        val result = List(4) { index ->
            val sign = if (index % 2 == 0) 1f else -1f
            accept(sample(index * 200L, 1.1f * sign, 2f * sign))
        }
        assertEquals(listOf(false), result.filterNotNull())
    }

    @Test fun eitherDominantAxisWinsAcrossSamplingRatesAndStartingPhases() {
        for (interval in listOf(10, 20, 25, 40, 50, 80, 100, 125)) {
            for (halfCycle in listOf(190, 240, 300, 360)) {
                for (phase in 0..23) for (nod in listOf(false, true)) {
                    val recognizer = HeadGesturePattern()
                    var result: Boolean? = null
                    for (t in 0..(halfCycle * 6) step interval) {
                        val wave = (2.4 * sin((t.toDouble() / halfCycle + phase / 12.0) * PI)).toFloat()
                        val other = wave * .55f
                        val frame = if (nod) sample(t.toLong(), wave, other) else sample(t.toLong(), other, wave)
                        result = recognizer.accept(frame)
                        if (result != null) break
                    }
                    assertEquals("dt=$interval half=$halfCycle phase=$phase", nod, result)
                }
            }
        }
    }

    @Test fun ambiguousAndImplausibleRunsNeverAcceptOrDeclineACall() {
        repeat(10_000) { i ->
            val sign = if (i % 2 == 0) 1f else -1f
            assertNull(accept(sample(i * 200L, sign * 2f, sign * 2.1f)))
        }
        for (interval in listOf(15, 40, 79, 601, 900)) repeat(128) { i ->
            assertNull(accept(sample(i * interval.toLong(), if (i % 2 == 0) 2f else -2f, 0f)))
        }
        repeat(300) { i ->
            assertNull(accept(sample(i * 120L, 1.4f + i % 4, 0f)))
        }
    }

    @Test fun isolatedSpikesInFastStreamsAreNotDeliberateMovements() {
        for (dt in listOf(10, 20, 25, 40, 50)) for (nod in listOf(true, false)) {
            val cues = mutableListOf<Boolean>()
            val recognizer = HeadGesturePattern { axis, _ -> cues.add(axis) }
            val result = (0..8_000 step dt).mapNotNull { t ->
                val spike = when (t % 400) {
                    100 -> 3.5f
                    300 -> -3.5f
                    else -> 0f
                }
                recognizer.accept(if (nod) sample(t.toLong(), spike, 0f) else sample(t.toLong(), 0f, spike))
            }
            assertTrue("dt=$dt axis=$nod unexpected calls=$result", result.isEmpty())
            assertTrue("dt=$dt axis=$nod unexpected cues=$cues", cues.isEmpty())
        }
    }

    @Test fun mixedLowSpeedNoiseAndUnrelatedTransientSpikesStaySilent() {
        val random = kotlin.random.Random(821)
        for (dt in listOf(10L, 20L, 40L, 50L)) {
            val recognizer = HeadGesturePattern()
            repeat(20_000) { index ->
                val rate = if (index % 5 == 0) 5f else .65f
                val x = (random.nextFloat() * 2 - 1) * rate
                val y = (random.nextFloat() * 2 - 1) * rate
                assertNull("dt=$dt frame=$index", recognizer.accept(sample(index * dt, x, y)))
            }
        }
    }

    @Test fun invalidSamplesCannotJoinTwoPartsOfAnOldMotion() {
        val invalid = listOf(
            null,
            still.copy(dropped = true),
            still.copy(quaternion = listOf(0f, 0f, 0f, 1f)),
            still.copy(quaternion = listOf(Float.NaN, 0f, 0f, 1f)),
            still.copy(rotationRate = emptyList()),
            sample(550, Float.POSITIVE_INFINITY, 0f),
            sample(550, 2f, Float.NaN),
            sample(10, 0f, 0f),
            sample(550, 0f, 0f).copy(continuity = 2)
        )
        for (bad in invalid) {
            val recognizer = HeadGesturePattern()
            listOf(2f, -2f, 2f).forEachIndexed { i, v -> assertNull(recognizer.accept(sample(i * 200L, v, 0f))) }
            assertNull(recognizer.accept(bad))
            assertNull(recognizer.accept(sample(600L, -2f, 0f)))
        }
    }

    @Test fun aDroppedSensorFrameBreaksContinuityEvenWhenTheCollectorOnlySeesGoodFrames() {
        val tracker = HeadTracking()
        fun frame(index: Int, dropped: Boolean = false) {
            val payload = ByteArray(9 + 49)
            val buffer = java.nio.ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buffer.put(9, 3)
            buffer.putShort(10, if (dropped) 128 else 0)
            buffer.putLong(12, index * 200_000L)
            buffer.putShort(20, 100)
            buffer.putShort(30, if (index % 2 == 0) 1024 else -1024)
            assertEquals(!dropped, tracker.updateFromPayload(payload, null))
        }
        repeat(3) { frame(it); assertNull(pattern.accept(tracker.motionReport.value)) }
        frame(3, dropped = true)
        frame(3)
        assertNull(pattern.accept(tracker.motionReport.value))
        frame(4)
        assertNull(pattern.accept(tracker.motionReport.value))
        frame(5)
        assertNull(pattern.accept(tracker.motionReport.value))
        frame(6)
        assertEquals(true, pattern.accept(tracker.motionReport.value))
    }

    @Test fun aDisabledDirectionMakesNoSoundAndDoesNotConsumeTheAllowedGesture() {
        for (nod in listOf(true, false)) {
            val cues = mutableListOf<Boolean>()
            val pattern = HeadGesturePattern(HeadGestures(nod = nod, shake = !nod)) { vertical, _ -> cues.add(vertical) }
            val results = (0 until 8).mapNotNull { index ->
                val vertical = (index >= 4) == nod
                val v = if (index % 2 == 0) 2f else -2f
                pattern.accept(if (vertical) sample(index * 200L, v, 0f) else sample(index * 200L, 0f, v))
            }
            assertEquals(listOf(nod), results)
            assertTrue(cues.isNotEmpty() && cues.all { it == nod })
        }
    }

    private class ManualDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks.add(block) }
        fun runAll() { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
    }

    @Test fun aStaleOrFailedCallCommandNeverPlaysConfirmation() {
        val reports = MutableStateFlow<AppleMotionReport?>(null)
        val confirmations = mutableListOf<Boolean>()
        val attempted = mutableListOf<Boolean>()
        val detector = GestureDetector(
            Dispatchers.Unconfined, Dispatchers.Unconfined, { _, _ -> }, confirmations::add
        )
        for (attempt in 0..1) {
            assertTrue(detector.startDetection(reports, { attempted.add(it); false }))
            repeat(4) { i ->
                val v = if (i % 2 == 0) 2f else -2f
                val t = 1_000L * attempt + i * 200L
                reports.value = if (attempt == 0) sample(t, v, 0f) else sample(t, 0f, v)
            }
            assertEquals(0, reports.subscriptionCount.value)
        }
        assertEquals(listOf(true, false), attempted)
        assertTrue(confirmations.isEmpty())
    }

    @Test fun stoppedDetectionCancelsPendingFeedbackAndAReplacementStartsFresh() {
        val reports = MutableStateFlow<AppleMotionReport?>(sample(0, 2f, 0f))
        val result = mutableListOf<Boolean>()
        val cues = mutableListOf<Boolean>()
        val confirmations = mutableListOf<Boolean>()
        val main = ManualDispatcher()
        val detector = GestureDetector(Dispatchers.Unconfined, main, { axis, _ -> cues += axis }, confirmations::add)
        assertFalse(detector.startDetection(reports, result::add, HeadGestures.None))
        assertTrue(detector.startDetection(reports, result::add))
        assertFalse(detector.startDetection(reports, result::add))
        for (i in 1..3) reports.value = sample(i * 200L, if (i % 2 == 0) 2f else -2f, 0f)
        main.runAll()
        assertTrue("The sample from before registration must not count", result.isEmpty())
        cues.clear()
        reports.value = sample(800, 2f, 0f)
        detector.stopDetection()
        assertTrue(detector.startDetection(reports, result::add))
        main.runAll()
        assertTrue(confirmations.isEmpty() && result.isEmpty() && cues.isEmpty())
        for (i in 5..8) reports.value = sample(i * 200L, 0f, if (i % 2 == 0) 2f else -2f)
        main.runAll()
        assertEquals(listOf(false), result)
        assertEquals(result, confirmations)
        assertEquals(listOf(false), cues)
        assertEquals(0, reports.subscriptionCount.value)
    }
}
