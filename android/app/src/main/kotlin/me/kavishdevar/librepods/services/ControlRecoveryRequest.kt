package me.kavishdevar.librepods.services

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.devices.AppleDevice

/** Called on Main. Keep profile lookups on Main and permission, bond and socket work off it.
 * [current] only reads thread-safe in-memory state and also runs during socket replacement.
 */
internal suspend fun AppleDevice.recoverWhileAttached(
    retry: ControlRecovery,
    current: (tappedAt: Long) -> Boolean,
    attached: () -> Boolean,
    paired: () -> Boolean
): Long? {
    val tappedAt = SystemClock.elapsedRealtime()
    fun allowed() = current(tappedAt) && SystemClock.elapsedRealtime() - tappedAt in 0L until 4_000L
    fun ready() = aacp.controlRecovery.value === retry && allowed() && attached()
    if (!ready() || !withContext(Dispatchers.IO) { paired() } || !ready()) return null
    return withContext(Dispatchers.IO) { recoverControls(retry, ::allowed) }
}
