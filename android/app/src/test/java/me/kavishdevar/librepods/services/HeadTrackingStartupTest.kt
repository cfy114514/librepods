package me.kavishdevar.librepods.services

import org.junit.Assert.*
import org.junit.Test

class HeadTrackingStartupTest {
    @Test fun silentStartRetriesOnceThenReportsUnavailable() {
        val startup = HeadTrackingStartup<Any>()
        val preferred = Any()
        startup.begin(preferred)
        assertEquals(HeadTrackingStatus.STARTING, startup.status.value)
        assertTrue(startup.timedOut(preferred, canRetry = true))
        assertFalse(startup.timedOut(preferred, canRetry = true))
        val fallback = Any()
        startup.begin(fallback)
        assertFalse(startup.timedOut(fallback, canRetry = false))
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
        // A late sensor sample is still usable, even after the startup deadline.
        startup.received(fallback)
        assertEquals(HeadTrackingStatus.RECEIVING, startup.status.value)
    }

    @Test fun retryableTimeoutKeepsStartingAndAllowsMotionBeforeTheRetryBegins() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        startup.begin(request)
        assertTrue(startup.timedOut(request, canRetry = true))
        assertSame(request, startup.applied)
        assertEquals(HeadTrackingStatus.STARTING, startup.status.value)

        assertFalse(startup.timedOut(request, canRetry = false))
        assertEquals(HeadTrackingStatus.STARTING, startup.status.value)
        startup.received(request)
        assertEquals(HeadTrackingStatus.RECEIVING, startup.status.value)
    }

    @Test fun confirmedSensorStreamDoesNotRetry() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        startup.begin(request)
        startup.received(request)
        assertFalse(startup.timedOut(request, canRetry = true))
        assertEquals(HeadTrackingStatus.RECEIVING, startup.status.value)
    }

    @Test fun failedRetryStopsWaitingButLateSamplesCanRecover() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        startup.begin(request)
        startup.failed()
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
        assertFalse(startup.timedOut(request, canRetry = true))
        startup.received(request)
        assertEquals(HeadTrackingStatus.RECEIVING, startup.status.value)
    }

    @Test fun failureAfterReceivingKeepsTheBindingWithoutRearmingItsTimeout() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        startup.begin(request)
        startup.received(request)
        startup.failed()
        assertSame(request, startup.applied)
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
        startup.received(Any())
        assertFalse(startup.timedOut(request, canRetry = true))
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)

        startup.received(request)
        assertEquals(HeadTrackingStatus.RECEIVING, startup.status.value)
    }

    @Test fun replacementRejectsOldTimersAndSamplesEvenForEqualRequests() {
        val startup = HeadTrackingStartup<String>()
        val old = String(charArrayOf('a'))
        val replacement = String(charArrayOf('a'))
        assertEquals(old, replacement)
        startup.begin(old)
        startup.begin(replacement)
        startup.received(old)
        assertEquals(HeadTrackingStatus.STARTING, startup.status.value)
        assertFalse(startup.timedOut(old, canRetry = true))
        assertTrue(startup.timedOut(replacement, canRetry = true))
    }

    @Test fun disconnectOrStopCannotBeResurrectedByOldWork() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        startup.begin(request)
        startup.clear()
        startup.received(request)
        assertFalse(startup.timedOut(request, canRetry = true))
        assertEquals(HeadTrackingStatus.INACTIVE, startup.status.value)
        startup.clear(HeadTrackingStatus.UNAVAILABLE)
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
    }

    @Test fun disabledRequestKeepsItsBindingWithTheSampleAndTimeoutGateClosed() {
        val startup = HeadTrackingStartup<Any>()
        val enabled = Any()
        val disabled = Any()
        startup.begin(enabled)
        startup.begin(disabled, enabled = false)
        assertSame(disabled, startup.applied)
        for (request in listOf(enabled, disabled)) {
            startup.received(request)
            assertFalse(startup.timedOut(request, canRetry = true))
        }
        assertEquals(HeadTrackingStatus.INACTIVE, startup.status.value)

        startup.failed()
        startup.received(disabled)
        assertFalse(startup.timedOut(disabled, canRetry = true))
        assertSame(disabled, startup.applied)
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
    }

    @Test fun clearingPublishesTheRequestedStatusWithoutArmingTheRetainedBinding() {
        val startup = HeadTrackingStartup<Any>()
        val request = Any()
        for (status in HeadTrackingStatus.entries) {
            startup.begin(request)
            startup.clear(status)
            assertSame(request, startup.applied)
            startup.received(request)
            assertFalse(startup.timedOut(request, canRetry = true))
            assertEquals(status, startup.status.value)
        }
        startup.clear(HeadTrackingStatus.UNAVAILABLE, forgetApplied = true)
        assertNull(startup.applied)
        startup.received(request)
        assertEquals(HeadTrackingStatus.UNAVAILABLE, startup.status.value)
    }
}
