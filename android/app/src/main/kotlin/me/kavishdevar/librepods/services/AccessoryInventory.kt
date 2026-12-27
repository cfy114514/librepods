package me.kavishdevar.librepods.services

import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress

/**
 * Main owns the current batch and per-address work. The only worker operations
 * are platform reads. A Binder call can return long after cancellation.
 */
internal class AccessoryInventory<T : Any>(
    private val main: CoroutineScope,
    private val current: () -> Boolean,
    private val loading: (Boolean) -> Unit,
    private val known: (MacAddress) -> Boolean,
    private val read: (T, confirmed: Boolean) -> ControlReport?,
    private val deliver: (T, fromProfile: Boolean, result: ControlReport?, cached: ControlReport) -> Unit,
    private val failed: (RuntimeException) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(4)
) {
    private class Batch {
        val changed = mutableSetOf<MacAddress>()
        var job: Job? = null
    }

    private class Pending(var profile: Boolean, var result: ControlReport?) {
        var job: Job? = null
    }

    private var batch: Batch? = null
    private val pending = mutableMapOf<MacAddress, Pending>()
    private val _incomplete = MutableStateFlow(false)
    val incomplete = _incomplete.asStateFlow()

    private fun updateLoading() = loading(batch != null || pending.isNotEmpty())

    private inline fun <V> CoroutineScope.tryRead(block: () -> V): V? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        // A failed Binder call can still resume a cancelled child with the
        // original exception. The service itself may already own a new session.
        if (isActive && current()) {
            _incomplete.value = true
            failed(e)
        }
        null
    }

    @MainThread
    fun refresh(readPairs: () -> Map<MacAddress, T>?, reconcile: (Set<MacAddress>) -> Unit) {
        if (!main.isActive || !current()) return
        val previous = batch
        val snapshot = Batch()
        batch = snapshot
        previous?.job?.cancel()
        updateLoading()
        _incomplete.value = false
        snapshot.job = main.launch {
            try {
                // A failed snapshot says nothing about the existing pairings.
                val pairs = tryRead { withContext(io) { readPairs() } }
                if (batch !== snapshot || !current()) return@launch
                if (pairs == null) {
                    _incomplete.value = true
                    return@launch
                }
                // Newer broadcasts win, both when adding and when removing a pair.
                val retained = pairs.keys + snapshot.changed
                for (address in pending.keys - retained) pending.remove(address)?.job?.cancel()
                reconcile(retained)
                for ((address, peer) in pairs) {
                    if (address !in snapshot.changed && !known(address)) discover(address, peer)
                }
            } finally {
                if (batch === snapshot) {
                    batch = null
                    updateLoading()
                }
            }
        }
    }

    @MainThread fun paired(address: MacAddress, peer: T) {
        if (!main.isActive || !current()) return
        // A read started during pairing may already have observed BOND_BONDING.
        // Keep the profile event, but require service evidence for the new bond.
        val previous = pending.remove(address)
        previous?.job?.cancel()
        discover(address, peer, fromProfile = previous?.profile == true)
    }

    @MainThread
    fun discover(
        address: MacAddress,
        peer: T,
        fromProfile: Boolean = false,
        result: ControlReport? = null,
        verifiedCache: Boolean = false
    ) {
        if (!main.isActive || !current()) return
        batch?.changed?.add(address)
        val existing = pending[address]
        if (verifiedCache || known(address)) {
            // A manual check already verified the bond and cached service on IO.
            // Registered owners recheck pairing on IO before opening a socket.
            pending.remove(address)?.job?.cancel()
            main.tryRead { deliver(peer, fromProfile || existing?.profile == true, result, ControlReport.AVAILABLE) }
            updateLoading()
            return
        }
        if (existing != null) {
            existing.profile = existing.profile || fromProfile
            if (result != null && existing.result != ControlReport.AVAILABLE) existing.result = result
            return
        }

        val request = Pending(fromProfile, result)
        pending[address] = request
        updateLoading()
        request.job = main.launch {
            try {
                val cached = tryRead { withContext(io) { read(peer, result == ControlReport.AVAILABLE) } }
                    ?: return@launch
                if (pending[address] !== request || !current()) return@launch
                // Start any Room restore before ending this device's loading state.
                tryRead { deliver(peer, request.profile, request.result, cached) }
            } finally {
                if (pending[address] === request) {
                    pending.remove(address)
                    updateLoading()
                }
            }
        }
    }

    @MainThread fun detached(address: MacAddress) {
        val request = pending[address] ?: return
        // A stale SDP reply may not supply evidence for a subsequent connection.
        if (request.result != null) forget(address) else request.profile = false
    }

    @MainThread fun forget(address: MacAddress) {
        batch?.changed?.add(address)
        pending.remove(address)?.job?.cancel()
        updateLoading()
    }

    @MainThread fun reset() {
        val previous = batch
        batch = null
        previous?.job?.cancel()
        val old = pending.values.toList()
        pending.clear()
        old.forEach { it.job?.cancel() }
        _incomplete.value = false
        updateLoading()
    }
}
