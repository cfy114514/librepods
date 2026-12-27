package me.kavishdevar.librepods.services

import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress

/** Service discovery can complete the first attachment but is never a new audio connection. */
internal enum class AccessoryDiscovery(val attached: Boolean) {
    BONDED(false), PROFILE_CONNECTED(true), SERVICES_WHILE_ATTACHED(true)
}

/**
 * Main-thread ownership of paired devices. Loading is asynchronous. A removed pair cannot
 * finish publishing from an old Room read, even when immediately paired again.
 */
internal class AccessoryRegistry<T : Any>(
    private val parent: CoroutineScope,
    private val restore: suspend (T) -> Unit,
    private val publish: (T, CoroutineScope) -> Unit,
    private val connect: (T) -> Unit,
    private val retire: (T) -> Unit,
    private val failed: (Exception) -> Unit,
    private val main: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    private enum class Phase { LOADING, FAILED, READY }
    private inner class Entry(val device: T, var connectWhenReady: Boolean) {
        val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext.job))
        var phase = Phase.LOADING
    }

    private val tracked = mutableMapOf<MacAddress, Entry>()
    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()
    private val _readFailed = MutableStateFlow(false)
    val readFailed = _readFailed.asStateFlow()
    private var discovering = false

    @MainThread fun contains(address: MacAddress) = address in tracked

    @MainThread fun discovering(active: Boolean) {
        if (discovering == active) return
        discovering = active
        refresh()
    }

    private fun refresh() {
        _loading.value = discovering || tracked.values.any { it.phase == Phase.LOADING }
        _readFailed.value = tracked.values.any { it.phase == Phase.FAILED }
    }

    @MainThread fun discover(address: MacAddress, event: AccessoryDiscovery, create: () -> T?) {
        val previous = tracked[address]
        if (previous != null) {
            if (event == AccessoryDiscovery.PROFILE_CONNECTED) {
                if (previous.phase == Phase.READY) connect(previous.device)
                else previous.connectWhenReady = true
            }
            return
        }
        val entry = Entry(create() ?: return, event.attached)
        tracked[address] = entry
        load(address, entry)
    }

    private fun load(address: MacAddress, entry: Entry) {
        entry.phase = Phase.LOADING
        refresh()
        entry.scope.launch {
            val error = try {
                restore(entry.device)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            withContext(main) {
                if (tracked[address] !== entry) return@withContext
                if (error != null) {
                    entry.phase = Phase.FAILED
                    failed(error)
                } else {
                    entry.phase = Phase.READY
                    publish(entry.device, entry.scope)
                    if (entry.connectWhenReady && tracked[address] === entry) connect(entry.device)
                }
                refresh()
            }
        }
    }

    @MainThread fun retry() {
        tracked.filterValues { it.phase == Phase.FAILED }.forEach { (address, entry) -> load(address, entry) }
    }

    @MainThread fun disconnected(address: MacAddress) {
        tracked[address]?.connectWhenReady = false
    }

    @MainThread fun adapterOff() {
        tracked.values.forEach { it.connectWhenReady = false }
    }

    @MainThread fun reconcile(bonded: Set<MacAddress>) {
        (tracked.keys - bonded).forEach(::remove)
    }

    @MainThread fun remove(address: MacAddress) {
        val entry = tracked.remove(address) ?: return
        entry.scope.cancel()
        retire(entry.device)
        refresh()
    }

    @MainThread fun close() = reconcile(emptySet())
}
