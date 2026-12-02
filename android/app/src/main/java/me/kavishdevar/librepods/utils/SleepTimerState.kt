package me.kavishdevar.librepods.utils

import me.kavishdevar.librepods.data.batteryHistoryIdentity

internal data class TimerClock(val wall: Long, val elapsed: Long, val boot: Int)

internal data class SleepTimerRecord(
    val token: String, val address: String, val mode: Int,
    val endWall: Long, val endElapsed: Long, val boot: Int,
    val deliveryWall: Long = 0, val deliveryElapsed: Long = 0
) {
    val delivering: Boolean get() = deliveryWall > 0
    fun valid(): Boolean = token.matches(Regex("[A-Za-z0-9-]{1,64}")) &&
        batteryHistoryIdentity(address) == address && mode in 1..4 && endWall > 0 && endElapsed >= 0
    fun matches(selected: String): Boolean = batteryHistoryIdentity(selected) == address
    fun remaining(clock: TimerClock): Long = remainingAt(endWall, endElapsed, clock)
    fun deliveryRemaining(clock: TimerClock): Long = remainingAt(deliveryWall, deliveryElapsed, clock, delivery = true)
    fun staleAfterReboot(clock: TimerClock, confirmedReboot: Boolean = false): Boolean =
        NativeSleepTimer.staleAfterReboot(endWall, boot, clock.wall, clock.boot, delivering, confirmedReboot)
    fun rebase(clock: TimerClock, confirmedReboot: Boolean = false): SleepTimerRecord =
        if (delivering) this else remainingAt(endWall, endElapsed, clock, forceWall = confirmedReboot).let {
            copy(endWall = clock.wall + it, endElapsed = clock.elapsed + it, boot = clock.boot)
        }
    fun beginDelivery(clock: TimerClock, graceMillis: Long): SleepTimerRecord {
        require(graceMillis > 0)
        return copy(boot = clock.boot, deliveryWall = clock.wall + graceMillis,
            deliveryElapsed = clock.elapsed + graceMillis)
    }

    private fun remainingAt(deadlineWall: Long, deadlineElapsed: Long, clock: TimerClock,
        forceWall: Boolean = false, delivery: Boolean = false): Long =
        NativeSleepTimer.remaining(deadlineWall, deadlineElapsed, boot, clock.wall, clock.elapsed, clock.boot,
            forceWall, delivery)
}

private object NativeSleepTimer {
    init { System.loadLibrary("librepods_core") }

    external fun remaining(deadlineWall: Long, deadlineElapsed: Long, boot: Int, wall: Long, elapsed: Long,
        currentBoot: Int, forceWall: Boolean, delivery: Boolean): Long
    external fun staleAfterReboot(deadlineWall: Long, boot: Int, wall: Long, currentBoot: Int,
        delivering: Boolean, confirmedReboot: Boolean): Boolean
}

/** The UI displays whole remaining minutes; wake at their boundary instead of every second. */
internal fun sleepTimerRefreshDelay(endAt: Long, now: Long): Long {
    val remaining = (endAt - now).coerceAtLeast(0)
    return if (remaining == 0L) 0 else (remaining - 1) % 60_000 + 1
}
