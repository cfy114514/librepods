package me.kavishdevar.librepods.repository

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DeviceSavesTest {
    private val scope = TestScope()
    private val settings = MutableStateFlow(0)
    private val writes = mutableListOf<Int>()
    private var errors = 0
    private val saves = DeviceSaves { errors++ }

    @After fun cleanup() { scope.cancel() }

    @Test fun restoredSnapshotIsNeverWrittenAndAnImmediateEditIsNotLost() {
        saves.follow(scope, settings.value, settings) { writes += it }
        settings.value = 1
        scope.runCurrent()
        assertEquals(listOf(1), writes)
        settings.value = 1
        scope.runCurrent()
        assertEquals(listOf(1), writes)
    }

    @Test fun newerChangesReplaceBlockedWritesInOrder() {
        val held = CompletableDeferred<Unit>()
        saves.follow(scope, settings.value, settings) {
            if (it == 1) held.await()
            writes += it
        }
        scope.runCurrent()
        assertTrue(writes.isEmpty())
        settings.value = 1
        scope.runCurrent()
        settings.value = 2
        scope.runCurrent()
        held.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf(2), writes)
    }

    @Test fun failuresRetryAndNeverOverwriteAReplacement() {
        var broken = true
        saves.follow(scope, settings.value, settings) {
            if (broken) throw IOException("storage full")
            writes += it
        }
        settings.value = 1
        scope.runCurrent()
        scope.advanceTimeBy(3_000)
        assertEquals(1, errors)
        assertEquals(1, saves.failures.value.size)
        settings.value = 2
        scope.runCurrent()
        broken = false
        saves.retry()
        scope.runCurrent()
        assertEquals(listOf(2), writes)
        assertTrue(saves.failures.value.isEmpty())
        scope.advanceTimeBy(60_000)
        assertEquals(listOf(2), writes)
    }

    @Test fun cancellingAffectedPairCleansUpOnlyItsFailures() {
        val other = TestScope(scope.testScheduler)
        for (owner in listOf(scope, other)) saves.follow(owner, 0, settings) { throw IOException() }
        settings.value = 1
        scope.runCurrent()
        assertEquals(2, saves.failures.value.size)
        other.cancel()
        scope.runCurrent()
        assertEquals(1, saves.failures.value.size)
        scope.cancel()
        scope.runCurrent()
        assertTrue(saves.failures.value.isEmpty())
    }
}
