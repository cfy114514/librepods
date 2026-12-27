package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.os.ParcelUuid
import android.os.Parcelable
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.bluetooth.MacAddress

internal enum class ControlReport { AVAILABLE, NOT_LISTED, UNKNOWN }

private val aacp = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

internal fun controlReport(services: Array<out Parcelable>?): ControlReport = when {
    services.isNullOrEmpty() -> ControlReport.UNKNOWN
    services.any { it == aacp } -> ControlReport.AVAILABLE
    else -> ControlReport.NOT_LISTED
}

internal fun Intent.controlReport() = controlReport(
    IntentCompat.getParcelableArrayExtra(this, BluetoothDevice.EXTRA_UUID, ParcelUuid::class.java)
)

/** Null means the owner may not use this pair. An empty cache can still be queried. */
@WorkerThread
@SuppressLint("MissingPermission")
internal fun Context.readPairedServices(pair: BluetoothDevice, confirmed: Boolean): ControlReport? {
    if (!hasBluetoothAccess() || pair.bondState != BluetoothDevice.BOND_BONDED) return null
    if (confirmed) return ControlReport.AVAILABLE
    return controlReport(pair.uuids)
}

/** Resolve only bonded accessories. A Bluetooth name or an audio profile alone is insufficient. */
internal class AccessoryServices(
    private val main: CoroutineScope,
    private val now: () -> Long = SystemClock::elapsedRealtime
) {
    private class Query(val started: Long) {
        val answered = CompletableDeferred<ControlReport>()
    }
    private val pending = mutableMapOf<MacAddress, Query>()

    // Android may send the result before BluetoothDevice.getUuids() reflects it. A failed
    // ACTION_UUID must end this request, never synchronously start another SDP query.
    @MainThread
    fun supportsAacp(
        address: MacAddress,
        attached: Boolean,
        result: ControlReport?,
        cached: ControlReport,
        fetch: suspend (current: () -> Boolean) -> Boolean
    ): Boolean {
        if (result != null) {
            // Android may finish SDP after another host took the pair. Do not
            // resurrect it from the delayed result or from the same stale cache.
            if (!attached) {
                forget(address)
                return false
            }
            val report = if (cached == ControlReport.AVAILABLE) cached else result
            pending.remove(address)?.answered?.complete(report)
            return report == ControlReport.AVAILABLE
        }
        if (cached == ControlReport.AVAILABLE) {
            pending.remove(address)?.answered?.complete(ControlReport.AVAILABLE)
            return true
        }
        if (cached == ControlReport.UNKNOWN && attached) {
            // Use the next connection event to recover from lost broadcasts, without a timer.
            val time = now()
            if (main.isActive && active(address, time) == null) {
                // Android can broadcast a result before the Binder call returns.
                // Let a manual recheck share that result even during submission.
                val query = Query(time)
                pending[address] = query
                main.launch {
                    var accepted = false
                    try {
                        val current = {
                            isActive && !query.answered.isCompleted && now() - time in 0L until SDP_TIMEOUT_MS
                        }
                        if (current()) accepted = fetch(current)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: RuntimeException) {
                        // The stack or permission may disappear during submission.
                    } finally {
                        if (!accepted && pending[address] === query) forget(address)
                    }
                }
            }
        }
        return false
    }

    private fun active(address: MacAddress, time: Long): Query? {
        val query = pending[address] ?: return null
        if (time - query.started in 0L until SDP_TIMEOUT_MS) return query
        forget(address)
        return null
    }

    @SuppressLint("MissingPermission")
    @MainThread
    suspend fun inspect(
        context: Context,
        pair: BluetoothDevice,
        current: () -> Boolean,
        onCached: () -> Unit,
    ): ControlReport {
        val known = withContext(Dispatchers.IO) { context.readPairedServices(pair, false) }
            ?: return ControlReport.UNKNOWN
        if (!current()) return ControlReport.UNKNOWN
        if (known == ControlReport.AVAILABLE) {
            onCached()
            return ControlReport.AVAILABLE
        }
        return recheck(MacAddress(pair.address)) { context.requestAccessoryServices(pair, current) }
    }

    /**
     * A user can ask Android to refresh an incomplete service cache. Share an
     * in-flight lookup, including its original deadline. Only supportsAacp
     * can admit a pair, even if the result arrives before fetch returns.
     */
    @MainThread
    suspend fun recheck(address: MacAddress, fetch: suspend () -> Boolean): ControlReport {
        val time = now()
        val existing = active(address, time)
        val query = existing ?: Query(time).also { pending[address] = it }
        val remaining = SDP_TIMEOUT_MS - (time - query.started)
        return try {
            withTimeoutOrNull(remaining) {
                if (existing == null && !fetch() && !query.answered.isCompleted)
                    return@withTimeoutOrNull ControlReport.UNKNOWN
                query.answered.await()
            } ?: ControlReport.UNKNOWN
        } finally {
            if (existing == null && pending[address] === query) forget(address)
        }
    }

    @MainThread fun forget(address: MacAddress) {
        pending.remove(address)?.answered?.complete(ControlReport.UNKNOWN)
    }

    @MainThread fun reset() {
        val old = pending.values.toList()
        pending.clear()
        old.forEach { it.answered.complete(ControlReport.UNKNOWN) }
    }

    private companion object {
        const val SDP_TIMEOUT_MS = 15_000L
    }
}

@SuppressLint("MissingPermission")
internal suspend fun Context.requestAccessoryServices(pair: BluetoothDevice, current: () -> Boolean) =
    withContext(Dispatchers.IO) {
        current() && hasBluetoothAccess() && pair.bondState == BluetoothDevice.BOND_BONDED &&
            current() && pair.fetchUuidsWithSdp()
    }
