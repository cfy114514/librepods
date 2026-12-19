package me.kavishdevar.librepods.bluetooth

internal object BluetoothConnectionManager {
    class Socket(val isConnected: Boolean)
    var aacpSocket: Socket? = null
}
