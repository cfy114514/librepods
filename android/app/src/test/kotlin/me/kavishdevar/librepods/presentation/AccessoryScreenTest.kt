package me.kavishdevar.librepods.presentation

import android.bluetooth.BluetoothManager
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import org.junit.After
import org.robolectric.RuntimeEnvironment

/** Named peripherals backed by Robolectric's Bluetooth adapter, without opening a socket. */
abstract class AccessoryScreenTest : ComposeScreenTest() {
    private val peers = mutableListOf<AppleDevice>()

    protected fun device(
        name: String,
        model: AirPodsModel = AirPodsModel.AIRPODS_PRO_3,
        connection: ConnectionState = ConnectionState.CONNECTED,
        state: AppleState = AppleState(),
        slot: Int = peers.size
    ): AppleDevice {
        val context = RuntimeEnvironment.getApplication()
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val address = "02:00:00:00:00:" + slot.toString(16).uppercase().padStart(2, '0')
        return AppleDevice(context, adapter, adapter.getRemoteDevice(address), connection).also {
            peers.add(it)
            it.loadInitialState(
                state, AppleSettings(showBatteryHistory = false),
                AppleMetadata(name = name, model = model, version3 = "9A348")
            )
        }
    }

    protected fun charge(component: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        Battery(component, level, status, BatterySource.AACP, 1_000)

    @After fun releasePeers() {
        peers.forEach { it.aacp.stopMonitoring() }
    }
}
