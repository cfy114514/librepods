package me.kavishdevar.librepods.utils

import org.junit.Assert.*
import org.junit.Test

class SleepTimerStateTest {
    private val clock = TimerClock(1_000_000, 100_000, 4)
    private val record = SleepTimerRecord("task-1", "AA:BB:CC:DD:EE:FF", 3, clock.wall + 60_000, clock.elapsed + 60_000, 4)

    @Test fun clockChangesDoNotShortenOrExtendAnIntervalDuringTheSameBoot() {
        assertEquals(50_000L, record.remaining(TimerClock(clock.wall + 7_200_000, clock.elapsed + 10_000, 4)))
        assertEquals(50_000L, record.remaining(TimerClock(clock.wall - 7_200_000, clock.elapsed + 10_000, 4)))
    }
    @Test fun timeChangeRebasesPersistedWallDeadlineForALaterReboot() {
        val changed = TimerClock(clock.wall + 7_200_000, clock.elapsed + 10_000, 4)
        val rebased = record.rebase(changed)
        assertEquals(changed.wall + 50_000, rebased.endWall)
        val reboot = TimerClock(changed.wall + 20_000, 5_000, 5)
        assertEquals(30_000L, rebased.remaining(reboot))
        assertFalse(rebased.staleAfterReboot(reboot))
        assertEquals(35_000L, rebased.rebase(reboot).endElapsed)
    }
    @Test fun overdueOrAlreadyDeliveringTimersDoNotReplayAfterAReboot() {
        assertTrue(record.staleAfterReboot(TimerClock(clock.wall + 100_000, 5_000, 5)))
        val pending = record.beginDelivery(TimerClock(clock.wall + 60_000, clock.elapsed + 60_000, 4), 30_000)
        assertEquals(30_000L, pending.deliveryRemaining(TimerClock(clock.wall + 60_000, clock.elapsed + 60_000, 4)))
        assertEquals(0L, pending.deliveryRemaining(TimerClock(clock.wall + 61_000, 5_000, 5)))
        assertTrue(pending.staleAfterReboot(TimerClock(clock.wall + 61_000, 5_000, 5)))
    }
    @Test fun deliveryWindowUsesMonotonicTimeAndEndsWithoutAnIndefiniteReconnectAction() {
        val pending = record.beginDelivery(clock, 30_000)
        assertEquals(20_000L, pending.deliveryRemaining(TimerClock(clock.wall - 1_000_000, clock.elapsed + 10_000, 4)))
        assertEquals(0L, pending.deliveryRemaining(TimerClock(clock.wall, clock.elapsed + 30_000, 4)))
    }
    @Test fun identityAndModeMustBeValidAndMatchTheSelectedEarphones() {
        assertTrue(record.valid())
        assertTrue(record.matches("aa:bb:cc:dd:ee:ff"))
        assertFalse(record.matches("11:22:33:44:55:66"))
        assertFalse(record.copy(address = "").valid())
        assertFalse(record.copy(mode = 0).valid())
        assertFalse(record.copy(token = "invalid/path").valid())
    }
    @Test fun missingBootCounterFallsBackToWallTime() {
        val fallback = record.copy(boot = -1)
        assertEquals(40_000L, fallback.remaining(TimerClock(clock.wall + 20_000, 1, -1)))
    }
    @Test fun deliveryFallsBackToWallTimeOnlyWhenBootChangeIsUnknown() {
        val pending = record.beginDelivery(clock, 30_000)
        val unknownBoot = TimerClock(clock.wall + 1_000, clock.elapsed + 31_000, -1)
        assertEquals(29_000L, pending.deliveryRemaining(unknownBoot))
        assertFalse(pending.staleAfterReboot(unknownBoot))
        val nextBoot = unknownBoot.copy(boot = clock.boot + 1)
        assertEquals(0L, pending.deliveryRemaining(nextBoot))
        assertTrue(pending.staleAfterReboot(nextBoot))
    }
    @Test fun deadlineDifferencesWrapBeforeClampingToZero() {
        val oversized = record.copy(endWall = Long.MAX_VALUE, endElapsed = Long.MAX_VALUE)
        assertEquals(0L, oversized.remaining(clock.copy(elapsed = -1)))
        assertEquals(0L, oversized.remaining(clock.copy(wall = -1, boot = -1)))
        val pending = oversized.copy(deliveryWall = Long.MAX_VALUE)
        assertEquals(0L, pending.deliveryRemaining(clock.copy(wall = -1, boot = -1)))
    }
    @Test fun confirmedRebootDiscardsOverdueTimersWhenEitherBootCounterIsUnavailable() {
        for (savedBoot in listOf(-1, 4)) for (currentBoot in listOf(-1, 4)) {
            val overdue = record.copy(boot = savedBoot)
            val now = TimerClock(record.endWall + 1, 1, currentBoot)
            assertTrue(overdue.staleAfterReboot(now, confirmedReboot = true))
        }
    }
    @Test fun confirmedRebootDiscardsPendingDeliveryEvenWhenItsWallWindowIsStillOpen() {
        val pending = record.copy(boot = -1).beginDelivery(clock.copy(boot = -1), 30_000)
        val reboot = TimerClock(clock.wall + 1_000, 1, -1)
        assertEquals(29_000L, pending.deliveryRemaining(reboot))
        assertTrue(pending.staleAfterReboot(reboot, confirmedReboot = true))
    }
    @Test fun confirmedRebootPreservesFutureTimersUsingWallTimeEvenWithAnEqualBootCounter() {
        for (boot in listOf(-1, 4)) {
            val future = record.copy(boot = boot)
            val reboot = TimerClock(clock.wall + 20_000, 1_000, boot)
            assertFalse(future.staleAfterReboot(reboot, confirmedReboot = true))
            val restored = future.rebase(reboot, confirmedReboot = true)
            assertEquals(future.endWall, restored.endWall)
            assertEquals(41_000L, restored.endElapsed)
            assertEquals(boot, restored.boot)
        }
    }
    @Test fun NormalRestoreDoesNotTreatADueTimerAsRebootedWhenCounterIsUnavailable() {
        val due = record.copy(boot = -1)
        val now = TimerClock(record.endWall + 1, 1, -1)
        assertFalse(due.staleAfterReboot(now))
        assertEquals(0L, due.rebase(now).remaining(now))
    }
    @Test fun restorationRetainsPendingRecordOnlyBeforeItsExactDeliveryDeadline() {
        val pending = record.beginDelivery(clock, 30_000)
        val beforeExpiry = clock.copy(elapsed = clock.elapsed + 29_999)
        val restored = requireNotNull(pending.restoration(beforeExpiry, confirmedReboot = false))
        assertSame(pending, restored.record)
        assertTrue(restored.fireImmediately)
        assertEquals(SleepTimerDeliveryAction.USE_PENDING, pending.deliveryAction(beforeExpiry))
        assertNull(pending.restoration(beforeExpiry, confirmedReboot = true))

        val expiry = beforeExpiry.copy(elapsed = beforeExpiry.elapsed + 1)
        assertNull(pending.restoration(expiry, confirmedReboot = false))
        assertEquals(SleepTimerDeliveryAction.CLEAR, pending.deliveryAction(expiry))
    }
    @Test fun restorationAndDeliveryKeepDueBoundaryAndWrappedClockArithmetic() {
        val early = clock.copy(elapsed = record.endElapsed - 1)
        assertFalse(requireNotNull(record.restoration(early, confirmedReboot = false)).fireImmediately)
        assertEquals(SleepTimerDeliveryAction.EARLY, record.deliveryAction(early))
        val due = early.copy(elapsed = early.elapsed + 1)
        assertTrue(requireNotNull(record.restoration(due, confirmedReboot = false)).fireImmediately)
        assertEquals(SleepTimerDeliveryAction.BEGIN, record.deliveryAction(due))
        assertNull(record.restoration(due.copy(wall = record.endWall), confirmedReboot = true))

        val wrapped = record.copy(endWall = Long.MAX_VALUE, endElapsed = Long.MAX_VALUE)
        val negativeClock = clock.copy(elapsed = -1)
        assertTrue(requireNotNull(wrapped.restoration(negativeClock, confirmedReboot = false)).fireImmediately)
        assertEquals(SleepTimerDeliveryAction.BEGIN, wrapped.deliveryAction(negativeClock))
    }

    @Test fun minuteBoundaryRefreshPreservesEveryDisplayedMinuteWithSixtyTicksPerHour() {
        val endAt = 3_600_000L
        var now = 0L
        var ticks = 0
        val seen = mutableListOf<Long>()
        while (now < endAt) {
            seen.add(SleepTimerManager.remainingMinutes(endAt, now))
            val pause = sleepTimerRefreshDelay(endAt, now)
            assertTrue(pause in 1..60_000)
            now += pause; ticks++
        }
        assertEquals(60, ticks)
        assertEquals((60L downTo 1L).toList(), seen)
        assertEquals(0L, sleepTimerRefreshDelay(endAt, now))
        assertEquals(500L, sleepTimerRefreshDelay(60_500, 0))
    }
}
