package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.Device

/** Pages, including a swipe preview, share one model for the exact device instance.
 * Keep in-flight operations alive across navigation and configuration changes. */
internal class DeviceModelScope : ViewModel() {
    private class Owner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private val owners = mutableMapOf<AppleDevice, Owner>()

    fun owner(device: AppleDevice): ViewModelStoreOwner = owners.getOrPut(device) { Owner() }

    fun reconcile(devices: Map<MacAddress, Device<*, *, *>>, ready: Boolean) {
        val iterator = owners.iterator()
        while (iterator.hasNext()) {
            val (device, owner) = iterator.next()
            val current = devices[device.macAddress]
            // Restoration may precede the first database read. A replacement at the
            // same address is definitive even while other records are loading.
            if (current === device || (current == null && !ready)) continue
            iterator.remove()
            owner.viewModelStore.clear()
        }
    }

    override fun onCleared() {
        owners.values.forEach { it.viewModelStore.clear() }
        owners.clear()
    }
}

@Composable
internal fun rememberDeviceModelScope(
    devices: Map<MacAddress, Device<*, *, *>>,
    ready: Boolean
): DeviceModelScope {
    val scope = viewModel { DeviceModelScope() }
    SideEffect { scope.reconcile(devices, ready) }
    return scope
}
