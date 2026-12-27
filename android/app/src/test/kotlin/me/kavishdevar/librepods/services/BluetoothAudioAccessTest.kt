package me.kavishdevar.librepods.services

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.content.pm.PackageManager
import android.os.Looper
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AssociationInfoBuilder
import org.robolectric.shadows.ShadowBluetoothDevice

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [37],
    shadows = [BluetoothAudioAccessTest.Peer::class, BluetoothAudioAccessTest.Manager::class])
class BluetoothAudioAccessTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val address = "02:03:05:07:AB:FF"
    private val second = "02:03:05:07:AB:01"
    private lateinit var device: BluetoothDevice
    private lateinit var peer: Peer

    @Implements(BluetoothDevice::class)
    class Peer : ShadowBluetoothDevice() {
        var calls = 0
        var result = BluetoothStatusCodes.SUCCESS
        var problem: RuntimeException? = null

        @Implementation(minSdk = 37)
        public override fun connect(): Int {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            calls++
            problem?.let { throw it }
            return result
        }
    }

    @Implements(CompanionDeviceManager::class)
    class Manager {
        companion object {
            var grants = emptyList<AssociationInfo>()
            var denied = false
            var reads = 0
        }

        @Implementation fun getMyAssociations(): List<AssociationInfo> {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            reads++
            if (denied) throw SecurityException()
            return grants
        }
    }

    private fun grant(mac: String, self: Boolean = false) = AssociationInfoBuilder.newBuilder()
        .setId(3).setPackageName(app.packageName).setDeviceMacAddress(mac).setSelfManaged(self).build()

    @Before fun setup() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, true)
        device = app.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
        peer = Shadow.extract(device)
        peer.setBondState(BluetoothDevice.BOND_BONDED)
        Manager.grants = listOf(grant(address))
        Manager.reads = 0
        Manager.denied = false
    }

    private fun connect(active: Boolean = true) = runBlocking { app.connectAudio(device) { active } }
    private fun controls() = runBlocking { app.audioControls() }

    @Test fun eligibleNeedsTheExactPhysicalHeadsetAndALiveOwner() {
        Manager.grants = listOf(grant(address, self = true), grant(second))
        assertEquals(setOf(MacAddress(second)), controls())
        assertEquals(AudioRequest.Revoked, connect())
        Manager.grants = listOf(grant(address.lowercase()))
        assertEquals(setOf(MacAddress(address)), controls())
        assertEquals(AudioRequest.Obsolete, connect(false))
        peer.setBondState(BluetoothDevice.BOND_NONE)
        assertEquals(AudioRequest.Revoked, connect())
        assertEquals(0, peer.calls)
        peer.setBondState(BluetoothDevice.BOND_BONDED)
        assertEquals(AudioRequest.Accepted, connect())
        assertEquals(1, peer.calls)
    }

    @Test fun associationCanDisappearAfterTheMenuHasBeenRendered() {
        assertTrue(MacAddress(address) in controls())
        Manager.grants = emptyList()
        assertEquals(AudioRequest.Revoked, connect())
        Manager.denied = true
        assertTrue(controls().isEmpty())
        assertEquals(AudioRequest.Revoked, connect())
        assertEquals(0, peer.calls)
    }

    @Test fun interruptedUnlockCannotSendAnOldTileTapAfterTheCallEnds() {
        val calls = PhoneCallWindow()
        val action = TileAction.Reconnect(MacAddress(address), 17, "Pods", false, Reconnect.Ready)
        val submitting = action.copy(audio = Reconnect.Pending)
        fun dispatch(tappedAt: Long) = runBlocking {
            app.connectAudio(device) { !calls.blocks(tappedAt) && action.stillTargets(submitting) }
        }
        calls.audioMode(true, 101)
        assertEquals(AudioRequest.Obsolete, dispatch(100))
        calls.audioMode(false, 110)
        assertEquals(AudioRequest.Obsolete, dispatch(100))
        assertEquals(0, peer.calls)
        assertEquals(AudioRequest.Accepted, dispatch(111))
        assertEquals(1, peer.calls)
    }

    @Test fun missingRuntimePermissionOrSystemFeatureNeverIssuesABluetoothRequest() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, false)
        assertTrue(controls().isEmpty())
        assertEquals(AudioRequest.Revoked, connect())
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP, true)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertTrue(controls().isEmpty())
        assertEquals(AudioRequest.Revoked, connect())
        assertEquals(0, Manager.reads)
        assertEquals(0, peer.calls)
    }

    @Test fun requestDenialAndVendorFailureNeverImplyThatAudioConnected() {
        peer.result = BluetoothStatusCodes.ERROR_BLUETOOTH_NOT_ENABLED
        assertEquals(AudioRequest.Rejected, connect())
        peer.result = BluetoothStatusCodes.ERROR_DEVICE_NOT_BONDED
        assertEquals(AudioRequest.Revoked, connect())
        peer.result = BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION
        assertEquals(AudioRequest.Revoked, connect())
        peer.problem = SecurityException()
        assertEquals(AudioRequest.Revoked, connect())
        peer.problem = IllegalStateException()
        assertEquals(AudioRequest.Rejected, connect())
        assertEquals(5, peer.calls)
    }

    @Test @Config(sdk = [33])
    fun olderAndroidNeverAttemptsTheNewApi() {
        assertTrue(controls().isEmpty())
        assertEquals(AudioRequest.Revoked, connect())
        assertEquals(0, Manager.reads)
        assertEquals(0, peer.calls)
    }
}
