package me.kavishdevar.librepods.services

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
        registry.discover(address, AccessoryDiscovery.BONDED) { "A" }
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { error("duplicate creation") }
        scope.runCurrent()
        assertTrue(registry.loading.value)
        assertEquals(listOf("load A"), events)
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load A", "publish A", "connect A"), events)
        assertFalse(registry.loading.value)
    }

    @Test fun startupNeverSignalsReadyBetweenTheBondSnapshotServicesAndRoom() {
        val loading = mutableListOf<Boolean>()
        val observer = scope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
            registry.loading.collect { loading += it }
        }
        val inventory = AccessoryInventory<String>(
            main = scope, current = { true }, loading = registry::discovering, known = registry::contains,
            read = { _, _ -> ControlReport.AVAILABLE },
            deliver = { name, _, _, _ -> registry.discover(address, AccessoryDiscovery.BONDED) { name } },
            failed = { throw it }, io = dispatcher
        )
        inventory.refresh({ mapOf(address to "A") }, registry::reconcile)
        assertTrue(registry.loading.value)
        scope.runCurrent()
        assertEquals(listOf("load A"), events)
        assertTrue(registry.loading.value)
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load A", "publish A"), events)
        assertEquals(listOf(false, true, false), loading)
        observer.cancel()
    }

    @Test fun delayedServicesCanCompleteInitialDiscoveryButCannotReopenAKnownPair() {
        // A2DP connected before there was a usable UUID cache.
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { null }
        registry.discover(address, AccessoryDiscovery.SERVICES_WHILE_ATTACHED) { "A" }
        available.complete(Unit)
        scope.runCurrent()
        repeat(100) {
            registry.discover(address, AccessoryDiscovery.SERVICES_WHILE_ATTACHED) { error("duplicate") }
        }
        assertEquals(listOf("load A", "publish A", "connect A"), events)
        registry.disconnected(address)
        registry.discover(address, AccessoryDiscovery.BONDED) { error("duplicate") }
        assertEquals(1, events.count { it == "connect A" })
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { error("duplicate") }
        assertEquals(2, events.count { it == "connect A" })
    }

    @Test fun staleServiceResultCannotRestoreCancelledRequestDuringRoomRead() {
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { "A" }
        scope.runCurrent()
        registry.disconnected(address)
        registry.discover(address, AccessoryDiscovery.SERVICES_WHILE_ATTACHED) { error("duplicate") }
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load A", "publish A"), events)
    }

    @Test fun disconnectAndAdapterOffRetractEarlyConnections() {
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { "A" }
        registry.disconnected(address)
        registry.discover(other, AccessoryDiscovery.PROFILE_CONNECTED) { "B" }
        registry.adapterOff()
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(setOf("A", "B"), observed.keys)
        assertFalse(events.any { it.startsWith("connect") })
        registry.discover(other, AccessoryDiscovery.PROFILE_CONNECTED) { error("already registered") }
        assertEquals("connect B", events.last())
    }

    @Test fun repairingTheSameAddressDoesNotResurrectAnOldRead() {
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { "old" }
        scope.runCurrent()
        registry.remove(address)
        registry.discover(address, AccessoryDiscovery.BONDED) { "new" }
        available.complete(Unit)
        scope.runCurrent()
        assertEquals(listOf("load old", "retire old", "load new", "publish new"), events)
    }

    @Test fun aFailedReadCanRetryWithoutPublishingDefaultsOrDuplicatingTheDevice() {
        broken = true
        registry.discover(address, AccessoryDiscovery.PROFILE_CONNECTED) { "A" }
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
        registry.discover(address, AccessoryDiscovery.BONDED) { "A" }
        registry.discover(other, AccessoryDiscovery.BONDED) { "B" }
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
