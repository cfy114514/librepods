package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanSettings
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class BleScanLifecycleTest {
    private val app = RuntimeEnvironment.getApplication()
    private val scope = TestScope()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val scanner = shadowOf(run {
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        adapter.bluetoothLeScanner
    })
    private val manager = BLEManager(app, scope, 1, 250, { emptyMap() }, emptyMap(), emptyMap())

    private fun tick(millis: Long) {
        scope.advanceTimeBy(millis)
        scope.runCurrent()
    }

    @After fun cleanup() {
        manager.stop()
        scope.cancel()
    }

    @Test fun transientErrorsBackOffAndLateErrorsCannotStopTheReplacement() {
        manager.start()
        manager.start()
        val old = scanner.scanCallbacks.single()
        old.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        tick(1999)
        assertTrue(scanner.scanCallbacks.isEmpty())
        tick(1)
        val next = scanner.scanCallbacks.single()
        assertNotSame(old, next)
        old.onScanFailed(ScanCallback.SCAN_FAILED_ALREADY_STARTED)
        assertSame(next, scanner.scanCallbacks.single())
        next.onScanFailed(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED)
        tick(3999)
        assertTrue(scanner.scanCallbacks.isEmpty())
        tick(1)
        assertNotSame(next, scanner.scanCallbacks.single())
    }

    @Test fun unsupportedBatchingFallsBackOnceUntilExplicitRestart() {
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED)
        tick(2000)
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED)
        tick(90_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        manager.stop()
        manager.start()
        assertEquals(250L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
    }

    @Test fun rateLimitAndAdapterOffCancelRecovery() {
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        tick(30_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        manager.stop()
        tick(5_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        shadowOf(adapter).setState(BluetoothAdapter.STATE_OFF)
        manager.start()
        assertTrue(scanner.scanCallbacks.isEmpty())
    }

    @Test fun settingsAreCoalescedBoundedAndNeverRestartAStoppedScanner() {
        manager.start()
        val original = scanner.scanCallbacks.single()
        manager.configure(1, 250)
        assertSame(original, scanner.scanCallbacks.single())
        manager.configure(0, 1000)
        manager.configure(2, 100)
        tick(499)
        assertTrue(scanner.scanCallbacks.isEmpty())
        tick(1)
        val scan = scanner.activeScans.single()
        assertEquals(100L, scan.scanSettings()!!.reportDelayMillis)
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, scan.scanSettings()!!.scanMode)
        assertEquals(2, scan.scanFilters().size)
        manager.stop()
        manager.configure(-9, -1)
        tick(4_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        manager.start()
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        assertEquals(0, scanner.activeScans.single().scanSettings()!!.scanMode)
    }
}
