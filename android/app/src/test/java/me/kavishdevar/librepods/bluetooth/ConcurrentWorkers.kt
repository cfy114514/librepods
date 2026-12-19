package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun runConcurrentWorkers(count: Int, task: (Int) -> Unit, afterJoin: () -> Unit = {}) {
    val executor = Executors.newFixedThreadPool(count)
    try {
        val futures = List(count) { worker -> executor.submit { task(worker) } }
        futures.forEach { it.get(5, TimeUnit.SECONDS) }
        afterJoin()
    } finally {
        executor.shutdownNow()
    }
}
