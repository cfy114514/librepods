package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.os.Build
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothDevice

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [LinkLossTest.Peer::class])
class LinkLossTest : AccessoryScreenTest() {
    @Implements(BluetoothDevice::class)
    class Peer : ShadowBluetoothDevice() {
        var disconnects = 0
        @Implementation(minSdk = 37)
        fun disconnect(): Int {
            disconnects++
            throw SecurityException("No companion association")
        }
    }

    @Test fun aclLossIsLocalOnlyAndLateCallbacksCannotRetireAnotherLink() {
        val device = device("AirPods", state = AppleState(
            battery = setOf(charge(BatteryComponent.LEFT, 68)),
            conversationAwarenessState = 1
        ))
        val peer = Shadow.extract<Peer>(device.bluetoothDevice)
        val link = device.aacp.linkId
        val session = device.aacp.sessionId
        assertFalse(device.linkLost(link + 1))
        assertEquals(ConnectionState.CONNECTED, device.connectionState.value)
        assertEquals(session, device.aacp.sessionId)
        assertTrue(device.linkLost(link))
        assertNotEquals(session, device.aacp.sessionId)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertEquals(BatteryStatus.DISCONNECTED, device.state.value.battery.single().status)
        assertEquals(0, device.state.value.conversationAwarenessState)
        assertFalse(device.linkLost(link))
        device.disconnect(session)
        assertEquals(0, peer.disconnects)
    }

    @Test fun onlyAnExplicitDisconnectMayAskAndroidAndDenialLeavesALocalDisconnect() {
        val device = device("AirPods")
        val peer = Shadow.extract<Peer>(device.bluetoothDevice)
        val session = device.aacp.sessionId
        device.disconnect(session)
        device.disconnect(session)
        assertEquals(if (Build.VERSION.SDK_INT >= 37) 1 else 0, peer.disconnects)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }
}
