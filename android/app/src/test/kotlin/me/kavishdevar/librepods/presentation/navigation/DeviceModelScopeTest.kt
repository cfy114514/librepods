package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.isActive
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class DeviceModelScopeTest : AccessoryScreenTest() {
    private class Probe(val device: AppleDevice) : ViewModel() {
        val running = viewModelScope
        var cleared = 0
            private set
        override fun onCleared() { cleared++ }
    }

    private var ready by mutableStateOf(true)
    private var devices by mutableStateOf<Map<MacAddress, AppleDevice>>(emptyMap())
    private var visible by mutableStateOf<List<MacAddress>>(emptyList())
    private var rendered = emptyList<Probe>()
    private val created = mutableListOf<Probe>()

    private fun show() = renderRaw {
        val models = rememberDeviceModelScope(devices, ready)
        rendered = visible.mapNotNull { address ->
            devices[address]?.let { device ->
                viewModel(viewModelStoreOwner = models.owner(device)) { Probe(device).also(created::add) }
            }
        }
    }

    private fun update(change: () -> Unit) {
        compose.runOnIdle(change)
        compose.waitForIdle()
    }

    @Test fun replacementsAtOneAddressRetireAllTheOldScopesEvenDuringASwipe() {
        val peers = List(24) { device("Pair $it", slot = 1) }
        val address = peers.first().macAddress
        visible = listOf(address, address)
        show()
        for ((index, peer) in peers.withIndex()) {
            update { devices = mapOf(address to peer) }
            assertEquals(index + 1, created.size)
            assertSame(rendered.first(), rendered.last())
            assertSame(peer, rendered.first().device)
            assertTrue(rendered.first().running.isActive)
        }
        assertEquals(1, created.count { it.running.isActive })
        assertTrue(created.dropLast(1).all { it.cleared == 1 })
        update { devices = emptyMap() }
        assertTrue(created.all { it.cleared == 1 && !it.running.isActive })
    }

    @Test fun hidingAPageOrRebuildingTheRegistryIsDifferentFromForgettingThePair() {
        val first = device("One")
        val second = device("Two")
        devices = listOf(first, second).associateBy { it.macAddress }
        visible = devices.keys.toList()
        show()
        val (one, two) = rendered
        assertNotSame(one, two)
        update { visible = emptyList() }
        update { ready = false; devices = emptyMap() }
        assertTrue(one.running.isActive && two.running.isActive)
        update { devices = mapOf(second.macAddress to second); ready = true }
        assertFalse(one.running.isActive)
        update { visible = listOf(second.macAddress) }
        assertSame(two, rendered.single())
        assertEquals(2, created.size)
        host.get().viewModelStore.clear()
        assertTrue(created.all { it.cleared == 1 && !it.running.isActive })
    }
}
