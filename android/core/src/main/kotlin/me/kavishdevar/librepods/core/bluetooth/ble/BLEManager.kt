package me.kavishdevar.librepods.core.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.verifyRPA
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.apple.DeviceColor
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.LidReport
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Duration.Companion.nanoseconds

@SuppressLint("MissingPermission")
class BLEManager(
    private val context: Context,
    private val scope: CoroutineScope,

    options: Options,

    private val getDevices: () -> Map<MacAddress, Device<*, *, *>>,

    irkMap: Map<MacAddress, ByteArray>,
    encKeyMap: Map<MacAddress, ByteArray>,
    // Keep registration, flush and cleanup in order, independent of service shutdown.
    private val scannerDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    companion object {
        private const val TAG = "BLEManager"
        private const val PRESENCE_NANOS = 5_000_000_000L
        private const val QUIET_AFTER_NANOS = 30_000_000_000L
        private const val QUIET_INTERVAL_MS = 1_000L
        // Avoid repeatedly re-registering the scanner when the display flickers on and off.
        private const val SCREEN_OFF_GRACE_MS = 16_000L
        private const val START_WINDOW_MS = 30_001L
        private const val MAX_STARTS = 5
        private fun validKeys(keys: Map<MacAddress, ByteArray>) =
            keys.filterValues { it.size == 16 }.mapValues { it.value.copyOf() }
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private var irkMap = validKeys(irkMap)
    private var encKeyMap = validKeys(encKeyMap)
    private val rpasByPublicMac = mutableMapOf<MacAddress, MutableSet<MacAddress>>()
    private val rejectedRandomMac = mutableSetOf<MacAddress>()

    private var batches: BatchRequests? = null

    // Scan timestamps are monotonic nanoseconds. A case-only report never extends buds presence.
    private val lastSeenMap = mutableMapOf<MacAddress, Long>()
    private val batteryOrder = BleBatteryOrder()
    private var connectionTimeoutJob: Job? = null

    private var options = options.normalized()
    private var interactive = true
    // A new registration may deliver a recent batch collected before a screen pause.
    // Null means the next registration must establish a new freshness boundary.
    private var acceptSinceNanos: Long? = 0L
    private var interactiveSince = 0L
    private val starts = ArrayDeque<Long>()
    private val radio = scannerDispatcher.asExecutor()
    private var opening: Start? = null
    private var registration: Registration? = null
    private val runningProfile get() = registration?.profile
    private var settingsPending = false
    private var screenReceiver: BroadcastReceiver? = null
    private var powerChange: Job? = null
    private val current get() = registration?.callback
    private var requested = false
    private var failures = 0
    private var immediate = false
    private var restart: Job? = null
    private var restartAt = 0L
    private val _scanState = MutableStateFlow(ScanStatus.STOPPED)
    val scanState = _scanState.asStateFlow()

    init {
        scope.coroutineContext[Job]?.invokeOnCompletion { stop() }
    }

    data class Options(
        val mode: Int = ScanSettings.SCAN_MODE_BALANCED,
        val reportDelay: Long = 250L,
        val pauseWhenScreenOff: Boolean = false,
        val slowIdleChecks: Boolean = false
    ) {
        val canSlowIdleChecks get() = reportDelay in 1 until QUIET_INTERVAL_MS

        fun normalized() = copy(
            mode = mode.coerceIn(ScanSettings.SCAN_MODE_LOW_POWER, ScanSettings.SCAN_MODE_LOW_LATENCY),
            reportDelay = if (reportDelay <= 0L) 0L else reportDelay.coerceIn(50L, 2500L)
        )
    }

    enum class ScanStatus { STOPPED, PAUSED, STARTING, LISTENING, RETRYING, UNAVAILABLE }

    // Publish the result of a transition, never the gap while replacing a callback.
    // Receiving a packet and observing the state require no extra timers or registrations.
    private inline fun changeScan(action: () -> Unit) {
        synchronized(this) {
            try {
                action()
            } finally {
                _scanState.value = scanStatus()
            }
        }
    }

    /** A registered callback says nothing about whether any particular accessory was seen. */
    @Synchronized fun scanStatus(): ScanStatus = when {
        !requested || !scope.isActive || !hasTarget() -> ScanStatus.STOPPED
        pausedForScreen() -> ScanStatus.PAUSED
        registration?.listening == true -> ScanStatus.LISTENING
        opening != null || current != null -> ScanStatus.STARTING
        restart?.isActive == true -> ScanStatus.RETRYING
        else -> ScanStatus.UNAVAILABLE
    }

    // Some stacks silently drop a sixth registration in 30 seconds. A settings change,
    // retry, manual restart and power transition all draw from the same allowance.
    private fun nextStartDelay(): Long {
        val now = SystemClock.elapsedRealtime()
        while (starts.isNotEmpty() && now - starts.first() >= START_WINDOW_MS) starts.removeFirst()
        return if (starts.size < MAX_STARTS) 0L else START_WINDOW_MS - (now - starts.first())
    }

    private fun scheduleRestart(waitMillis: Long, settings: Boolean = false) {
        settingsPending = settings
        restartAt = SystemClock.elapsedRealtime() + waitMillis
        armRestart(waitMillis)
    }

    private fun armRestart(waitMillis: Long) {
        restart?.cancel()
        restart = scope.launch {
            delay(waitMillis)
            changeScan {
                if (isActive && requested) {
                    restart = null
                    startScan()
                }
            }
        }
    }

    private fun retry(error: Int? = null, failedProfile: ScanProfile? = null) {
        if (!requested || !scope.isActive) return
        if (error == ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED) {
            if (failedProfile?.delayMs == 0L) return
            immediate = true
        }
        val delay = if (error == ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY) 31_000L
            else (2_000L shl failures.coerceAtMost(5)).coerceAtMost(60_000L)
        failures = (failures + 1).coerceAtMost(5)
        scheduleRestart(delay)
    }

    private fun rememberRejection(mac: MacAddress) {
        if (rejectedRandomMac.size >= 512) rejectedRandomMac.remove(rejectedRandomMac.first())
        rejectedRandomMac.add(mac)
    }

    private fun expirePresence(address: MacAddress) {
        if (lastSeenMap.remove(address) == null) return
        val device = getDevices()[address] as? AppleDevice ?: return
        device.expireAvailability()
        device.updateState {
            it.copy(
                lidReport = null,
                componentState = if (device.connectionState.value == ConnectionState.DISCONNECTED)
                    emptySet() else it.componentState
            )
        }
    }

    private fun clearPresence() {
        connectionTimeoutJob?.cancel()
        connectionTimeoutJob = null
        lastSeenMap.keys.toList().forEach(::expirePresence)
        batteryOrder.clear()
    }

    // Wake at the next actual expiry, never periodically when no buds have been seen.
    // A delayed batch can contain a new pair whose first sighting predates the current timer.
    private fun markSeen(address: MacAddress, received: Long) {
        val earliest = lastSeenMap.values.minOrNull()
        lastSeenMap[address] = received
        if (earliest != null && received >= earliest && connectionTimeoutJob?.isActive == true) return
        scheduleExpiry()
    }

    private fun expireDue(now: Long) {
        lastSeenMap.filterValues { now - it >= PRESENCE_NANOS }.keys.forEach(::expirePresence)
    }

    private fun scheduleExpiry() {
        connectionTimeoutJob?.cancel()
        connectionTimeoutJob = null
        if (lastSeenMap.isEmpty()) return
        connectionTimeoutJob = scope.launch {
            while (isActive) {
                val wait = synchronized(this@BLEManager) {
                    if (!isActive) return@launch
                    val now = SystemClock.elapsedRealtimeNanos()
                    expireDue(now)
                    val first = lastSeenMap.values.minOrNull() ?: return@launch
                    (PRESENCE_NANOS - (now - first)).nanoseconds
                }
                delay(wait)
            }
        }
    }

    private fun callback(acceptSince: Long) = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            synchronized(this@BLEManager) {
                if (current !== this || !scope.isActive || result.timestampNanos < acceptSince) return
                failures = 0
                try {
                    processScanResult(result)
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "Ignoring invalid BLE scan result")
                } catch (_: SecurityException) {
                    stop()
                }
            }
        }

        override fun onBatchScanResults(results: List<ScanResult?>?) {
            results?.filterNotNull()?.sortedBy { it.timestampNanos }?.forEach { onScanResult(0, it) }
            synchronized(this@BLEManager) {
                if (current === this && scope.isActive) batches?.batchDelivered()
            }
        }

        override fun onScanFailed(errorCode: Int) {
            changeScan {
                if (current !== this) return
                Log.w(TAG, "BLE scan failed: $errorCode")
                val failed = runningProfile
                stopScan()
                retry(errorCode, failed)
            }
        }
    }

    private fun hasTarget(): Boolean {
        val devices = getDevices()
        return encKeyMap.keys.any { devices[it] is AppleDevice }
    }

    private fun isInteractive() = context.getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun pausedForScreen() = !interactive && options.pauseWhenScreenOff

    // Keep the receiver, start quota and any platform backoff. Drop the registration
    // and nearby-only state before the device can sleep through a delayed transition.
    private fun pauseUntilWake() {
        interactive = false
        acceptSinceNanos = null
        powerChange?.cancel()
        powerChange = null
        if (settingsPending) {
            restart?.cancel()
            restart = null
            settingsPending = false
        }
        stopScan()
    }

    private fun applyPowerProfile(awake: Boolean) {
        val before = profile()
        interactive = awake
        if (restart?.isActive == true) {
            // Handler delays can pause in deep sleep. Keep the original
            // elapsed-time deadline even if the scan profile didn't change.
            val remaining = restartAt - SystemClock.elapsedRealtime()
            if (remaining > 0L) {
                armRestart(remaining)
                return
            }
            restart?.cancel()
            restart = null
        } else if (before == profile()) return
        startScan()
    }

    private fun monitorScreen() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                changeScan {
                    if (screenReceiver !== this) return
                    val owner = this
                    val awake = isInteractive()
                    if (!awake && options.pauseWhenScreenOff) {
                        pauseUntilWake()
                        return
                    }
                    // The radio profile may have to wait for the grace period or
                    // registration budget. Local batch requests need not wait.
                    batches?.displayChanged(awake)
                    val now = SystemClock.elapsedRealtime()
                    // Handler delays pause during deep sleep, but scan timestamps keep advancing.
                    // Reconcile before the profile check, even if both scan profiles are identical.
                    if (awake && lastSeenMap.isNotEmpty()) {
                        expireDue(SystemClock.elapsedRealtimeNanos())
                        scheduleExpiry()
                    }
                    powerChange?.cancel()
                    val pendingWake = awake && restart?.isActive == true
                    if (interactive == awake && !pendingWake) return
                    val standbyDelay = SCREEN_OFF_GRACE_MS - (now - interactiveSince)
                    powerChange = scope.launch {
                        // When the display has been on long enough, change the profile
                        // now, before deep sleep can suspend a new delay.
                        if (!awake && standbyDelay > 0L) delay(standbyDelay)
                        changeScan {
                            if (!isActive || !requested || screenReceiver !== owner || isInteractive() != awake) return@launch
                            applyPowerProfile(awake)
                        }
                    }
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, Context.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
        interactive = isInteractive()
        if (pausedForScreen()) acceptSinceNanos = null
        interactiveSince = SystemClock.elapsedRealtime()
    }

    private data class ScanProfile(val mode: Int, val delayMs: Long)

    private fun profile(): ScanProfile? = if (pausedForScreen()) {
        null
    } else if (!interactive) {
        // Stay reachable for calls. Avoid Android's periodic batch alarms while asleep.
        ScanProfile(ScanSettings.SCAN_MODE_LOW_POWER, 0L)
    } else {
        ScanProfile(options.mode, if (immediate) 0L else options.reportDelay)
    }

    fun start() = changeScan {
        if (!scope.isActive) return@changeScan
        requested = true
        if (restart?.isActive != true) startScan()
    }

    private fun startScan() {
        if (!requested || !scope.isActive || !hasTarget()) return
        monitorScreen()
        val desired = profile() ?: return
        if (runningProfile == desired) {
            opening = null
            return
        }
        if (opening?.profile == desired) return
        opening = null
        val wait = nextStartDelay()
        if (wait > 0) {
            scheduleRestart(wait)
            return
        }

        val request = Start(desired)
        opening = request
        radio.execute { register(request) }
    }

    private class Start(val profile: ScanProfile)

    private class Registration(
        val scanner: BluetoothLeScanner,
        val profile: ScanProfile,
        val since: Long,
        val callback: ScanCallback
    ) {
        var listening = false
        var attempted = false // Accessed only by the serial worker.
    }

    // Android 13 may wait up to two seconds for a scanner ID. Do not hold
    // the state lock during registration, flushes or cleanup. In particular,
    // stop() must retire callbacks immediately even if the stack is stuck.
    private fun register(request: Start) {
        if (!synchronized(this) { opening === request && scope.isActive }) return
        val enabled = runCatching { bluetoothAdapter?.isEnabled }.getOrNull() == true
        val scanner = if (enabled) runCatching { bluetoothAdapter?.bluetoothLeScanner }.getOrNull() else null
        var previous: Registration? = null
        lateinit var next: Registration
        changeScan {
            if (opening !== request) return
            opening = null
            if (!enabled || !scope.isActive || !requested || !hasTarget() || request.profile != profile()) return
            if (scanner == null) {
                Log.w(TAG, "BLE scanner not available yet")
                retry()
                return
            }
            // A previous worker can consume the last slot after this request
            // was queued. Check again before retiring a working registration.
            val wait = nextStartDelay()
            if (wait > 0) {
                scheduleRestart(wait)
                return
            }

            // Keep the old callback until a replacement scanner is available.
            previous = detachScan(clear = false)
            val since = acceptSinceNanos ?: SystemClock.elapsedRealtimeNanos()
            next = Registration(scanner, request.profile, since, callback(since))
            registration = next
        }
        previous?.let(::unregister)
        synchronized(this) {
            if (registration !== next || !scope.isActive) return
            starts.addLast(SystemClock.elapsedRealtime())
        }

        try {
            next.attempted = true
            startPlatformScan(next)
        } catch (e: Exception) {
            changeScan {
                if (registration !== next) return
                stopScan()
                if (e !is SecurityException) retry()
                Log.w(TAG, "Unable to start BLE scan", e)
            }
            return
        }

        changeScan {
            if (registration !== next || !scope.isActive) return
            next.listening = true
            acceptSinceNanos = next.since
            // Anchor standby to the running scan, not to each display pulse.
            if (interactive) interactiveSince = SystemClock.elapsedRealtime()
            // Android may keep a batch for at least 5s. Only the interactive
            // profile needs early delivery for the sub-second lid popup.
            val delayMs = next.profile.delayMs
            if (delayMs > 0L) batches = BatchRequests(next.scanner, next.callback, delayMs.coerceAtLeast(250L))
        }
    }

    private fun startPlatformScan(next: Registration) {
        val (mode, delayMs) = next.profile
        val scanSettings = ScanSettings.Builder()
            .setScanMode(mode)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(delayMs)
            .build()

        val budsFilter = ScanFilter.Builder()
            .setManufacturerData(
                0x004C,
                byteArrayOf(0x07, 0x00, 0x01),
                byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte())
            )
            .build()

        val chargingCaseFilter = ScanFilter.Builder()
            .setManufacturerData(
                0x004C,
                byteArrayOf(0x07, 0x00, 0x06),
                byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte())
            )
            .build()

        next.scanner.startScan(listOf(budsFilter, chargingCaseFilter), scanSettings, next.callback)
    }

    // One timer per batched registration. Slowing down does not change the radio
    // profile or cost a registration. A matched case can wake delivery on its own.
    private inner class BatchRequests(
        private val scanner: BluetoothLeScanner,
        private val callback: ScanCallback,
        private val interval: Long
    ) {
        private var displayOn = isInteractive()
        private var lastSignal = -1L
        private var idleSince = SystemClock.elapsedRealtimeNanos()
        private var slowRequestAt = 0L
        private var overdueStandby: Job? = null
        private var job = start()

        fun stop() {
            job.cancel()
            overdueStandby?.cancel()
        }

        // Called under the same monitor as registration changes and the flush below.
        fun active(received: Long) {
            if (received <= lastSignal) return
            lastSignal = received
            resumeFastDelivery()
        }

        fun displayChanged(awake: Boolean) {
            displayOn = awake
            if (awake && !shouldSlow()) resumeFastDelivery()
        }

        fun resetIdle() {
            idleSince = SystemClock.elapsedRealtimeNanos()
            if (displayOn) resumeFastDelivery()
        }

        // Sleep can suspend both the grace timer and a quota retry. Use the next
        // existing batch callback or check, including an empty system batch. No
        // alarm or additional polling, and no registration on the callback thread.
        private fun standbyDue(): Boolean {
            if (displayOn) return false
            val now = SystemClock.elapsedRealtime()
            return if (interactive) now - interactiveSince >= SCREEN_OFF_GRACE_MS
            else restart?.isActive == true && now >= restartAt
        }

        fun batchDelivered() {
            if (!standbyDue() || overdueStandby?.isActive == true) return
            overdueStandby = scope.launch {
                synchronized(this@BLEManager) {
                    if (isActive && current === callback) finishStandbyIfDue()
                }
            }
        }

        private fun finishStandbyIfDue() {
            if (!standbyDue() || isInteractive()) return
            powerChange?.cancel()
            powerChange = null
            changeScan { applyPowerProfile(awake = false) }
        }

        private fun shouldSlow(): Boolean {
            if (interval >= QUIET_INTERVAL_MS) return false
            if (displayOn && !options.slowIdleChecks) return false
            val now = SystemClock.elapsedRealtimeNanos()
            if (!displayOn) return lastSignal < 0L || now - lastSignal >= PRESENCE_NANOS
            return now - maxOf(lastSignal, idleSince) >= QUIET_AFTER_NANOS
        }

        private fun resumeFastDelivery() {
            if (slowRequestAt == 0L) return
            // A delay follows uptime, unlike the radio timestamps. Never postpone a
            // request already due sooner, even during rapid notification wakes.
            val remaining = slowRequestAt - SystemClock.uptimeMillis()
            slowRequestAt = 0L
            if (remaining <= interval) return
            job.cancel()
            job = start()
        }

        private fun start() = scope.launch {
            var wait = interval
            while (isActive) {
                delay(wait)
                synchronized(this@BLEManager) {
                    if (!isActive || current !== callback) return@launch
                    finishStandbyIfDue()
                    if (!isActive || current !== callback) return@launch
                    wait = if (shouldSlow()) QUIET_INTERVAL_MS else interval
                    slowRequestAt = if (wait > interval) SystemClock.uptimeMillis() + wait else 0L
                }
                try {
                    withContext(scannerDispatcher) {
                        if (synchronized(this@BLEManager) { current === callback }) {
                            scanner.flushPendingScanResults(callback)
                        }
                    }
                } catch (e: RuntimeException) {
                    changeScan {
                        if (!isActive || current !== callback) return@launch
                        stopScan()
                        if (e !is SecurityException) retry()
                    }
                    return@launch
                }
            }
        }
    }

    fun stop() = changeScan {
        requested = false
        suspendScanning()
    }

    private fun suspendScanning() {
        powerChange?.cancel()
        powerChange = null
        screenReceiver?.let(context::unregisterReceiver)
        screenReceiver = null
        restart?.cancel()
        restart = null
        failures = 0
        immediate = false
        stopScan()
        rejectedRandomMac.clear()
        rpasByPublicMac.clear()
    }

    private fun stopScan() {
        opening = null
        val old = detachScan(clear = true) ?: return
        // This must run even if the owning service scope has been cancelled.
        radio.execute { unregister(old) }
    }

    private fun detachScan(clear: Boolean): Registration? {
        val old = registration
        registration = null
        batches?.stop()
        batches = null
        if (clear) clearPresence()
        return old
    }

    private fun unregister(old: Registration) {
        if (!old.attempted) return
        try {
            old.scanner.stopScan(old.callback)
            Log.i(TAG, "stopped BLE scan")
        } catch (e: Exception) {
            Log.e(TAG, "error stopping BLE scan", e)
        }
    }

    @Synchronized fun updateIrkMap(irkMap: Map<MacAddress, ByteArray>) {
        rpasByPublicMac.clear()
        this.irkMap = validKeys(irkMap)
        rejectedRandomMac.clear()
    }

    fun updateEncKeyMap(encKeyMap: Map<MacAddress, ByteArray>) = changeScan {
        val next = validKeys(encKeyMap)
        val removed = this.encKeyMap.keys.filter { !this.encKeyMap[it].contentEquals(next[it]) }
        removed.forEach(::expirePresence)
        removed.forEach(batteryOrder::forget)
        this.encKeyMap = next
        rejectedRandomMac.clear()
        // Service publishes the device before its keys. Neither frame type is usable
        // without the encryption key. Bluetooth pairing itself does not require this scan.
        if (!hasTarget()) suspendScanning()
        else if (requested && restart?.isActive != true) startScan()
    }

    fun configure(settings: Options) = changeScan {
        val next = settings.normalized()
        if (next == options) return@changeScan
        val before = profile()
        if (next.slowIdleChecks != options.slowIdleChecks) batches?.resetIdle()
        options = next
        if (!requested || !hasTarget()) return@changeScan
        if (next.pauseWhenScreenOff && !isInteractive()) {
            pauseUntilWake()
            return@changeScan
        }
        if (before == profile()) return@changeScan
        // Coalesce settings without shortening a platform failure's backoff.
        if (restart?.isActive == true && !settingsPending) return@changeScan
        // Keep the current registration through the debounce. Its live reports still
        // count, and each pair retains its independent radio-time expiry. startScan
        // will swap callbacks only when the replacement is ready to register.
        if (current != null && runningProfile == profile()) {
            opening = null
            restart?.cancel()
            restart = null
            settingsPending = false
            return@changeScan
        }
        scheduleRestart(500L, settings = true)
    }

    fun forget(address: MacAddress) = changeScan {
        expirePresence(address)
        rpasByPublicMac.remove(address)
        batteryOrder.forget(address)
        irkMap = irkMap - address
        encKeyMap = encKeyMap - address
        rejectedRandomMac.clear()
        if (!hasTarget()) suspendScanning()
    }

    private fun processScanResult(result: ScanResult) {
        if (result.dataStatus != ScanResult.DATA_COMPLETE) return
        val received = result.timestampNanos
        val age = SystemClock.elapsedRealtimeNanos() - received
        if (received < 0L || age !in 0L until PRESENCE_NANOS) return
        val data = result.scanRecord?.getManufacturerSpecificData(0x004C)?.proximityRecord() ?: return
        val observedAt = System.currentTimeMillis() - age / 1_000_000L

        // A case is matched against the saved keys independently of the buds' rotating address.
        if (data[2].toInt() == 0x06) {
            handleAppleCaseAdvertisement(data, received, observedAt, result.rssi)
            return
        }

        val macAddress = MacAddress(result.device.address)
        if (macAddress in rejectedRandomMac) return
        val publicMac = resolveDeviceMac(macAddress) ?: return
        if (received <= (lastSeenMap[publicMac] ?: -1L)) return
        handleResolvedAppleBudsAdvertisement(publicMac, data, received, observedAt, result.rssi)
    }

    private fun resolveDeviceMac(bleMac: MacAddress): MacAddress? {
        val devices = getDevices()
        var deviceMac: MacAddress? = devices[bleMac]?.macAddress

        if (deviceMac == null) {
            rpasByPublicMac.forEach { (address, addresses) ->
                if (addresses.contains(bleMac)) deviceMac = address
            }
        }

        if (deviceMac == null) {
            irkMap.forEach { (macAddress, irk) ->
                if (verifyRPA(bleMac.value, irk)) {
                    Log.i(TAG, "new RPA verified for device ${macAddress.toRedactedString()}")
                    deviceMac = macAddress
                    val addresses = rpasByPublicMac.getOrPut(macAddress) { mutableSetOf() }
                    if (addresses.size >= 8) addresses.remove(addresses.first())
                    addresses.add(bleMac)
                }
            }
        }

        if (deviceMac == null) {
            rememberRejection(bleMac)
        }

        return devices[deviceMac]?.macAddress
    }

    @SuppressLint("GetInstance")
    private fun decrypt(data: ByteArray, start: Int, key: ByteArray): ByteArray? = try {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        cipher.doFinal(data, start, 16)
    } catch (_: java.security.GeneralSecurityException) {
        null
    }

    private fun handleResolvedAppleBudsAdvertisement(
        publicMac: MacAddress,
        data: ByteArray,
        received: Long,
        observedAt: Long,
        rssi: Int
    ) {
        val device = getDevices()[publicMac] as? AppleDevice ?: return
        val key = encKeyMap[publicMac] ?: return
        val plaintext = decrypt(data, 11, key) ?: return
        markSeen(publicMac, received)
        batches?.active(received)
        device.recordSignal(rssi, received, observedAt, chargingCase = false)

        val status = data[5].toInt() and 0xFF
        val lid = data[8].toInt() and 0xFF
        val color = DeviceColor.fromProximity(data[9])
        val state = AccessoryState.fromProximity(data[10])

        val primaryLeft = ((status shr 5) and 0x01) == 1
        val thisInCase = ((status shr 6) and 0x01) == 1
        val xorFactor = primaryLeft xor thisInCase

        val isLeftInEar = if (xorFactor) (status and 0x08) != 0 else (status and 0x02) != 0
        val isRightInEar = if (xorFactor) (status and 0x02) != 0 else (status and 0x08) != 0

        val isFlipped = !primaryLeft

        val leftByteIndex = if (isFlipped) 2 else 1
        val rightByteIndex = if (isFlipped) 1 else 2

        val batteries = plaintext.readBleBatteries(
            BatterySource.BUDS_ADVERT, observedAt, case = 3, left = leftByteIndex, right = rightByteIndex
        )
        val updates = batteryOrder.accept(publicMac, received, batteries)
        fun inCase(part: BatteryComponent) = batteries.any {
            it.component == part && (it.status == BatteryStatus.CHARGING || it.status == BatteryStatus.OPTIMIZED_CHARGING)
        }
        val report = LidReport(lid and 8 == 0, lid and 7,
            !isLeftInEar && inCase(BatteryComponent.LEFT),
            !isRightInEar && inCase(BatteryComponent.RIGHT))
        fun status(worn: Boolean, docked: Boolean) = when {
            worn -> ComponentStatus.IN_EAR
            docked -> ComponentStatus.IN_CASE
            else -> ComponentStatus.OUT_OF_EAR
        }
        val components = setOf(
            DeviceComponentState(DeviceComponent.LEFT, status(isLeftInEar, report.leftInCase)),
            DeviceComponentState(DeviceComponent.RIGHT, status(isRightInEar, report.rightInCase))
        )
        // Publish one coherent observation. Keep live control-channel ear detection authoritative.
        device.updateState { current ->
            current.copy(
                state = state,
                lidReport = report,
                battery = current.battery.mergeBleReadings(updates),
                primaryComponent = when {
                    report.leftInCase || report.rightInCase -> current.primaryComponent
                    primaryLeft -> DeviceComponent.LEFT
                    else -> DeviceComponent.RIGHT
                },
                componentState = if (device.connectionState.value == ConnectionState.CONNECTED)
                    current.componentState else components
            )
        }
        device.aacp.recordNearbyBattery(updates)
        if (device.metadata.value.color != color) device.updateMetadata { it.copy(color = color) }
        device.markAvailable()
    }

    private fun handleAppleCaseAdvertisement(data: ByteArray, received: Long, observedAt: Long, rssi: Int) {
        val devices = getDevices()
        for ((publicMac, key) in encKeyMap) {
            val device = devices[publicMac] as? AppleDevice ?: continue
            val plaintext = decrypt(data, 3, key) ?: continue
            if (!isValidCasePlaintext(plaintext)) continue
            batches?.active(received)
            device.recordSignal(rssi, received, observedAt, chargingCase = true)
            val batteries = plaintext.readBleBatteries(
                BatterySource.CASE_ADVERT, observedAt, case = 3, left = 4, right = 5
            )
            val updates = batteryOrder.accept(publicMac, received, batteries)
            if (updates.isNotEmpty()) {
                device.updateState { it.copy(battery = it.battery.mergeBleReadings(updates)) }
                device.aacp.recordNearbyBattery(updates)
            }
            return
        }
    }

    private fun isValidCasePlaintext(pt: ByteArray): Boolean {
        if (pt.size != 16) return false
        if (pt[1] != 0x20.toByte() || pt[15] != 0.toByte()) return false
        return (3..5).all { index ->
            val level = pt[index].toInt() and 0x7F
            level == 0x7F || level <= 100
        }
    }

    @Synchronized fun getCandidateDevicesForProxConnect(): List<Pair<AppleDevice, AccessoryState>> {
        val now = SystemClock.elapsedRealtimeNanos()
        return getDevices().values
            .filterIsInstance<AppleDevice>()
            .mapNotNull { device ->
                val lastSeen = lastSeenMap[device.macAddress] ?: return@mapNotNull null
                val report = device.state.value

                val isFresh = now - lastSeen in 0L until PRESENCE_NANOS
                val local = device.connectionState.value
                val isNotConnectedLocally = local == ConnectionState.AVAILABLE || local == ConnectionState.DISCONNECTED
                val hasBudInEar = report.componentState.any { it.status == ComponentStatus.IN_EAR }

                if (isFresh && isNotConnectedLocally && hasBudInEar) {
                    device to report.state
                } else {
                    null
                }
            }
    }
}
