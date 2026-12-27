package me.kavishdevar.librepods.services

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Parcel
import android.os.ParcelUuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
    private val services = AccessoryServices(CoroutineScope(Dispatchers.Unconfined)) { now }
    private val requests = mutableListOf<MacAddress>()

    private fun check(
        address: MacAddress = left,
        attached: Boolean = true,
        cached: Array<ParcelUuid>? = null,
        result: Intent? = null,
        accepted: Boolean = true
    ) = services.supportsAacp(address, attached, result?.controlReport(), controlReport(cached)) {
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
        assertTrue(services.supportsAacp(left, true, result.controlReport(), ControlReport.UNKNOWN, { error("recursive SDP") }))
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

    @Test fun anAutomaticQueryAnsweredBeforeBinderReturnsLeavesTheNextConnectionFree() {
        val answer = Intent(BluetoothDevice.ACTION_UUID)
            .putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(aacp))
        assertFalse(services.supportsAacp(left, true, null, ControlReport.UNKNOWN) {
            assertTrue(check(result = answer))
            true
        })
        assertFalse(check())
        assertEquals(listOf(left), requests)
    }

    @Test fun manualCheckCanRefreshAPartialCacheWithoutStartingAPassiveLoop() = runTest {
        assertFalse(check(cached = arrayOf(audio)))
        assertTrue(requests.isEmpty())
        val first = async { services.recheck(left) { requests += left; true } }
        runCurrent()
        assertFalse(check(cached = arrayOf(audio))) // An ACL broadcast must not retire the lookup.
        val second = async { services.recheck(left) { error("duplicate query") } }
        runCurrent()
        assertFalse(first.isCompleted)
        val result = Intent(BluetoothDevice.ACTION_UUID).putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(audio, aacp))
        assertTrue(check(result = result, cached = arrayOf(audio)))
        assertEquals(ControlReport.AVAILABLE, first.await())
        assertEquals(ControlReport.AVAILABLE, second.await())
        assertEquals(listOf(left), requests)
    }

    @Test fun manualCheckSharesAPendingSubmissionAndItsLateFailureCannotClearASuccessor() = runTest {
        val directory = AccessoryServices(backgroundScope) { now }
        val binder = CompletableDeferred<Boolean>()
        lateinit var eligible: () -> Boolean
        assertFalse(directory.supportsAacp(left, true, null, ControlReport.UNKNOWN) {
            eligible = it
            binder.await()
        })
        val waiting = async { directory.recheck(left) { error("Duplicate SDP") } }
        runCurrent()
        assertTrue(eligible())
        val answer = Intent(BluetoothDevice.ACTION_UUID).putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(aacp))
        assertTrue(directory.supportsAacp(left, true, answer.controlReport(), ControlReport.UNKNOWN) { error("Retry") })
        assertFalse(eligible())
        assertEquals(ControlReport.AVAILABLE, waiting.await())
        var requests = 0
        fun request() = directory.supportsAacp(left, true, null, ControlReport.UNKNOWN) { requests++; true }
        assertFalse(request())
        binder.complete(false)
        runCurrent()
        assertFalse(request())
        runCurrent()
        assertEquals(1, requests)
    }

    @Test fun queuedAutomaticRequestsRespectForgetResetFailureAndOriginalDeadline() = runTest {
        val directory = AccessoryServices(backgroundScope) { now }
        var attempts = 0
        fun request() = directory.supportsAacp(left, true, null, ControlReport.UNKNOWN) {
            attempts++
            if (attempts == 1) throw SecurityException("revoked")
            true
        }
        request()
        directory.forget(left)
        runCurrent()
        request()
        directory.reset()
        runCurrent()
        request()
        now += 15_000
        runCurrent()
        assertEquals(0, attempts)
        request()
        runCurrent()
        request()
        runCurrent()
        assertEquals(2, attempts)
    }

    @Test fun manualCheckSharesAnAutomaticLookupAndItsOriginalDeadline() = runTest {
        assertFalse(check())
        now = 14_900
        val late = async { services.recheck(left) { error("extra query") } }
        runCurrent()
        assertFalse(late.isCompleted)
        assertEquals(ControlReport.UNKNOWN, late.await())
        assertEquals(100L, testScheduler.currentTime)
        assertEquals(listOf(left), requests)
        now = 15_000
        assertEquals(ControlReport.UNKNOWN, services.recheck(left) { false })
        assertFalse(check())
        assertEquals(listOf(left, left), requests)
    }

    @Test fun broadcastBeforeBinderReturnsCannotLoseTheAnswerOrCancelALaterCheck() = runTest {
        val sent = CompletableDeferred<Boolean>()
        val first = async { services.recheck(left) { sent.await() } }
        runCurrent()
        val other = Intent(BluetoothDevice.ACTION_UUID).putExtra(BluetoothDevice.EXTRA_UUID, arrayOf(audio))
        assertFalse(check(result = other))
        val next = async { services.recheck(left) { true } }
        runCurrent()
        sent.complete(false)
        assertEquals(ControlReport.NOT_LISTED, first.await())
        assertFalse(next.isCompleted)
        assertFalse(check(result = other))
        assertEquals(ControlReport.NOT_LISTED, next.await())
    }

    @Test fun cancellationFailedBroadcastAndAdapterResetAreNotEvidenceOfMissingSupport() = runTest {
        val one = async { services.recheck(left) { true } }
        val two = async { services.recheck(right) { true } }
        runCurrent()
        assertFalse(check(result = Intent(BluetoothDevice.ACTION_UUID)))
        assertEquals(ControlReport.UNKNOWN, one.await())
        assertFalse(two.isCompleted)
        services.reset()
        assertEquals(ControlReport.UNKNOWN, two.await())
        val last = async { services.recheck(left) { true } }
        runCurrent()
        services.forget(left)
        assertEquals(ControlReport.UNKNOWN, last.await())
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
