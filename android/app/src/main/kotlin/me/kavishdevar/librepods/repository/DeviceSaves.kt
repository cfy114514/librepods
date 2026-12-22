package me.kavishdevar.librepods.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Each property has one ordered writer. A slow disk never blocks processing Bluetooth events. */
internal class DeviceSaves(private val report: (Exception) -> Unit) {
    private val retryVersion = MutableStateFlow(0L)
    private val _failures = MutableStateFlow<Set<Any>>(emptySet())
    val failures = _failures.asStateFlow()

    fun retry() = retryVersion.update { it + 1 }

    fun <T> follow(scope: CoroutineScope, initial: T, snapshots: Flow<T>, write: suspend (T) -> Unit) {
        val owner = Any()
        // Subscribe before a connected device can publish its first event. The first snapshot
        // came from Room and must not itself trigger a write.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                snapshots.onStart { emit(initial) }.distinctUntilChanged().drop(1).collectLatest { value ->
                    var wait = 2_000L
                    while (true) {
                        val version = retryVersion.value
                        try {
                            write(value)
                            _failures.update { it - owner }
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (owner !in failures.value) report(e)
                            _failures.update { it + owner }
                            withTimeoutOrNull(wait) { retryVersion.first { it != version } }
                            wait = (wait * 2).coerceAtMost(60_000L)
                        }
                    }
                }
            } finally {
                _failures.update { it - owner }
            }
        }
    }
}
