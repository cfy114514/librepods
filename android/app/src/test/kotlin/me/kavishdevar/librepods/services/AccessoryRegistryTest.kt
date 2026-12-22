package me.kavishdevar.librepods.services

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AccessoryRegistryTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val address = MacAddress("AA:BB:CC:DD:EE:00")
    private val other = MacAddress("AA:BB:CC:DD:EE:01")
    private val available = CompletableDeferred<Unit>()
    private val observed = mutableMapOf<String, CoroutineScope>()
    private val events = mutableListOf<String>()
    private var broken = false
    private val registry = AccessoryRegistry(
        parent = scope,
        restore = { name: String ->
            events += "load $name"
            if (broken) throw IOException("disk offline")
            available.await()
        },
        publish = { device, owner ->
            observed[device] = owner
            events += "publish $device"
        },
        connect = { events += "connect $it" },
        retire = { events += "retire $it" },
        failed = { events += "failed" },
        main = dispatcher
    )

    @After fun cleanup() {
        registry.close()
        scope.cancel()
    }

    @Test fun connectArrivingDuringLoadWaitsUntilAfterPublish() {
        registry.discover(address, false) { "A" }
        registry.discover(address, true) { error("duplicate creation") }
        scope.runCurrent()
        assertTrue(registry.loading.value)
        assertEquals(listOf("load A"), events)
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load A", "publish A", "connect A"), events)
        assertFalse(registry.loading.value)
    }

    @Test fun disconnectAndAdapterOffRetractEarlyConnections() {
        registry.discover(address, true) { "A" }
        registry.disconnected(address)
        registry.discover(other, true) { "B" }
        registry.adapterOff()
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(setOf("A", "B"), observed.keys)
        assertFalse(events.any { it.startsWith("connect") })
        registry.discover(other, true) { error("already registered") }
        assertEquals("connect B", events.last())
    }

    @Test fun repairingTheSameAddressDoesNotResurrectAnOldRead() {
        registry.discover(address, true) { "old" }
        scope.runCurrent()
        registry.remove(address)
        registry.discover(address, false) { "new" }
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load old", "retire old", "load new", "publish new"), events)
    }

    @Test fun aFailedReadCanRetryWithoutPublishingDefaultsOrDuplicatingTheDevice() {
        broken = true
        registry.discover(address, true) { "A" }
        scope.runCurrent()
        assertTrue(registry.readFailed.value)
        assertTrue(observed.isEmpty())
        assertFalse(registry.loading.value)
        broken = false
        registry.retry()
        registry.retry()
        available.complete(Unit)
        scope.runCurrent()
        assertFalse(registry.readFailed.value)
        assertEquals(listOf("load A", "failed", "load A", "publish A", "connect A"), events)
    }

    @Test fun removingOnePairCancelsOnlyItsObservers() {
        registry.discover(address, false) { "A" }
        registry.discover(other, false) { "B" }
        available.complete(Unit)
        scope.runCurrent()
        registry.reconcile(setOf(other))
        assertFalse(observed.getValue("A").isActive)
        assertTrue(observed.getValue("B").isActive)
        registry.close()
        registry.close()
        assertFalse(observed.getValue("B").isActive)
        assertEquals(listOf("retire A", "retire B"), events.filter { it.startsWith("retire") })
    }
}
