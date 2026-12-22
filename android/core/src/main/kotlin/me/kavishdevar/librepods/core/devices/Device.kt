package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Context.RECEIVER_EXPORTED
import android.content.Intent
import android.content.IntentFilter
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

    fun connect(): Boolean

    fun disconnect()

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

    fun waitForA2dpConnection(
        context: Context,
        onConnected: () -> Unit
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val state = intent.getIntExtra(
                    BluetoothProfile.EXTRA_STATE,
                    BluetoothProfile.STATE_DISCONNECTED
                )
                val previousState = intent.getIntExtra(
                    BluetoothProfile.EXTRA_PREVIOUS_STATE,
                    BluetoothProfile.STATE_DISCONNECTED
                )
                val device = intent.getParcelableExtra(
                    BluetoothDevice.EXTRA_DEVICE,
                    BluetoothDevice::class.java
                )

                if (
                    state == BluetoothProfile.STATE_CONNECTED &&
                    previousState != BluetoothProfile.STATE_CONNECTED &&
                    device?.address == macAddress.value
                ) {
                    context.unregisterReceiver(this)
                    onConnected()
                }
            }
        }

        context.registerReceiver(
            receiver,
            IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED),
            RECEIVER_EXPORTED
        )

        return receiver
    }

    fun reconnectA2dp() = audioProfiles.reconnectA2dp()
}

interface DeviceState
interface DeviceSettings
interface DeviceMetadata {
    val name: String
    val iconName: String
}
