package me.kavishdevar.librepods.utils

import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal open class ObservationSampler<T> : Closeable {
    protected data class Sample<T>(val value: T, val startedAt: Long)
    private val latest = MutableStateFlow<Sample<T>?>(null)
    protected val samples: StateFlow<Sample<T>?> get() = latest
    private val busy = MutableStateFlow(false)
    val reading: StateFlow<Boolean> get() = busy
    private var token: Any? = null
    private var pending: Job? = null
    protected var closed = false
        private set

    @Synchronized fun start(): Boolean {
        if (closed) return false
        if (token == null) token = Any()
        return true
    }

    @Synchronized fun stop() {
        token = null
        latest.value = null
        pending?.cancel()
    }

    @Synchronized override fun close() {
        closed = true
        stop()
    }

    /** A cancelled Binder call keeps its slot until it returns. Busy ticks have no backlog. */
    @Synchronized fun refresh(scope: CoroutineScope, elapsedRealtime: () -> Long, minimumInterval: Long = 0, read: () -> T): Job? {
        val owner = token ?: return null
        if (pending != null) return null
        val startedAt = elapsedRealtime()
        if (minimumInterval > 0 && latest.value?.let { startedAt - it.startedAt < minimumInterval } == true) return null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val value = withContext(Dispatchers.IO) { read() }
            synchronized(this@ObservationSampler) {
                ensureActive()
                if (owner === token) latest.value = Sample(value, startedAt)
            }
        }
        pending = job
        busy.value = true
        job.invokeOnCompletion {
            synchronized(this) {
                pending = null
                busy.value = false
            }
        }
        job.start()
        return job
    }
}
