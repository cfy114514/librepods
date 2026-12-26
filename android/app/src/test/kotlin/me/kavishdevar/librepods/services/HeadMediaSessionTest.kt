package me.kavishdevar.librepods.services

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.utils.HeadTracking
import org.junit.Assert.*
import org.junit.Test

class HeadMediaSessionTest {
    private var now = 0L
    private val tracker = HeadTracking()
    private val reports = MutableStateFlow(tracker.motionReport.value)
    private val calls = MutableStateFlow(false)
    private val delivered = mutableListOf<StemAction>()
    private val confirmed = mutableListOf<StemAction>()
    private var eligible = true
    private var switchDuringSend = false
    private var reject = false
    private var switchOnValidation = false
    private val player = HeadMediaSession(
        HeadMediaActions(), reports, calls, { eligible },
        send = { action, time, valid ->
            assertEquals(now, time)
            if (switchDuringSend) eligible = false
            if (!reject && valid()) {
                delivered.add(action)
                if (switchOnValidation) eligible = false
                true
            } else false
        },
        clock = { now }
    )
    private fun step(i: Int) {
        now = i * 200L
        val frame = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
        frame.put(9, 5)
        frame.putLong(12, now * 1_000L)
        frame.putShort(20, 1)
        frame.putShort(30, if (i % 2 == 0) 1024 else -1024)
        tracker.updateFromPayload(frame.array(), null)
        reports.value = tracker.motionReport.value
    }

    private fun assertStopped() {
        assertEquals(0, reports.subscriptionCount.value)
        assertEquals(0, calls.subscriptionCount.value)
    }

    @Test fun requiresFreshSamplesAndStopsEvenDuringSilence() = runBlocking {
        step(0)
        val job = launch(Dispatchers.Unconfined) { player.listen(confirmed::add) }
        for (i in 1..3) step(i)
        assertTrue(delivered.isEmpty())
        step(4)
        assertEquals(listOf(StemAction.PLAY_PAUSE), delivered)
        assertEquals(delivered, confirmed)
        calls.value = true
        assertTrue(job.isCompleted)
        calls.value = false
        player.listen(confirmed::add)
        assertStopped()
        repeat(8) { step(5 + it) }
        assertEquals(1, delivered.size)
    }

    @Test fun leavingTheScreenRetiresTheListenerSynchronously() = stopBeforeLast { player.stop() }
    @Test fun serviceOrOwnerReplacementInvalidatesTheGesture() = stopBeforeLast { eligible = false }
    @Test fun aCallTakesPriorityBeforeTheLastFrame() = stopBeforeLast { calls.value = true }
    @Test fun replacementBetweenRouteLookupAndDispatchRejectsTheCommand() =
        stopBeforeLast { switchDuringSend = true }
    @Test fun dispatchFailureNeverShowsASuccessAndEndsTheSession() = stopBeforeLast { reject = true }
    @Test fun aLostSubscriptionCannotShowFeedbackAfterDispatch() =
        stopBeforeLast(deliveredCount = 1) { switchOnValidation = true }
    @Test fun resettingTheStreamClearsThePendingMotion() = stopBeforeLast { reports.value = null }

    private fun stopBeforeLast(deliveredCount: Int = 0, interrupt: () -> Unit) = runBlocking {
        val job = launch(Dispatchers.Unconfined) { player.listen(confirmed::add) }
        for (i in 1..3) step(i)
        interrupt()
        step(4)
        try {
            assertTrue("Listener still active", job.isCompleted)
            assertTrue(confirmed.isEmpty())
            assertEquals(deliveredCount, delivered.size)
            assertStopped()
        } finally {
            job.cancel()
        }
    }
}
