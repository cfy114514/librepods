package me.kavishdevar.librepods.audio

import me.kavishdevar.librepods.services.CaptureStartError
import me.kavishdevar.librepods.services.dispatchCapture
import org.junit.Assert.*
import org.junit.Test

class CaptureDispatchTest {
    private val mic = ExclusiveMicrophone()
    private val sessions = LiveListenSessions()
    private val lease = sessions.begin()!!
    private val errors = mutableListOf<CaptureStartError>()
    private lateinit var expiry: Runnable

    private fun dispatch(
        permission: () -> Boolean = { true },
        launch: () -> Boolean = { true },
        schedule: (Runnable) -> Boolean = { expiry = it; true }
    ) = mic.dispatchCapture(lease, permission, launch, schedule) {
        errors += it
        sessions.finish(lease)
    }

    @Test fun missingServiceDoesNotLeaveMicrophoneReserved() {
        dispatch(launch = { false })
        assertEquals(listOf(CaptureStartError.SERVICE), errors)
        assertEquals(CapturePhase.IDLE, sessions.state.value.phase)
        assertFalse(mic.claim(lease))
        assertTrue(mic.acquire(sessions.begin()!!))
    }

    @Test fun revokedPermissionDoesNotBlockOtherFeatures() {
        dispatch(launch = { throw SecurityException() })
        assertEquals(listOf(CaptureStartError.PERMISSION), errors)
        assertTrue(mic.acquire(Any()))
    }

    @Test fun failedExpirySchedulingCannotLeakTheReservation() {
        dispatch(schedule = { false })
        assertEquals(listOf(CaptureStartError.SERVICE), errors)
        assertTrue(mic.acquire(Any()))
    }

    @Test fun lostCommandExpiresOnlyOnceAndDismissesLateStarts() {
        dispatch()
        assertFalse(mic.acquire(Any()))
        expiry.run()
        val replacement = sessions.begin()!!
        assertTrue(mic.acquire(replacement))
        assertFalse(mic.claim(lease))
        expiry.run()
        assertEquals(listOf(CaptureStartError.SERVICE), errors)
        assertTrue(mic.claim(replacement))
    }

    @Test fun claimedAndSubsequentlyReplacedWorkersAreImmuneToThePendingTimeout() {
        dispatch()
        assertTrue(mic.claim(lease))
        expiry.run()
        assertFalse(mic.acquire(Any()))
        mic.release(lease)
        assertTrue(mic.acquire(Any()))
        expiry.run()
        assertTrue(errors.isEmpty())
        assertFalse(mic.acquire(Any()))
    }

    @Test fun busyCaptureDoesNotStartAnotherServiceOrReleaseItsOwner() {
        val other = Any()
        assertTrue(mic.acquire(other))
        dispatch(launch = { fail("must not launch"); false })
        assertEquals(listOf(CaptureStartError.BUSY), errors)
        assertTrue(mic.claim(other))
    }
}
