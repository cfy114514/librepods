package me.kavishdevar.librepods.services

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.Looper
import android.os.ParcelUuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.shadows.ShadowBluetoothDevice

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], shadows = [ConnectedServiceReadTest.Peer::class])
class ConnectedServiceReadTest {
    @Implements(BluetoothDevice::class)
    class Peer : ShadowBluetoothDevice() {
        val sent = CompletableDeferred<Unit>()
        var bondReads = 0
        var revokeAfterCache = false

        @Implementation override fun getBondState(): Int {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            bondReads++
            return super.getBondState()
        }

        @Implementation override fun getUuids(): Array<ParcelUuid>? {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            if (revokeAfterCache) setBondState(BluetoothDevice.BOND_NONE)
            return super.getUuids()
        }

        @Implementation override fun fetchUuidsWithSdp(): Boolean {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            val accepted = super.fetchUuidsWithSdp()
            sent.complete(Unit)
            return accepted
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val address = MacAddress("02:11:22:33:44:55")
    private val pair = app.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address.value)
    private val peer = Shadow.extract<Peer>(pair)
    private val control = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
    private val media = ParcelUuid.fromString("0000110b-0000-1000-8000-00805f9b34fb")
    private val services = AccessoryServices()

    @Before fun setup() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        peer.setBondState(BluetoothDevice.BOND_BONDED)
        peer.setFetchUuidsWithSdpResult(true)
    }

    @Test fun acceptsACachedControlServiceOnMainWithoutAnyServiceQuery() = runBlocking {
        peer.setUuids(arrayOf(media, control))
        var callbacks = 0
        val result = services.inspect(app, pair, { true }) {
            assertSame(Looper.getMainLooper().thread, Thread.currentThread())
            callbacks++
        }
        assertEquals(ControlReport.AVAILABLE, result)
        assertEquals(1, callbacks)
        assertEquals(0, peer.fetchUuidsWithSdpCount)
    }

    @Test fun anIncompleteCacheNeedsARealReportAndNeverTreatsAudioAloneAsSupport() = runBlocking {
        peer.setUuids(arrayOf(media))
        val result = async { services.inspect(app, pair, { true }) { fail("cache hit") } }
        withTimeout(5_000L) { peer.sent.await() }
        assertEquals(2, peer.bondReads)
        assertEquals(1, peer.fetchUuidsWithSdpCount)
        val reply = Intent(BluetoothDevice.ACTION_UUID).putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(media, control))
        assertTrue(services.supportsAacp(address, true, reply, { error("cache") }) { error("retry") })
        assertEquals(ControlReport.AVAILABLE, result.await())
    }

    @Test fun stalePairRevokedPermissionAndUnpairingCannotStartSdp() = runBlocking {
        peer.setUuids(arrayOf(media))
        suspend fun inspect(current: Boolean) = services.inspect(app, pair, { current }) { fail("cache hit") }
        assertEquals(ControlReport.UNKNOWN, inspect(false))
        peer.revokeAfterCache = true
        assertEquals(ControlReport.UNKNOWN, inspect(true))
        peer.setBondState(BluetoothDevice.BOND_BONDED)
        peer.revokeAfterCache = false
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(ControlReport.UNKNOWN, inspect(true))
        assertEquals(0, peer.fetchUuidsWithSdpCount)
    }
}
