package me.kavishdevar.librepods.services

import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.kavishdevar.librepods.utils.ConflatedWorker

/** A process-owned history: disk operations never hold the producer/UI monitor. */
internal class PacketLogHistory(
    dispatcher: CoroutineDispatcher, load: () -> Set<String>,
    private val save: (Set<String>) -> Unit, capacity: Int = 1000, windowMillis: Long = 1000,
    onError: (Exception) -> Unit = {}
) : Closeable {
    val buffer = PacketLogBuffer(capacity)
    private val state = MutableStateFlow<Set<String>>(emptySet())
    val flow: StateFlow<Set<String>> get() = state
    private var clearedBeforeLoad = false
    // The on-device history probe waits for load and save completion under the buffer monitor.
    private var revision = 0L
    private var persistedRevision = 0L
    private var loaded = false

    init { require(windowMillis >= 0) }

    private val worker = ConflatedWorker<Unit>(dispatcher) { signals ->
        val restored = try { load() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { onError(error); emptySet() }
        synchronized(buffer) {
            if (!clearedBeforeLoad) {
                val recent = buffer.snapshot()
                buffer.clear()
                restored.forEach(buffer::add)
                recent.forEach(buffer::add)
            }
            loaded = true
            state.value = buffer.snapshot()
        }
        for (ignored in signals) {
            delay(windowMillis)
            val (version, snapshot) = synchronized(buffer) {
                signals.tryReceive() // The pending signal is covered by this snapshot.
                revision to buffer.snapshot().also { state.value = it }
            }
            try {
                save(snapshot)
                synchronized(buffer) { persistedRevision = version }
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { onError(error) }
        }
    }

    fun add(entry: String): Boolean = synchronized(buffer) {
        if (!buffer.add(entry)) return false
        revision++
        worker.offer(Unit)
        true
    }

    fun clear(): Unit = synchronized(buffer) {
        clearedBeforeLoad = true
        buffer.clear()
        revision++
        state.value = emptySet()
        worker.offer(Unit)
    }

    override fun close() = worker.close()
}
