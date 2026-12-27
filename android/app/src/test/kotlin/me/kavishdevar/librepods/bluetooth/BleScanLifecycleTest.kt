package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.bluetooth.ble.NearbyReadings
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.ProximityTrigger
import me.kavishdevar.librepods.core.devices.allowsProximityConnection
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowBluetoothLeScanner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

// Share the host JNI library across both SDKs and use the host JDK cipher provider.
@RunWith(ControlsTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [33, 37], application = Application::class)
class BleScanLifecycleTest {
    @Implements(BluetoothLeScanner::class)
    class CountingScanner : ShadowBluetoothLeScanner() {
        var requests = 0
        @Implementation fun flushPendingScanResults(callback: ScanCallback) {
            check(callback in scanCallbacks)
            requests++
        }
    }

    @Implements(BluetoothLeScanner::class)
    class BlockingScanner : ShadowBluetoothLeScanner() {
        var beforeStart: (ScanCallback) -> Unit = {}
        var afterStop: (ScanCallback) -> Unit = {}
        var onFlush: (ScanCallback) -> Unit = {}

        @Implementation override fun startScan(filters: List<ScanFilter>, settings: ScanSettings, callback: ScanCallback) {
            beforeStart(callback)
            super.startScan(filters, settings, callback)
        }

        @Implementation override fun stopScan(callback: ScanCallback) {
            super.stopScan(callback)
            afterStop(callback)
        }

        @Implementation fun flushPendingScanResults(callback: ScanCallback) = onFlush(callback)
    }

    private val app = RuntimeEnvironment.getApplication()
    private val scope = TestScope()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val scanner = shadowOf(run {
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        adapter.bluetoothLeScanner
    })
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))
    private val device = AppleDevice(
        app, adapter, adapter.getRemoteDevice("00:11:22:33:44:55"), ConnectionState.DISCONNECTED
    )
    private val devices = mutableMapOf(device.macAddress to device)
    private val key = ByteArray(16) { it.toByte() }
    private val keys = mapOf(device.macAddress to key)
    // Timing tests run the serial worker inline. Blocking tests exercise the production dispatcher.
    private val inlineRadio = Executor(Runnable::run).asCoroutineDispatcher()
    private val manager = BLEManager(app, scope, BLEManager.Options(1, 250), { devices }, emptyMap(), keys, inlineRadio)

    init {
        power.setIsInteractive(true)
    }

    private fun tick(millis: Long) {
        scope.advanceTimeBy(millis)
        scope.runCurrent()
    }

    @After fun cleanup() {
        manager.stop()
        scope.cancel()
        scope.runCurrent()
        device.aacp.stopMonitoring()
    }

    @Config(shadows = [BlockingScanner::class])
    @Test fun aBlockedRegistrationCannotHoldUpServiceShutdownOrPublishALateCallback() {
        val session = BLEManager(app, scope, BLEManager.Options(reportDelay = 0), { devices }, emptyMap(), keys)
        val driver = scanner as BlockingScanner
        val caller = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val held = AtomicBoolean()
        var retired: ScanCallback? = null
        driver.beforeStart = {
            held.set(Thread.holdsLock(session))
            retired = it
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        driver.afterStop = { stopped.countDown() }
        try {
            val started = caller.submit { session.start() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse("The platform scanner must not own the state lock", held.get())
            started.get(3, TimeUnit.SECONDS)
            assertEquals(BLEManager.ScanStatus.STARTING, session.scanState.value)
            caller.submit { session.stop() }.get(3, TimeUnit.SECONDS)
            assertEquals(BLEManager.ScanStatus.STOPPED, session.scanState.value)
            retired!!.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
            release.countDown()
            assertTrue(stopped.await(5, TimeUnit.SECONDS))
            tick(60_000)
            assertTrue(driver.scanCallbacks.isEmpty())
            assertEquals(BLEManager.ScanStatus.STOPPED, session.scanState.value)
        } finally {
            release.countDown()
            session.stop()
            caller.shutdownNow()
        }
    }

    @Config(shadows = [BlockingScanner::class])
    @Test fun aReplacementQueuedDuringCleanupStillRespectsTheSharedStartBudget() {
        val queue = ArrayDeque<Runnable>()
        val serial = Executor(queue::addLast).asCoroutineDispatcher()
        val session = BLEManager(app, scope, BLEManager.Options(1, 0), { devices }, emptyMap(), keys, serial)
        val driver = scanner as BlockingScanner
        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
        var starts = 0
        driver.beforeStart = { starts++ }
        driver.afterStop = {
            // While the worker is closing #4, a request for #6 can arrive
            // before Android has received the request for #5.
            if (starts == 4) {
                session.configure(BLEManager.Options(0, 0))
                tick(500)
            }
        }
        try {
            repeat(3) {
                session.start()
                drain()
                session.stop()
                drain()
            }
            session.start()
            drain()
            session.configure(BLEManager.Options(2, 0))
            tick(500)
            drain()
            assertEquals(5, starts)
            assertEquals(2, driver.activeScans.single().scanSettings()!!.scanMode)
            elapse(30_001)
            drain()
            assertEquals(6, starts)
            assertEquals(0, driver.activeScans.single().scanSettings()!!.scanMode)
        } finally {
            session.stop()
            drain()
        }
    }

    private fun awaitListening(session: BLEManager) = runBlocking {
        withTimeout(5_000L) { session.scanState.first { it == BLEManager.ScanStatus.LISTENING } }
    }

    @Config(shadows = [BlockingScanner::class])
    @Test fun aBlockedCleanupAllowsStopAndCoalescesNewRequestsWithoutLeakingCallbacks() {
        val session = BLEManager(app, scope, BLEManager.Options(reportDelay = 0), { devices }, emptyMap(), keys)
        val driver = scanner as BlockingScanner
        val caller = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val held = AtomicBoolean()
        val starts = AtomicInteger()
        driver.beforeStart = { starts.incrementAndGet() }
        driver.afterStop = {
            if (starts.get() == 1) {
                held.set(Thread.holdsLock(session))
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            } else finished.countDown()
        }
        try {
            session.start()
            awaitListening(session)
            val old = driver.scanCallbacks.single()
            val stopped = caller.submit { session.stop() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(held.get())
            stopped.get(3, TimeUnit.SECONDS)
            session.start()
            session.stop()
            repeat(100) { session.start() }
            assertEquals(BLEManager.ScanStatus.STARTING, session.scanStatus())
            release.countDown()
            awaitListening(session)
            old.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
            assertNotSame(old, driver.scanCallbacks.single())
            assertEquals(2, starts.get())
            session.stop()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertTrue(driver.scanCallbacks.isEmpty())
        } finally {
            release.countDown()
            session.stop()
            caller.shutdownNow()
        }
    }

    @Config(shadows = [BlockingScanner::class])
    @Test fun aBlockedFlushCannotRetireItsReplacementWhenItEventuallyFails() {
        val session = BLEManager(app, scope, BLEManager.Options(reportDelay = 250), { devices }, emptyMap(), keys)
        val driver = scanner as BlockingScanner
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closed = CountDownLatch(2)
        val held = AtomicBoolean()
        val flushes = AtomicInteger()
        driver.onFlush = {
            flushes.incrementAndGet()
            held.set(Thread.holdsLock(session))
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            throw IllegalStateException("Old scanner is gone")
        }
        driver.afterStop = { closed.countDown() }
        try {
            session.start()
            awaitListening(session)
            val old = driver.scanCallbacks.single()
            tick(250)
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(held.get())
            tick(10_000)
            assertEquals(1, flushes.get())
            session.stop()
            assertEquals(BLEManager.ScanStatus.STOPPED, session.scanState.value)
            session.start()
            release.countDown()
            awaitListening(session)
            scope.runCurrent()
            assertNotSame(old, driver.scanCallbacks.single())
            assertEquals(BLEManager.ScanStatus.LISTENING, session.scanStatus())
            assertEquals(1, flushes.get())
            session.stop()
            assertTrue(closed.await(5, TimeUnit.SECONDS))
            assertTrue(driver.scanCallbacks.isEmpty())
        } finally {
            release.countDown()
            session.stop()
        }
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun fixedBatchIntervalKeepsTheRequestedCadenceUntilTheScanStops() {
        manager.start()
        val bound = scanner as CountingScanner
        val first = scanner.scanCallbacks.single()
        elapse(3_600_000L)
        assertEquals(14_400, bound.requests)
        assertSame(first, scanner.scanCallbacks.single())
        manager.stop()
        elapse(3_600_000L)
        assertEquals(14_400, bound.requests)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun darkGraceLimitsEmptyBatchRequestsWithoutAnotherRegistration() {
        manager.start()
        val bound = scanner as CountingScanner
        val first = scanner.scanCallbacks.single()
        screen(false)
        elapse(15_999L)
        assertSame(first, scanner.scanCallbacks.single())
        assertEquals(16, bound.requests)
        elapse(1L)
        assertNotSame(first, scanner.scanCallbacks.single())
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        elapse(3_600_000L)
        assertEquals(16, bound.requests)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun wakeDuringGraceRestoresFastDeliveryWithoutPostponingAnImminentRequest() {
        manager.start()
        val bound = scanner as CountingScanner
        val first = scanner.scanCallbacks.single()
        screen(false)
        elapse(500L)
        assertEquals(1, bound.requests)
        screen(true)
        elapse(249L)
        assertEquals(1, bound.requests)
        elapse(1L)
        assertEquals(2, bound.requests)
        screen(false)
        elapse(250L)
        assertEquals(3, bound.requests)
        elapse(900L)
        screen(true)
        elapse(100L)
        assertEquals(4, bound.requests)
        elapse(1_000L)
        assertEquals(8, bound.requests)
        assertSame(first, scanner.scanCallbacks.single())
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun onlyFreshSignalsKeepFastDeliveryInDarkGrace() {
        manager.start()
        val bound = scanner as CountingScanner
        val first = scanner.scanCallbacks.single()
        first.onScanResult(0, result(buds()))
        screen(false)
        repeat(20) { elapse(250L) }
        assertEquals(20, bound.requests)
        first.onScanResult(0, result(buds().copyOf(5)))
        manager.configure(BLEManager.Options(slowIdleChecks = true))
        elapse(500L)
        assertEquals(20, bound.requests)
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 40, 4 to 33, 5 to 99)
        first.onScanResult(0, result(case))
        elapse(1_000L)
        assertEquals(24, bound.requests)
        assertSame(first, scanner.scanCallbacks.single())
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun firstBatchCheckAfterDeepSleepEntersStandbyInsteadOfFlushingInTheDark() {
        manager.start()
        val bound = scanner as CountingScanner
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(10))
        elapse(250L)
        assertEquals(0, bound.requests)
        val standby = scanner.activeScans.single().scanSettings()!!
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, standby.scanMode)
        assertEquals(0L, standby.reportDelayMillis)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
    }

    @Test fun overdueBatchesCoalesceAndNeverRegisterAfterStopOrWake() {
        manager.start()
        val first = scanner.scanCallbacks.single()
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(2))
        fun jobs() = scope.coroutineContext[Job]!!.children.count { it.isActive }
        val normal = jobs()
        repeat(1_000) { first.onBatchScanResults(emptyList()) }
        assertEquals(normal + 1, jobs())
        screen(true)
        assertSame(first, scanner.scanCallbacks.single())
        screen(false)
        // A full wake / sleep transition has now applied low power. Start a new
        // interactive registration and let the same callback race a stop.
        screen(true)
        val second = scanner.scanCallbacks.single()
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(2))
        second.onBatchScanResults(emptyList())
        manager.stop()
        assertEquals(0, jobs())
        scope.runCurrent()
        assertTrue(scanner.activeScans.isEmpty())
    }

    @Test fun anEmptyPlatformBatchCanFinishStandbyAfterTheRegistrationBudgetRecoversInSleep() {
        repeat(4) {
            manager.start()
            manager.stop()
        }
        manager.start()
        val fifth = scanner.scanCallbacks.single()
        screen(false)
        elapse(16_000L)
        assertSame(fifth, scanner.scanCallbacks.single())
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(10))
        fifth.onBatchScanResults(emptyList())
        scope.runCurrent()
        val standby = scanner.scanCallbacks.single()
        assertNotSame(fifth, standby)
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        screen(true)
        val awake = scanner.scanCallbacks.single()
        fifth.onBatchScanResults(emptyList())
        elapse(31_000L)
        assertSame(awake, scanner.scanCallbacks.single())
        assertEquals(250L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun waitingForTheRegistrationBudgetInTheDarkDoesNotRestoreFastDelivery() {
        repeat(4) {
            manager.start()
            manager.stop()
        }
        manager.start()
        val bound = scanner as CountingScanner
        val fifth = scanner.scanCallbacks.single()
        screen(false)
        repeat(120) { elapse(250L) }
        assertSame(fifth, scanner.scanCallbacks.single())
        assertEquals(30, bound.requests)
        elapse(1L)
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        elapse(5_000L)
        assertEquals(30, bound.requests)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun briefSleepDoesNotSpeedUpLongBatchesOrAddPollingToImmediateDelivery() {
        val bound = scanner as CountingScanner
        manager.configure(BLEManager.Options(reportDelay = 1_500L))
        manager.start()
        screen(false)
        elapse(3_000L)
        assertEquals(2, bound.requests)
        screen(true)
        manager.stop()
        manager.configure(BLEManager.Options(reportDelay = 0L))
        manager.start()
        screen(false)
        elapse(3_000L)
        screen(true)
        elapse(3_000L)
        assertEquals(2, bound.requests)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun slowIdleChecksUseOneTimerWithoutRestartingTheRadio() {
        manager.configure(BLEManager.Options(slowIdleChecks = true))
        manager.start()
        val bound = scanner as CountingScanner
        val first = scanner.scanCallbacks.single()
        repeat(120) { elapse(250L) }
        assertEquals(120, bound.requests)
        elapse(999L)
        assertEquals(120, bound.requests)
        elapse(1L)
        assertEquals(121, bound.requests)
        elapse(3_569_000L)
        assertEquals(3_690, bound.requests)
        assertSame(first, scanner.scanCallbacks.single())
        assertEquals(250L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        manager.configure(BLEManager.Options())
        elapse(250L)
        assertEquals(3_691, bound.requests)
        elapse(1_000L)
        assertEquals(3_695, bound.requests)
        assertSame(first, scanner.scanCallbacks.single())
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun aFreshEarbudOrCaseReportWakesTheOriginalIntervalOnce() {
        manager.configure(BLEManager.Options(slowIdleChecks = true))
        manager.start()
        val first = scanner.scanCallbacks.single()
        val bound = scanner as CountingScanner
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 40, 4 to 33, 5 to 99)
        for (frame in listOf(case, buds())) {
            val stale = result(frame)
            repeat(120) { elapse(250L) }
            val quiet = bound.requests
            first.onScanResult(0, stale)
            first.onScanResult(0, result(frame.copyOf(5)))
            elapse(500L)
            assertEquals(quiet, bound.requests)
            repeat(10) { first.onScanResult(0, result(frame)) }
            elapse(249L)
            assertEquals(quiet, bound.requests)
            elapse(1L)
            assertEquals(quiet + 1, bound.requests)
            elapse(750L)
            assertEquals(quiet + 4, bound.requests)
            assertSame(first, scanner.scanCallbacks.single())
        }
        screen(false)
        val asleep = bound.requests
        first.onScanResult(0, result(case))
        elapse(60_000L)
        assertEquals(asleep, bound.requests)
        screen(true)
        elapse(250L)
        assertEquals(asleep + 1, bound.requests)
    }

    @Config(shadows = [CountingScanner::class])
    @Test fun idleChecksDoNotSpeedUpLongDelaysOrPollImmediateScans() {
        val bound = scanner as CountingScanner
        manager.configure(BLEManager.Options(reportDelay = 1_500L, slowIdleChecks = true))
        manager.start()
        elapse(60_000L)
        assertEquals(40, bound.requests)
        manager.configure(BLEManager.Options(reportDelay = 0L, slowIdleChecks = true))
        elapse(60_000L)
        assertEquals(40, bound.requests)
    }

    @Test fun watchingForNearbySignalsReportsActualScanTransitionsWithoutReconfiguringTheRadio() {
        val states = mutableListOf<BLEManager.ScanStatus>()
        val watcher = scope.launch { manager.scanState.toList(states) }
        scope.runCurrent()
        assertTrue(scanner.activeScans.isEmpty())
        enableScreenPause()
        manager.start()
        scope.runCurrent()
        val first = scanner.scanCallbacks.single()
        screen(false)
        assertTrue(scanner.activeScans.isEmpty())
        screen(true)
        val next = scanner.scanCallbacks.single()
        first.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        scope.runCurrent()
        assertSame(next, scanner.scanCallbacks.single())
        next.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        elapse(2_000L)
        assertEquals(1, scanner.activeScans.size)
        manager.forget(device.macAddress)
        scope.runCurrent()
        assertEquals(listOf(
            BLEManager.ScanStatus.STOPPED, BLEManager.ScanStatus.LISTENING,
            BLEManager.ScanStatus.PAUSED, BLEManager.ScanStatus.LISTENING,
            BLEManager.ScanStatus.RETRYING, BLEManager.ScanStatus.LISTENING,
            BLEManager.ScanStatus.STOPPED
        ), states)
        watcher.cancel()
        assertTrue(scanner.activeScans.isEmpty())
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

    @Test fun savedModeAndAnUntouchedCustomDelayReachTheVeryFirstScan() {
        for (delay in listOf(254L, 1_009L)) {
            val saved = AppSettingsEntity(bleScanMode = ScanSettings.SCAN_MODE_LOW_POWER, bleReportDelay = delay)
            val restored = BLEManager(app, scope, saved.bleOptions(), { devices }, emptyMap(), keys, inlineRadio)
            try {
                restored.start()
                val registration = scanner.activeScans.single()
                assertEquals(delay, registration.scanSettings()!!.reportDelayMillis)
                assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, registration.scanSettings()!!.scanMode)
                restored.configure(saved.bleOptions())
                elapse(600)
                assertEquals(registration, scanner.activeScans.single())
            } finally {
                restored.stop()
            }
        }
    }

    @Test fun changingModeAndDelayKeepsTheRadioDeadlineAndIgnoresTheRetiredCallback() {
        manager.start()
        val old = scanner.scanCallbacks.single()
        old.onScanResult(0, result(buds()))
        elapse(1_000)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        manager.configure(BLEManager.Options(2, 1_009))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        elapse(500)
        val next = scanner.scanCallbacks.single()
        assertNotSame(old, next)
        val settings = scanner.activeScans.single().scanSettings()!!
        assertEquals(1_009L, settings.reportDelayMillis)
        assertEquals(2, settings.scanMode)
        old.onScanResult(0, result(buds()))
        elapse(3_499)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        elapse(1)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        next.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        elapse(5_000)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    @Test fun returningToTheCurrentProfileDuringDebounceDoesNotReregister() {
        manager.start()
        val original = scanner.scanCallbacks.single()
        manager.configure(BLEManager.Options(2, 1_009))
        elapse(200)
        original.onScanResult(0, result(buds()))
        manager.configure(BLEManager.Options(1, 250))
        elapse(750)
        assertSame(original, scanner.scanCallbacks.single())
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        manager.stop()
        elapse(1_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    @Test fun settingsAreCoalescedBoundedAndNeverRestartAStoppedScanner() {
        manager.start()
        val original = scanner.scanCallbacks.single()
        manager.configure(BLEManager.Options(1, 250))
        assertSame(original, scanner.scanCallbacks.single())
        manager.configure(BLEManager.Options(0, 1000))
        manager.configure(BLEManager.Options(2, 100))
        tick(499)
        assertSame(original, scanner.scanCallbacks.single())
        tick(1)
        val scan = scanner.activeScans.single()
        assertEquals(100L, scan.scanSettings()!!.reportDelayMillis)
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, scan.scanSettings()!!.scanMode)
        assertEquals(2, scan.scanFilters().size)
        manager.stop()
        manager.configure(BLEManager.Options(-9, -1))
        tick(4_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
        manager.start()
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        assertEquals(0, scanner.activeScans.single().scanSettings()!!.scanMode)
    }

    private fun screen(on: Boolean) {
        power.setIsInteractive(on)
        val event = Intent(if (on) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)
        shadowOf(app).getReceiversForIntent(event).forEach { it.onReceive(app, event) }
        scope.runCurrent()
    }

    private fun elapse(millis: Long) {
        scope.runCurrent()
        ShadowSystemClock.advanceBy(Duration.ofMillis(millis))
        tick(millis)
    }

    private fun encrypted(vararg values: Pair<Int, Int>): ByteArray {
        val plain = ByteArray(16)
        values.forEach { (i, value) -> plain[i] = value.toByte() }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(plain)
    }

    private fun buds(state: Int = 4, right: Int = 75) =
        byteArrayOf(7, 25, 1, 0x14, 0x20, 0x22, 0, 0, 2, 0, state.toByte()) +
            encrypted(1 to 80, 2 to right, 3 to 61)

    @Suppress("DEPRECATION")
    private fun result(
        data: ByteArray, time: Long = SystemClock.elapsedRealtimeNanos(), owner: AppleDevice = device,
        rssi: Int = -47
    ): ScanResult {
        val advertisement = byteArrayOf((data.size + 3).toByte(), -1, 0x4C, 0) + data
        // Robolectric provides the real platform parser, hidden from the public SDK.
        val record = ScanRecord::class.java.getMethod("parseFromBytes", ByteArray::class.java)
            .invoke(null, advertisement) as ScanRecord
        return ScanResult(owner.bluetoothDevice, record, rssi, time)
    }

    @Test fun finderUsesOnlyFreshMatchedReportsWithoutChangingTheScanOrConnecting() {
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val seen = mutableListOf<NearbyReadings>()
        val before = result(buds(), rssi = -12)
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        val visible = scope.launch { device.nearbyReadings.toList(seen) }
        scope.runCurrent()
        callback.onScanResult(0, before)
        callback.onScanResult(0, result(buds().copyOf(6), rssi = -21))
        scope.runCurrent()
        assertEquals(listOf(NearbyReadings()), seen)

        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 40, 4 to 33, 5 to 99)
        callback.onScanResult(0, result(case, rssi = -82))
        scope.runCurrent()
        assertEquals(-82, seen.last().case?.dbm)
        assertNull(seen.last().earbuds)
        callback.onScanResult(0, result(buds(), rssi = -51))
        scope.runCurrent()
        assertEquals(-51, seen.last().earbuds?.dbm)
        assertEquals(-82, seen.last().case?.dbm)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        assertSame(callback, scanner.scanCallbacks.single())

        visible.cancel()
        scope.runCurrent()
        val count = seen.size
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        callback.onScanResult(0, result(buds(), rssi = -32))
        val next = mutableListOf<NearbyReadings>()
        scope.launch { device.nearbyReadings.toList(next) }
        scope.runCurrent()
        assertEquals(count, seen.size)
        assertEquals(listOf(NearbyReadings()), next)
        assertSame(callback, scanner.scanCallbacks.single())
        manager.forget(device.macAddress)
        callback.onScanResult(0, result(buds(), rssi = -18))
        scope.runCurrent()
        assertEquals(listOf(NearbyReadings()), next)
    }

    @Test fun finderAndBatteryUseTheSameRadioTimeForADelayedReport() {
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val seen = mutableListOf<NearbyReadings>()
        val visible = scope.launch { device.nearbyReadings.toList(seen) }
        scope.runCurrent()
        val earlier = SystemClock.elapsedRealtimeNanos()
        elapse(3_000)
        callback.onScanResult(0, result(buds(), earlier, rssi = -61))
        scope.runCurrent()
        val time = device.state.value.battery.single { it.component == BatteryComponent.LEFT }.timestamp
        assertTrue(System.currentTimeMillis() - time >= 3_000)
        elapse(1_999)
        assertEquals(-61, seen.last().earbuds?.dbm)
        assertNull(seen.last().lastEarbudsAtMillis)
        elapse(1)
        assertEquals(NearbyReadings(lastEarbudsAtMillis = time), seen.last())
        visible.cancel()
    }

    @Test fun unprovisionedAndForgottenDevicesDoNotHoldTheRadio() {
        manager.updateEncKeyMap(emptyMap())
        manager.start()
        assertEquals(BLEManager.ScanStatus.STOPPED, manager.scanStatus())
        manager.updateEncKeyMap(mapOf(device.macAddress to ByteArray(15)))
        assertTrue(scanner.scanCallbacks.isEmpty())
        devices.clear()
        manager.updateEncKeyMap(keys)
        assertTrue(scanner.scanCallbacks.isEmpty())
        devices[device.macAddress] = device
        manager.updateEncKeyMap(keys)
        val old = scanner.scanCallbacks.single()
        old.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        manager.forget(device.macAddress)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertNull(device.state.value.lidReport)
        assertTrue(scanner.scanCallbacks.isEmpty())
        manager.updateEncKeyMap(keys)
        old.onScanResult(0, result(buds()))
        assertTrue(manager.getCandidateDevicesForProxConnect().isEmpty())
        val current = scanner.scanCallbacks.single()
        current.onScanResult(0, result(buds()))
        assertEquals(device, manager.getCandidateDevicesForProxConnect().single().first)
        current.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        manager.forget(device.macAddress)
        tick(60_000)
        assertTrue(scanner.scanCallbacks.isEmpty())
    }

    private fun enableScreenPause(mode: Int = 1, delay: Long = 250L) =
        manager.configure(BLEManager.Options(mode, delay, pauseWhenScreenOff = true))

    @Test fun screenPauseAtColdStartKeepsOnlyTheWakeReceiverDuringLongStandby() {
        power.setIsInteractive(false)
        enableScreenPause()
        manager.start()
        scope.runCurrent()
        assertTrue(scanner.activeScans.isEmpty())
        assertEquals(BLEManager.ScanStatus.PAUSED, manager.scanStatus())
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(47))
        enableScreenPause(2, 750)
        manager.updateEncKeyMap(keys)
        manager.start()
        tick(120_000)
        assertTrue(scanner.activeScans.isEmpty())
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        screen(true)
        val restarted = scanner.activeScans.single().scanSettings()!!
        assertEquals(750L, restarted.reportDelayMillis)
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, restarted.scanMode)
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
    }

    @Test fun screenPauseDiscardsPresenceAndRejectsOldCallbacksEvenForAnIdenticalWakeProfile() {
        enableScreenPause(0, 0)
        manager.start()
        val original = scanner.scanCallbacks.single()
        original.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        screen(false)
        assertTrue(scanner.activeScans.isEmpty())
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertNull(device.state.value.lidReport)
        original.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertTrue(manager.getCandidateDevicesForProxConnect().isEmpty())
        screen(true)
        val current = scanner.scanCallbacks.single()
        assertNotSame(original, current)
        original.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        original.onBatchScanResults(listOf(result(buds())))
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertSame(current, scanner.scanCallbacks.single())
        current.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
    }

    @Test fun screenPauseNeverResetsTheRegistrationAllowance() {
        enableScreenPause()
        manager.start()
        repeat(4) {
            screen(false)
            assertTrue(scanner.activeScans.isEmpty())
            screen(true)
            assertEquals(1, scanner.activeScans.size)
        }
        repeat(40) {
            screen(false)
            screen(true)
            assertTrue(scanner.activeScans.isEmpty())
        }
        assertEquals(BLEManager.ScanStatus.RETRYING, manager.scanStatus())
        screen(false)
        elapse(30_001)
        assertTrue(scanner.activeScans.isEmpty())
        assertEquals(BLEManager.ScanStatus.PAUSED, manager.scanStatus())
        screen(true)
        assertEquals(1, scanner.activeScans.size)
    }

    @Test fun aNewRegistrationCannotReplayFramesFromBeforeTheScreenPause() {
        enableScreenPause()
        manager.start()
        val old = result(buds())
        screen(false)
        elapse(500)
        val asleep = result(buds())
        elapse(500)
        screen(true)
        val current = scanner.scanCallbacks.single()
        current.onBatchScanResults(listOf(asleep, old))
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertNull(device.state.value.lidReport)
        current.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
    }

    @Test fun screenPauseSurvivesRepeatedSettingsWakeAndSleepCyclesWithinTheScanBudget() {
        val random = kotlin.random.Random(990)
        val starts = ArrayDeque<Long>()
        var previous: ScanCallback? = null
        var awake = true
        enableScreenPause()
        manager.start()
        repeat(1_200) { index ->
            val now = SystemClock.elapsedRealtime()
            while (starts.isNotEmpty() && now - starts.first() >= 30_001L) starts.removeFirst()
            val callbacks = scanner.scanCallbacks
            assertTrue("overlap at $index", callbacks.size <= 1)
            if (!awake) {
                assertTrue("sleep at $index", callbacks.isEmpty())
                assertEquals(BLEManager.ScanStatus.PAUSED, manager.scanStatus())
            }
            val current = callbacks.singleOrNull()
            if (current != null && current !== previous) {
                starts.addLast(now)
                assertTrue("quota at $index $starts", starts.size <= 5)
            }
            previous = current
            when (random.nextInt(8)) {
                0 -> manager.start()
                1 -> enableScreenPause(random.nextInt(3), if (random.nextBoolean()) 0 else 250L)
                2 -> current?.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
                3, 4, 5 -> {
                    awake = !awake
                    screen(awake)
                }
                else -> elapse(500)
            }
        }
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(1))
        screen(true)
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
        assertEquals(1, scanner.activeScans.size)
    }

    @Test fun enablingPauseWhileWaitingForStandbyStopsImmediatelyAndSurvivesDisabling() {
        manager.start()
        screen(false)
        elapse(500)
        enableScreenPause()
        assertTrue(scanner.activeScans.isEmpty())
        assertEquals(BLEManager.ScanStatus.PAUSED, manager.scanStatus())
        manager.configure(BLEManager.Options(2, 1_000))
        elapse(16_000)
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        screen(true)
        assertEquals(1_000L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
    }

    @Test fun aPendingSettingsRestartCannotRestartTheScannerInTheDark() {
        manager.start()
        enableScreenPause(2, 750)
        screen(false)
        elapse(1_000)
        assertTrue(scanner.activeScans.isEmpty())
        screen(true)
        assertEquals(750L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        screen(false)
        manager.forget(device.macAddress)
        assertEquals(BLEManager.ScanStatus.STOPPED, manager.scanStatus())
        screen(true)
        assertTrue(scanner.activeScans.isEmpty())
    }

    @Test fun platformBackoffOutlivesScreenPauseAndUserPreferenceChanges() {
        enableScreenPause()
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        screen(false)
        enableScreenPause(2, 500)
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(20))
        screen(true)
        elapse(10_999)
        assertTrue(scanner.activeScans.isEmpty())
        elapse(1)
        assertEquals(500L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
    }

    @Test fun pausingProximityLeavesLiveAudioAndInEarStateAlone() {
        enableScreenPause()
        checkConnectedState {
            screen(false)
            assertTrue(scanner.activeScans.isEmpty())
        }
        manager.stop()
        screen(true)
        assertTrue(scanner.activeScans.isEmpty())
    }

    @Test fun darkScreenKeepsFilteredLowPowerDetectionWithoutIdleJobs() {
        power.setIsInteractive(false)
        manager.start()
        scope.runCurrent()
        val sleep = scanner.activeScans.single()
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, sleep.scanSettings()!!.scanMode)
        assertEquals(0L, sleep.scanSettings()!!.reportDelayMillis)
        assertEquals(2, sleep.scanFilters().size)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        manager.configure(BLEManager.Options(2, 750))
        val callback = scanner.scanCallbacks.single()
        callback.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        screen(true)
        val awake = scanner.activeScans.single()
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, awake.scanSettings()!!.scanMode)
        assertEquals(750L, awake.scanSettings()!!.reportDelayMillis)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        callback.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
        elapse(5_000)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    @Test fun briefScreenChangesDoNotChurnScansAndStopCancelsPendingTransitions() {
        manager.start()
        val first = scanner.scanCallbacks.single()
        screen(false)
        tick(4_000)
        screen(true)
        tick(20_000)
        assertSame(first, scanner.scanCallbacks.single())
        screen(false)
        tick(16_000)
        assertNotSame(first, scanner.scanCallbacks.single())
        assertEquals(0L, scanner.activeScans.single().scanSettings()!!.reportDelayMillis)
        screen(true)
        screen(false)
        manager.stop()
        tick(60_000)
        screen(true)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        assertTrue(scanner.activeScans.isEmpty())
    }

    @Test fun afterLongInteractiveUseStandbyStartsBeforeDeepSleep() {
        manager.start()
        elapse(60_000)
        screen(false)
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, scanner.activeScans.single().scanSettings()!!.scanMode)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
        screen(true)
        val awake = scanner.scanCallbacks.single()
        repeat(20) {
            screen(false)
            elapse(500)
            screen(true)
        }
        assertSame(awake, scanner.scanCallbacks.single())
    }

    @Test fun repeatedNotificationPulsesDoNotRenewTheInteractiveScanGracePeriod() {
        power.setIsInteractive(false)
        manager.start()
        screen(true)
        val awake = scanner.scanCallbacks.single()
        repeat(3) {
            elapse(1_000)
            screen(false)
            elapse(3_000)
            screen(true)
            assertSame(awake, scanner.scanCallbacks.single())
        }
        elapse(1_000)
        screen(false)
        elapse(2_999)
        assertSame(awake, scanner.scanCallbacks.single())
        elapse(1)
        val standby = scanner.activeScans.single().scanSettings()!!
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, standby.scanMode)
        assertEquals(0L, standby.reportDelayMillis)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
    }

    @Test fun briefWakeAfterDeepSleepDoesNotPostponeStandbyAgain() {
        power.setIsInteractive(false)
        manager.start()
        screen(true)
        val awake = scanner.scanCallbacks.single()
        elapse(2_000)
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(1))
        screen(true)
        assertSame(awake, scanner.scanCallbacks.single())
        elapse(2_000)
        screen(false)
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, scanner.activeScans.single().scanSettings()!!.scanMode)
    }

    @Test fun notificationPulsesCannotExceedQuotaOrRenewGraceOnAnUnchangedScan() {
        repeat(4) {
            manager.start()
            manager.stop()
        }
        manager.start()
        val fifth = scanner.scanCallbacks.single()
        elapse(2_000)
        screen(false)
        elapse(10_000)
        screen(true)
        elapse(2_000)
        screen(false)
        elapse(2_000) // Grace ends, but the rolling quota is exhausted.
        assertSame(fifth, scanner.scanCallbacks.single())
        elapse(8_000)
        screen(true)
        elapse(2_000)
        screen(false)
        elapse(4_000)
        assertSame(fifth, scanner.scanCallbacks.single())
        elapse(1)
        assertNotSame(fifth, scanner.scanCallbacks.single())
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, scanner.activeScans.single().scanSettings()!!.scanMode)
    }

    @Test fun powerAndSettingsChangesShareOneRollingRegistrationBudget() {
        manager.start()
        elapse(16_000)
        screen(false)
        screen(true)
        manager.configure(BLEManager.Options(2, 0))
        elapse(500)
        manager.configure(BLEManager.Options(1, 0))
        elapse(500)
        val fifth = scanner.scanCallbacks.single()
        manager.configure(BLEManager.Options(2, 0))
        elapse(500)
        manager.configure(BLEManager.Options(2, 750))
        elapse(12_500)
        assertSame(fifth, scanner.scanCallbacks.single())
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
        elapse(1)
        assertNotSame(fifth, scanner.scanCallbacks.single())
        val applied = scanner.activeScans.single().scanSettings()!!
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, applied.scanMode)
        assertEquals(750L, applied.reportDelayMillis)
    }

    @Test fun changingSettingsAndPowerDoesNotShortenAPlatformRateLimit() {
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        manager.configure(BLEManager.Options(2, 600))
        screen(false)
        elapse(16_000)
        assertTrue(scanner.activeScans.isEmpty())
        elapse(15_000)
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, scanner.activeScans.single().scanSettings()!!.scanMode)
        screen(true)
        val applied = scanner.activeScans.single().scanSettings()!!
        assertEquals(ScanSettings.SCAN_MODE_LOW_LATENCY, applied.scanMode)
        assertEquals(600L, applied.reportDelayMillis)
    }

    @Test fun stopAndManualStartCannotBypassTheRegistrationLimit() {
        repeat(5) {
            manager.start()
            assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
            manager.stop()
        }
        manager.start()
        assertTrue(scanner.activeScans.isEmpty())
        assertEquals(BLEManager.ScanStatus.RETRYING, manager.scanStatus())
        elapse(30_000)
        assertTrue(scanner.activeScans.isEmpty())
        elapse(1)
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
    }

    @Test fun deepSleepCountsAgainstRegistrationQuotaEvenIfStandbyWasNotYetApplied() {
        repeat(5) {
            manager.start()
            manager.stop()
        }
        manager.start()
        screen(false)
        assertEquals(BLEManager.ScanStatus.RETRYING, manager.scanStatus())
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(120))
        screen(true)
        assertEquals(BLEManager.ScanStatus.LISTENING, manager.scanStatus())
        val resumed = scanner.scanCallbacks.single()
        assertEquals(ScanSettings.SCAN_MODE_BALANCED, scanner.activeScans.single().scanSettings()!!.scanMode)
        elapse(31_000)
        assertSame(resumed, scanner.scanCallbacks.single())
    }

    @Test fun shortSleepPreservesTheRemainingPlatformBackoffAcrossRepeatedWakes() {
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        screen(false)
        elapse(16_000)
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(10))
        screen(true)
        assertTrue(scanner.activeScans.isEmpty())
        screen(false)
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(3))
        screen(true)
        elapse(1_999)
        assertTrue(scanner.activeScans.isEmpty())
        elapse(1)
        val resumed = scanner.activeScans.single().scanSettings()!!
        assertEquals(ScanSettings.SCAN_MODE_BALANCED, resumed.scanMode)
        assertEquals(250L, resumed.reportDelayMillis)
    }

    @Test fun expiredBackoffRestoresTheSelectedLowPowerModeOnlyOnce() {
        manager.configure(BLEManager.Options(ScanSettings.SCAN_MODE_LOW_POWER, 0))
        manager.start()
        scanner.scanCallbacks.single().onScanFailed(ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY)
        screen(false)
        elapse(16_000)
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(120))
        screen(true)
        val resumed = scanner.scanCallbacks.single()
        assertEquals(ScanSettings.SCAN_MODE_LOW_POWER, scanner.activeScans.single().scanSettings()!!.scanMode)
        elapse(16_000)
        assertSame(resumed, scanner.scanCallbacks.single())
    }

    @Test fun wakingAfterDeepSleepExpiresStaleReportsEvenWithoutAProfileChange() {
        power.setIsInteractive(false)
        manager.configure(BLEManager.Options(0, 0))
        manager.start()
        val callback = scanner.scanCallbacks.single()
        callback.onScanResult(0, result(buds()))
        scope.runCurrent()
        // Only the Bluetooth clock advances. Coroutine dispatch was suspended.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(30))
        screen(true)
        assertSame(callback, scanner.scanCallbacks.single())
        assertNull(device.state.value.lidReport)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertFalse(scope.coroutineContext[Job]!!.children.any { it.isActive })
    }

    @Test fun wakingBeforeExpiryDoesNotGrantAnotherFullTimeout() {
        power.setIsInteractive(false)
        manager.start()
        scanner.scanCallbacks.single().onScanResult(0, result(buds()))
        scope.runCurrent()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(4))
        screen(true)
        elapse(999)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        elapse(1)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    @Test fun lateAdvertisementsAndExpiryCannotClearConnectedControlChannelState() {
        checkConnectedState { elapse(4_000) }
    }

    private fun checkConnectedState(expireProximity: () -> Unit) {
        val connected = AppleDevice(app, adapter, device.bluetoothDevice, ConnectionState.CONNECTED)
        try {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            val live = Battery(BatteryComponent.LEFT, 42, BatteryStatus.NOT_CHARGING,
                BatterySource.AACP, System.currentTimeMillis())
            val ears = setOf(DeviceComponentState(DeviceComponent.LEFT, ComponentStatus.IN_EAR))
            connected.loadInitialState(AppleState(battery = setOf(live), componentState = ears),
                AppleSettings(), AppleMetadata())
            devices[connected.macAddress] = connected
            manager.start()
            val delayed = result(buds(), SystemClock.elapsedRealtimeNanos() - 1_000_000_000L, connected)
            scanner.scanCallbacks.single().onScanResult(0, delayed)
            assertNotNull(connected.state.value.lidReport)
            assertTrue(connected.state.value.battery.contains(live))
            assertEquals(ears, connected.state.value.componentState)
            expireProximity()
            assertEquals(ConnectionState.CONNECTED, connected.connectionState.value)
            assertNull(connected.state.value.lidReport)
            assertTrue(connected.state.value.battery.contains(live))
            assertEquals(ears, connected.state.value.componentState)
        } finally {
            connected.aacp.stopMonitoring()
        }
    }

    @Test fun scopeCancellationReleasesScannerAndScreenReceiver() {
        val wake = Intent(Intent.ACTION_SCREEN_ON)
        val before = shadowOf(app).getReceiversForIntent(wake).toSet()
        // A standalone TestScope is a test-body coroutine and never completes without runTest.
        // Use the service's SupervisorJob lifecycle on the same virtual dispatcher.
        val job = SupervisorJob(scope.coroutineContext[Job])
        val owner = CoroutineScope(scope.coroutineContext + job)
        val session = BLEManager(app, owner, BLEManager.Options(1, 250), { devices }, emptyMap(), keys, inlineRadio)
        session.start()
        val callback = scanner.scanCallbacks.single()
        callback.onScanResult(0, result(buds()))
        screen(false)
        job.cancel()
        scope.runCurrent()
        assertEquals(before, shadowOf(app).getReceiversForIntent(wake).toSet())
        assertTrue(scanner.scanCallbacks.isEmpty())
        callback.onScanResult(0, result(buds()))
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        assertEquals(BLEManager.ScanStatus.STOPPED, session.scanStatus())
        assertEquals(BLEManager.ScanStatus.STOPPED, session.scanState.value)
    }

    @Test fun twoHostCallsBlockGesturesUntilAFreshIdleReportOrPresenceExpiry() {
        manager.start()
        val callback = scanner.scanCallbacks.single()
        fun report(value: Int) {
            elapse(100)
            callback.onScanResult(0, result(buds(value)))
        }
        report(0x0b)
        assertTrue(device.state.value.hasActiveCall())
        assertEquals(AccessoryState.Ringing, device.state.value.state)
        report(0x0a)
        assertTrue(device.state.value.hasActiveCall())
        assertEquals(AccessoryState.Call, device.state.value.state)
        report(0x04)
        assertFalse(device.state.value.hasActiveCall())
        report(0x0a)
        assertTrue(device.state.value.hasActiveCall())
        elapse(5_000L)
        assertFalse(device.state.value.hasActiveCall())
    }

    @Test fun expiryUsesRadioTimestampsAndDoesNotRefreshFromStaleOrCaseReports() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val received = SystemClock.elapsedRealtimeNanos()
        callback.onScanResult(0, result(buds(), received + 1))
        callback.onScanResult(0, result(buds(), received - 5_000_000_000L))
        callback.onScanResult(0, result(buds().apply { this[1] = 24 }))
        assertNull(device.state.value.lidReport)
        callback.onScanResult(0, result(buds(9), received - 2_000_000_000L))
        assertEquals(AccessoryState.HangingUp, device.state.value.state)
        assertFalse(device.settings.value.allowsProximityConnection(
            ProximityTrigger.INCOMING_CALL, device.state.value.state
        ))
        callback.onScanResult(0, result(buds(4), received - 2_000_000_001L))
        assertEquals(AccessoryState.HangingUp, device.state.value.state)
        elapse(2_999)
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 45, 4 to 5, 5 to 9)
        callback.onScanResult(0, result(case))
        assertEquals(45, device.state.value.battery.single { it.component == BatteryComponent.CASE }.level)
        assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
        elapse(1)
        assertNull(device.state.value.lidReport)
        assertTrue(device.state.value.componentState.isEmpty())
        assertTrue(manager.getCandidateDevicesForProxConnect().isEmpty())
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    @Test fun twoWornPairsHaveIndependentDeadlinesIncludingDelayedBatches() {
        val other = AppleDevice(
            app, adapter, adapter.getRemoteDevice("00:11:22:33:44:66"), ConnectionState.DISCONNECTED
        )
        try {
            devices[other.macAddress] = other
            manager.updateEncKeyMap(keys + (other.macAddress to key))
            manager.start()
            val callback = scanner.scanCallbacks.single()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            val received = SystemClock.elapsedRealtimeNanos()
            callback.onScanResult(0, result(buds(), received))
            scope.runCurrent()
            callback.onBatchScanResults(listOf(result(buds(), received - 4_000_000_000L, other)))
            assertEquals(2, manager.getCandidateDevicesForProxConnect().size)
            elapse(1_000)
            assertEquals(ConnectionState.DISCONNECTED, other.connectionState.value)
            assertEquals(device, manager.getCandidateDevicesForProxConnect().single().first)
            callback.onScanResult(0, result(buds()))
            elapse(4_000)
            assertEquals(ConnectionState.AVAILABLE, device.connectionState.value)
            elapse(1_000)
            assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
        } finally {
            other.aacp.stopMonitoring()
        }
    }

    @Test fun missingBudValuesDoNotDiscardAValidCaseReadingOrTriggerPresence() {
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 0, 4 to 0x7f, 5 to 0xff)
        callback.onScanResult(0, result(case))
        val battery = device.state.value.battery.single()
        assertEquals(BatteryComponent.CASE, battery.component)
        assertEquals(0, battery.level)
        assertNull(device.state.value.lidReport)
        assertEquals(ConnectionState.DISCONNECTED, device.connectionState.value)
    }

    // History is process-wide. A delayed report must not compete with a later
    // observation made on the shared fixture by a different test.
    private fun withHistoryPeer(address: String, verify: (AppleDevice) -> Unit) {
        val peer = AppleDevice(app, adapter, adapter.getRemoteDevice(address), ConnectionState.DISCONNECTED)
        devices[peer.macAddress] = peer
        try {
            manager.updateEncKeyMap(mapOf(peer.macAddress to key))
            verify(peer)
        } finally {
            manager.forget(peer.macAddress)
            peer.aacp.stopMonitoring()
        }
    }

    @Test fun afterExpiryWidgetsAndDeviceHistoryKeepTheLastReportedLevelsAndRadioTime() = withHistoryPeer("02:11:22:33:44:71") { peer ->
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val observed = SystemClock.elapsedRealtimeNanos()
        callback.onScanResult(0, result(buds(right = 36), observed - 4_000_000_000L, peer))
        callback.onScanResult(0, result(buds(right = 0), observed - 2_000_000_000L, peer))
        val lastTime = peer.state.value.battery.single { it.component == BatteryComponent.RIGHT }.timestamp
        assertEquals(ConnectionState.AVAILABLE, peer.connectionState.value)
        val levels = listOf(80, 0, 61)
        assertEquals(levels, peer.aacp.widgetReadings().map { it.level })
        scope.runCurrent()
        elapse(3_000)
        assertEquals(ConnectionState.DISCONNECTED, peer.connectionState.value)
        val stored = peer.aacp.historicalReadings(7)
        assertEquals(levels, stored.map { it.level })
        assertTrue(stored.all { it.historical && !it.charging })
        assertEquals(lastTime, stored[1].observedAt)
        assertEquals(stored, peer.aacp.widgetReadings())
        peer.updateSettings { it.copy(showBatteryHistory = false) }
        assertTrue(peer.aacp.widgetReadings().all { it.level == null })
    }

    @Test fun aCaseOnlyUpdateCanRefreshHistoryWithoutRevivingTheAudioRoute() = withHistoryPeer("02:11:22:33:44:72") { peer ->
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        manager.start()
        val callback = scanner.scanCallbacks.single()
        val observed = SystemClock.elapsedRealtimeNanos()
        callback.onScanResult(0, result(buds(right = 29), observed - 4_000_000_000L, peer))
        scope.runCurrent()
        elapse(1_000)
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 0, 4 to 0x7f, 5 to 0xff)
        callback.onScanResult(0, result(case, owner = peer))
        assertEquals(ConnectionState.DISCONNECTED, peer.connectionState.value)
        assertEquals(listOf(80, 29, 0), peer.aacp.widgetReadings().map { it.level })
        assertTrue(peer.aacp.widgetReadings().all { it.historical && !it.charging })
        assertTrue(manager.getCandidateDevicesForProxConnect().isEmpty())
    }

    @Test fun lateCaseReportsCannotOverwriteNewerBudsReadings() {
        manager.start()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        val callback = scanner.scanCallbacks.single()
        val observed = SystemClock.elapsedRealtimeNanos()
        callback.onScanResult(0, result(buds(right = 0), observed))
        val case = byteArrayOf(7, 17, 6) + encrypted(1 to 0x20, 3 to 40, 4 to 33, 5 to 99)
        callback.onScanResult(0, result(case, observed - 100))
        assertEquals(0, device.state.value.battery.single { it.component == BatteryComponent.RIGHT }.level)
        assertEquals(61, device.state.value.battery.single { it.component == BatteryComponent.CASE }.level)
    }
}
