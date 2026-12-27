package me.kavishdevar.librepods.data

import java.io.Closeable
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.utils.KeyedWorkSession

/** Shared display-only state and one pending disk write; no disk operation owns the state lock. */
internal class BatteryHistoryRepository(
    initial: BatteryHistorySnapshot, dispatcher: CoroutineDispatcher,
    private val save: (BatteryHistorySnapshot) -> Unit, private val elapsed: () -> Long,
    private val wallTime: () -> Long, private val onError: (Exception) -> Unit = {},
    private val load: (() -> BatteryHistorySnapshot)? = null
) : Closeable {
    private class Write(val owner: Lease, val snapshot: BatteryHistorySnapshot, val force: Boolean)
    private val lock = Any()
    private val state = MutableStateFlow(initial)
    private val latest get() = state.value
    val snapshots: StateFlow<BatteryHistorySnapshot> = state.asStateFlow()
    private var loaded = load == null
    private var loading: CountDownLatch? = null
    private var closed = false
    private var canMergeInitial = true
    private val loadScope = CoroutineScope(SupervisorJob() + dispatcher)
    private var owner: Lease? = null
    private var desired: Write? = null
    private var forceRequired = false
    private val persistence = BatteryHistoryPersistence()
    private val worker = KeyedWorkSession<Unit, Write>(setOf(Unit), dispatcher, onError) { request ->
        val needed = synchronized(lock) {
            if (owner !== request.owner || desired !== request) return@KeyedWorkSession
            persistence.shouldSave(request.snapshot, elapsed(), request.force)
        }
        if (needed) save(request.snapshot)
        synchronized(lock) {
            if (needed) {
                // A successful old call describes the actual file; the serial successor then
                // compares against it and overwrites it when its accepted state differs.
                persistence.saved(request.snapshot, elapsed())
                if (owner === request.owner && desired?.snapshot == request.snapshot) forceRequired = false
            } else if (desired === request && request.force) forceRequired = false
        }
    }

    init {
        if (loaded && initial.address.isNotBlank()) persistence.saved(initial, elapsed())
        requestLoad()
    }

    /** Only one load attempt; a later explicit consumer/report can retry a failed read. */
    private fun requestLoad(): CountDownLatch? {
        val attempt = synchronized(lock) {
            if (loaded || closed) return null
            loading?.let { return it }
            CountDownLatch(1).also { loading = it }
        }
        loadScope.launch {
            try {
                val disk = requireNotNull(load).invoke()
                synchronized(lock) {
                    if (closed) return@launch
                    // Keep the disk snapshot as the successful baseline, then overlay only
                    // reports from its still-current peer. A pre-load peer change discards it.
                    if (disk.address.isNotBlank()) persistence.saved(disk, elapsed())
                    val merged = when {
                        latest.address.isBlank() -> disk
                        canMergeInitial -> latest.mergeInitial(disk, wallTime())
                        else -> latest
                    }
                    loaded = true
                    state.value = merged
                    owner?.let { if (!persistence.isSaved(latest)) enqueue(it) }
                }
            } catch (error: Exception) {
                // No write may replace an unread file. Keep accepted reports in memory
                // and retry only on the next explicit read, claim, report or flush.
                onError(error)
            }
        }.invokeOnCompletion {
            synchronized(lock) { if (loading === attempt) loading = null }
            attempt.countDown()
        }
        return attempt
    }

    /** For IO publishers that need the initial file before rendering, never a UI read. */
    fun loadedSnapshot(): BatteryHistorySnapshot {
        requestLoad()?.await()
        return snapshot()
    }

    fun requestInitialLoad() { requestLoad() }

    internal class Lease(private val parent: BatteryHistoryRepository) : Closeable {
        private var closed = false
        @Synchronized fun record(address: String, batteries: List<Battery>): Boolean =
            !closed && parent.record(this) { current, now -> current.merge(address, batteries, now) }

        @Synchronized fun recordNearby(address: String, batteries: Set<DeviceBattery>): Boolean =
            !closed && parent.record(this) { current, now -> current.mergeNearby(address, batteries, now) }

        @Synchronized fun flush(): Boolean = !closed && parent.flush(this)
        @Synchronized override fun close() { closed = true }
    }

    fun snapshot(): BatteryHistorySnapshot = synchronized(lock) { latest }

    fun claim(): Lease {
        val lease = synchronized(lock) {
            val next = Lease(this)
            owner = next
            forceRequired = true
            if (!persistence.isSaved(latest)) enqueue(next)
            next
        }
        requestLoad()
        return lease
    }

    private inline fun record(
        lease: Lease, merge: (BatteryHistorySnapshot, Long) -> BatteryHistorySnapshot
    ): Boolean = withWriter(lease) {
        val updated = merge(latest, wallTime())
        if (updated == latest) return false
        if (!loaded && latest.address.isNotBlank() && latest.address != updated.address) canMergeInitial = false
        state.value = updated
        enqueue(lease)
        true
    }

    private fun flush(lease: Lease): Boolean = withWriter(lease) {
        forceRequired = true
        enqueue(lease)
    }

    private inline fun withWriter(lease: Lease, update: () -> Boolean): Boolean {
        val accepted = synchronized(lock) {
            if (owner !== lease || closed) return false
            update()
        }
        requestLoad()
        return accepted
    }

    private fun enqueue(lease: Lease): Boolean {
        if (!loaded) return true
        if (latest.address.isBlank()) return false
        val request = Write(lease, latest, forceRequired)
        desired = request
        return worker.offer(Unit, request)
    }

    // Closing a service lease prevents further offers, but its accepted final flush survives.
    override fun close() {
        val attempt = synchronized(lock) { closed = true; loading }
        worker.close()
        loadScope.cancel()
        attempt?.countDown()
    }
}
