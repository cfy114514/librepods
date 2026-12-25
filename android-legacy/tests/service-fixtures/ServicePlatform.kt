package me.kavishdevar.librepods.services

import java.io.Closeable

internal const val PEER = "AA:BB:CC:DD:EE:FF"
internal object Build {
    object VERSION { var SDK_INT = 33 }
    object VERSION_CODES { const val R = 30; const val TIRAMISU = 33 }
}

class BluetoothDevice(val address: String = PEER)
internal class BluetoothSocket(val remoteDevice: BluetoothDevice = BluetoothDevice(), var isConnected: Boolean = true) : Closeable {
    override fun close() {}
}
internal object BluetoothConnectionManager {
    var aacpSocket: BluetoothSocket? = null
    var attSocket: BluetoothSocket? = null
}

class BluetoothProfile(val id: Int) {
    var connections = 0
    var policies = 0
    var onPolicy: (() -> Unit)? = null
    var policyResult = true
    var connectResult = true
    var policyFailure = false
    var connectFailure = false
    fun setConnectionPolicy(device: BluetoothDevice, policy: Int): Boolean {
        policies++; onPolicy?.invoke()
        if (policyFailure) error("Injected policy failure")
        return policyResult
    }
    fun connect(device: BluetoothDevice): Boolean {
        connections++
        if (connectFailure) error("Injected connect failure")
        return connectResult
    }
    fun getConnectionState(device: BluetoothDevice) = STATE_CONNECTED
    companion object { const val A2DP = 2; const val HEADSET = 1; const val STATE_CONNECTED = 2 }
}
internal class BluetoothAdapter {
    val bondedDevices = setOf(BluetoothDevice(PEER))
    fun getRemoteDevice(address: String) = BluetoothDevice(address)
    companion object { fun checkBluetoothAddress(address: String) = address.count { it == ':' } == 5 }
}
internal class BluetoothManager { val adapter = BluetoothAdapter() }
internal open class Context {
    val applicationContext: Context get() = this
    val deniedPermissions = mutableSetOf<String>()
    var permissionFailure = false
    var permissionHook: (() -> Unit)? = null
    fun checkSelfPermission(permission: String): Int {
        permissionHook?.invoke()
        if (permissionFailure) error("Injected permission lookup failure")
        return if (permission in deniedPermissions) -1 else PackageManager.PERMISSION_GRANTED
    }
    fun <T> getSystemService(type: Class<T>): T = type.cast(BluetoothManager())
}
internal object PackageManager { const val PERMISSION_GRANTED = 0 }
internal object AirPodsNotifications {
    const val AIRPODS_CONNECTION_DETECTED = "detected"
    const val AIRPODS_DISCONNECTED = "disconnected"
}
internal class Intent(val action: String) {
    companion object {
        const val ACTION_SCREEN_ON = "android.intent.action.SCREEN_ON"
        const val ACTION_SCREEN_OFF = "android.intent.action.SCREEN_OFF"
    }
    fun setPackage(name: String) = this
    fun <T> getParcelableExtra(name: String, type: Class<T>): T? = null
}
internal class IntentFilter {
    private val actions = mutableSetOf<String>()
    fun addAction(action: String) { actions += action }
    fun accepts(intent: Intent) = intent.action in actions
}
internal open class BroadcastReceiver { open fun onReceive(context: Context?, intent: Intent?) = Unit }
internal object Dispatchers { object Main { val immediate = Any() } }

internal class Preferences {
    var address = PEER
    fun getString(key: String, fallback: String) = if (key == "mac_address") address else fallback
    fun getBoolean(key: String, fallback: Boolean) = true
}

internal class BatteryNotification {
    var invalidations = 0
    fun invalidate() { invalidations++ }
    fun setBatteryDirect(left: Int, leftCharging: Boolean, right: Int, rightCharging: Boolean, case: Int, caseCharging: Boolean) = Unit
}

/** Record a protocol reset independently from a replacement socket beginning its next session. */
internal class AacpState {
    var sessions = 0L
        private set
    var resets = 0
        private set
    fun beginDeviceSession() = ++sessions
    fun disconnected() { beginDeviceSession(); resets++ }
    fun captureDeviceSession() = sessions
    fun isCurrentDeviceSession(value: Long) = value == sessions
}
