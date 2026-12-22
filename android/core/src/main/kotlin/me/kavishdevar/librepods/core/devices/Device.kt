package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.ParcelUuid
import kotlinx.coroutines.flow.StateFlow
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.createBluetoothSocket

sealed interface Device<S: DeviceState, T: DeviceSettings, M: DeviceMetadata> {
    // todo: somehow remove context from here. maybe get Profile from service?
    val context: Context

    val macAddress: MacAddress

    val bluetoothAdapter: BluetoothAdapter
    val bluetoothDevice: BluetoothDevice

    val connectionState: StateFlow<ConnectionState>

    val state: StateFlow<S>
    val settings: StateFlow<T>
    val metadata: StateFlow<M>

    val audioProfiles: AudioProfiles
    val connectionNumber: StateFlow<Int>

    suspend fun connect(expected: Long): Boolean

    fun disconnect(expected: Long)

    fun createSocket(uuid: ParcelUuid, psm: Int) = createBluetoothSocket(
        adapter = bluetoothAdapter,
        device = bluetoothDevice,
        uuid = uuid,
        psm = psm
    )

    fun disableAudio() {
        disableA2dp()
        disableHeadset()
    }

    fun disableA2dp() = audioProfiles.policy(BluetoothProfile.A2DP, false)

    fun disableHeadset() = audioProfiles.policy(BluetoothProfile.HEADSET, false)

    fun enableAudio() {
        enableA2dp()
        enableHeadset()
    }

    fun enableA2dp() = audioProfiles.policy(BluetoothProfile.A2DP, true)

    fun enableHeadset() = audioProfiles.policy(BluetoothProfile.HEADSET, true)

    fun connectAudio() {
        connectA2dp()
        connectHeadset()
    }

    fun connectA2dp() = audioProfiles.connection(BluetoothProfile.A2DP, true)

    fun connectHeadset() = audioProfiles.connection(BluetoothProfile.HEADSET, true)

    fun disconnectAudio() {
        disconnectA2dp()
        disconnectHeadset()
    }

    fun disconnectA2dp() = audioProfiles.connection(BluetoothProfile.A2DP, false)

    fun disconnectHeadset() = audioProfiles.connection(BluetoothProfile.HEADSET, false)

    fun reconnectA2dp() = audioProfiles.reconnectA2dp()
}

interface DeviceState
interface DeviceSettings
interface DeviceMetadata {
    val name: String
    val iconName: String
}
