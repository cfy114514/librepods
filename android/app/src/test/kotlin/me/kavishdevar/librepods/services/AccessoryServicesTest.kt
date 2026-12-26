package me.kavishdevar.librepods.services

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Parcel
import android.os.ParcelUuid
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class AccessoryServicesTest {
    private val left = MacAddress("AA:BB:CC:DD:EE:00")
    private val right = MacAddress("AA:BB:CC:DD:EE:01")
    private val aacp = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
    private val audio = ParcelUuid.fromString("0000110b-0000-1000-8000-00805f9b34fb")
    private var now = 0L
    private val services = AccessoryServices { now }
    private val requests = mutableListOf<MacAddress>()

    private fun check(
        address: MacAddress = left,
        attached: Boolean = true,
        cached: Array<ParcelUuid>? = null,
        result: Intent? = null,
        accepted: Boolean = true
    ) = services.supportsAacp(address, attached, result, { cached }) {
        requests += address
        accepted
    }

    @Test fun useBroadcastBeforeTheCacheIsUpdated() {
        assertFalse(check())
        val parcel = Parcel.obtain()
        val result = try {
            Intent(BluetoothDevice.ACTION_UUID).putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(audio, aacp))
                .writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            Intent.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
        assertTrue(services.supportsAacp(left, true, result, { error("stale cache") }, { error("recursive SDP") }))
        assertEquals(listOf(left), requests)
    }

    @Test fun emptyCachesAreCoalescedButLostResultsDoNotBlockLaterConnections() {
        assertFalse(check(attached = false))
        assertFalse(check(cached = emptyArray()))
        assertFalse(check())
        assertFalse(check(right))
        now = 14_999L
        assertFalse(check())
        assertEquals(listOf(left, right), requests)
        now++
        assertFalse(check())
        assertEquals(listOf(left, right, left), requests)
    }

    @Test fun failedAndUnrelatedResultsNeverInitiateDiscovery() {
        assertFalse(check())
        val empty = Intent(BluetoothDevice.ACTION_UUID)
        assertFalse(check(result = empty))
        assertFalse(check(result = empty.putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(audio))))
        assertFalse(check(cached = arrayOf(audio)))
        assertTrue(check(cached = arrayOf(aacp), result = Intent(BluetoothDevice.ACTION_UUID)))
        assertEquals(listOf(left), requests)
    }

    @Test fun disconnectionAndRejectedQueriesDoNotPoisonTheNextAttempt() {
        assertFalse(check(accepted = false))
        assertFalse(check())
        assertFalse(check(right))
        services.forget(left)
        assertFalse(check())
        assertFalse(check(right))
        services.reset()
        assertFalse(check(right))
        assertEquals(listOf(left, left, right, left, right), requests)
    }

    @Test fun lateUuidCannotResurrectADetachedPairOrBlockFreshDiscovery() {
        assertFalse(check())
        val report = Intent(BluetoothDevice.ACTION_UUID)
            .putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(aacp))
        assertFalse(check(attached = false, result = report, cached = arrayOf(aacp)))
        // Initial inventory of bonded devices still accepts valid cached services.
        assertTrue(check(right, attached = false, cached = arrayOf(aacp)))
        assertFalse(check())
        assertTrue(check(result = report))
        assertEquals(listOf(left, left), requests)
    }
}
