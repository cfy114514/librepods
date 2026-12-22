package me.kavishdevar.librepods.utils

import me.kavishdevar.librepods.data.batteryHistoryIdentity

internal data class TimerClock(val wall: Long, val elapsed: Long, val boot: Int)

internal data class SleepTimerRestoration(val record: SleepTimerRecord, val fireImmediately: Boolean)

internal enum class SleepTimerDeliveryAction { CLEAR, USE_PENDING, EARLY, BEGIN }

internal data class SleepTimerRecord(
    val token: String, val address: String, val mode: Int,
    val endWall: Long, val endElapsed: Long, val boot: Int,
    val deliveryWall: Long = 0, val deliveryElapsed: Long = 0
) {
    val delivering: Boolean get() = deliveryWall > 0
    fun valid(): Boolean = token.length in 1..64 &&
        NativeSleepTimer.validRecordFields(token, mode, endWall, endElapsed) &&
        batteryHistoryIdentity(address) == address
    fun matches(selected: String): Boolean = batteryHistoryIdentity(selected) == address
    fun remaining(clock: TimerClock): Long = remainingAt(endWall, endElapsed, clock)
    fun deliveryRemaining(clock: TimerClock): Long = remainingAt(deliveryWall, deliveryElapsed, clock, delivery = true)
    fun staleAfterReboot(clock: TimerClock, confirmedReboot: Boolean = false): Boolean =
        NativeSleepTimer.staleAfterReboot(endWall, boot, clock.wall, clock.boot, delivering, confirmedReboot)
    fun rebase(clock: TimerClock, confirmedReboot: Boolean = false): SleepTimerRecord =
        if (delivering) this else rebaseWith(clock, remainingAt(endWall, endElapsed, clock, forceWall = confirmedReboot))

    fun restoration(clock: TimerClock, confirmedReboot: Boolean): SleepTimerRestoration? {
        val remaining = NativeSleepTimer.restoreRemaining(
            endWall, endElapsed, deliveryWall, deliveryElapsed, boot,
            clock.wall, clock.elapsed, clock.boot, confirmedReboot
        )
        return when (remaining) {
            NativeSleepTimer.DISCARD_RESTORE -> null
            NativeSleepTimer.KEEP_DELIVERY -> SleepTimerRestoration(this, fireImmediately = true)
            else -> SleepTimerRestoration(rebaseWith(clock, remaining), fireImmediately = remaining == 0L)
        }
    }

    fun deliveryAction(clock: TimerClock): SleepTimerDeliveryAction =
        SleepTimerDeliveryAction.entries[NativeSleepTimer.planDelivery(
            endWall, endElapsed, deliveryWall, deliveryElapsed, boot, clock.wall, clock.elapsed, clock.boot
        )]

    fun beginDelivery(clock: TimerClock, graceMillis: Long): SleepTimerRecord {
        require(graceMillis > 0)
        return copy(boot = clock.boot, deliveryWall = clock.wall + graceMillis,
            deliveryElapsed = clock.elapsed + graceMillis)
    }

    private fun rebaseWith(clock: TimerClock, remaining: Long): SleepTimerRecord =
        copy(endWall = clock.wall + remaining, endElapsed = clock.elapsed + remaining, boot = clock.boot)

    private fun remainingAt(deadlineWall: Long, deadlineElapsed: Long, clock: TimerClock,
        forceWall: Boolean = false, delivery: Boolean = false): Long =
        NativeSleepTimer.remaining(deadlineWall, deadlineElapsed, boot, clock.wall, clock.elapsed, clock.boot,
            forceWall, delivery)
}

internal object NativeSleepTimer {
    init { System.loadLibrary("librepods_core") }

    const val DISCARD_RESTORE = -1L
    const val KEEP_DELIVERY = -2L

    external fun validRecordFields(token: String, mode: Int, endWall: Long, endElapsed: Long): Boolean
    external fun remaining(deadlineWall: Long, deadlineElapsed: Long, boot: Int, wall: Long, elapsed: Long,
        currentBoot: Int, forceWall: Boolean, delivery: Boolean): Long
    external fun staleAfterReboot(deadlineWall: Long, boot: Int, wall: Long, currentBoot: Int,
        delivering: Boolean, confirmedReboot: Boolean): Boolean
    external fun restoreRemaining(deadlineWall: Long, deadlineElapsed: Long, deliveryWall: Long,
        deliveryElapsed: Long, boot: Int, wall: Long, elapsed: Long, currentBoot: Int, confirmedReboot: Boolean): Long
    external fun planDelivery(deadlineWall: Long, deadlineElapsed: Long, deliveryWall: Long,
        deliveryElapsed: Long, boot: Int, wall: Long, elapsed: Long, currentBoot: Int): Int
}

/** The UI displays whole remaining minutes; wake at their boundary instead of every second. */
internal fun sleepTimerRefreshDelay(endAt: Long, now: Long): Long {
    val remaining = (endAt - now).coerceAtLeast(0)
    return if (remaining == 0L) 0 else (remaining - 1) % 60_000 + 1
}

internal fun remainingTimerMinutes(endAt: Long, now: Long): Long =
    ((endAt - now).coerceAtLeast(0L) + 59_999L) / 60_000L
