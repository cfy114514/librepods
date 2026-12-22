package me.kavishdevar.librepods.core.bluetooth.ble

import android.annotation.SuppressLint
import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.core.devices.mergeReadings
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.verifyRPA
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.apple.DeviceColor
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.core.devices.hasSameState
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@SuppressLint("MissingPermission")
class BLEManager(
    private val context: Context,
    private val scope: CoroutineScope,

    private var scanMode: Int,
    private var reportDelay: Long,

    private val getDevices: () -> Map<MacAddress, Device<*, *, *>>,

    irkMap: Map<MacAddress, ByteArray>,
    encKeyMap: Map<MacAddress, ByteArray>,
) {
    companion object {
        private const val TAG = "BLEManager"
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private var irkMap = irkMap.toMap()
    private var encKeyMap = encKeyMap.toMap()
    private val rpasByPublicMac = mutableMapOf<MacAddress, MutableSet<MacAddress>>()
    private val caseAddressByPublicMac = mutableMapOf<MacAddress, MutableSet<MacAddress>>()
    private val rejectedRandomMac = mutableSetOf<MacAddress>()

    private var flushJob: Job? = null

    private val lastSeenMap = mutableMapOf<MacAddress, Long>()
    private var connectionTimeoutJob: Job? = null

    private val timeoutDuration = 5.seconds
    private var current: ScanCallback? = null
    private var requested = false
    private var failures = 0
    private var immediate = false
    private var restart: Job? = null

    enum class ScanStatus { STOPPED, LISTENING, RETRYING, UNAVAILABLE }

    /** A registered callback says nothing about whether any particular accessory was seen. */
    @Synchronized fun scanStatus(): ScanStatus = when {
        !requested || !scope.isActive -> ScanStatus.STOPPED
        current != null -> ScanStatus.LISTENING
        restart?.isActive == true -> ScanStatus.RETRYING
        else -> ScanStatus.UNAVAILABLE
    }

    private fun scheduleRestart(waitMillis: Long) {
        restart?.cancel()
        restart = scope.launch {
            delay(waitMillis)
            synchronized(this@BLEManager) {
                if (isActive && requested) {
                    restart = null
                    startScan()
                }
            }
        }
    }

    private fun retry(error: Int? = null) {
        if (!requested || !scope.isActive) return
        if (error == ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED) {
            if (immediate || reportDelay <= 0) return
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

    @Synchronized private fun expire(owner: ScanCallback, all: Boolean = false) {
        if (current !== owner) return
        val now = SystemClock.elapsedRealtime()
        getDevices().values.filterIsInstance<AppleDevice>().forEach { device ->
            val seen = lastSeenMap[device.macAddress] ?: return@forEach
            if (all || now - seen > timeoutDuration.inWholeMilliseconds) {
                lastSeenMap.remove(device.macAddress)
                device.updateState { it.copy(lidReport = null) }
                device.expireAvailability()
            }
        }
        if (all) {
            lastSeenMap.clear()
            current = null
            flushJob?.cancel()
            connectionTimeoutJob?.cancel()
        }
    }

    private fun callback() = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            synchronized(this@BLEManager) {
                if (current !== this) return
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
        }

        override fun onScanFailed(errorCode: Int) {
            synchronized(this@BLEManager) {
                if (current !== this) return
                Log.w(TAG, "BLE scan failed: $errorCode")
                stopScan()
                retry(errorCode)
            }
        }
    }

    @Synchronized fun start() {
        requested = true
        if (restart?.isActive != true) startScan()
    }

    private fun startScan() {
        if (current != null || !requested || !scope.isActive) return
        if (runCatching { bluetoothAdapter?.isEnabled }.getOrNull() != true) return
        val scanCallback = callback()
        val bleScanner = runCatching { bluetoothAdapter?.bluetoothLeScanner }.getOrNull()
        if (bleScanner == null) {
            Log.w(TAG, "BLE scanner not available yet")
            retry()
            return
        }

        val delayMs = if (immediate || reportDelay <= 0L) 0L else reportDelay.coerceIn(50L, 2500L)
        val scanSettings = ScanSettings.Builder()
            .setScanMode(scanMode.coerceIn(ScanSettings.SCAN_MODE_LOW_POWER, ScanSettings.SCAN_MODE_LOW_LATENCY))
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

        try {
            current = scanCallback
            bleScanner.startScan(listOf(budsFilter, chargingCaseFilter), scanSettings, scanCallback)
        } catch (e: Exception) {
            if (current !== scanCallback) return
            expire(scanCallback, all = true)
            if (e !is SecurityException) retry()
            Log.w(TAG, "Unable to start BLE scan", e)
            return
        }
        if (current !== scanCallback) return
        connectionTimeoutJob = scope.launch {
            while (isActive) {
                delay(timeoutDuration / 2)
                expire(scanCallback)
            }
        }
        // Immediate delivery has no pending batch to flush.
        if (delayMs == 0L) return
        flushJob = scope.launch {
            while (isActive) {
                delay(delayMs.coerceAtLeast(250L).milliseconds)
                synchronized(this@BLEManager) {
                    if (current !== scanCallback) return@launch
                    try {
                        bleScanner.flushPendingScanResults(scanCallback)
                    } catch (e: RuntimeException) {
                        stopScan()
                        if (e !is SecurityException) retry()
                        return@launch
                    }
                }
            }
        }
    }

    @Synchronized fun stop() {
        requested = false
        restart?.cancel()
        restart = null
        failures = 0
        immediate = false
        stopScan()
        rejectedRandomMac.clear()
        rpasByPublicMac.clear()
        caseAddressByPublicMac.clear()
    }

    private fun stopScan() {
        val scanCallback = current ?: return
        expire(scanCallback, all = true)
        val bleScanner = runCatching { bluetoothAdapter?.bluetoothLeScanner }.getOrNull() ?: return
        try {
            bleScanner.stopScan(scanCallback)
            Log.i(TAG, "stopped BLE scan")
        } catch (e: Exception) {
            Log.e(TAG, "error stopping BLE scan", e)
        }
    }

    @Synchronized fun updateIrkMap(irkMap: Map<MacAddress, ByteArray>) {
        rpasByPublicMac.clear()
        this.irkMap = irkMap.toMap()
        rejectedRandomMac.clear()
    }

    @Synchronized fun updateEncKeyMap(encKeyMap: Map<MacAddress, ByteArray>) {
        caseAddressByPublicMac.clear()
        this.encKeyMap = encKeyMap.toMap()
        rejectedRandomMac.clear()
    }

    @Synchronized fun configure(mode: Int, delayMillis: Long) {
        if (mode == scanMode && reportDelay == delayMillis) return
        scanMode = mode
        reportDelay = delayMillis
        if (!requested) return
        stopScan()
        scheduleRestart(500L)
    }

    @Synchronized fun forget(address: MacAddress) {
        lastSeenMap.remove(address)
        rpasByPublicMac.remove(address)
        caseAddressByPublicMac.remove(address)
        irkMap = irkMap - address
        encKeyMap = encKeyMap - address
        rejectedRandomMac.clear()
    }

    private fun processScanResult(result: ScanResult) {
        val received = result.timestampNanos / 1_000_000L
        if (SystemClock.elapsedRealtime() - received !in 0L..timeoutDuration.inWholeMilliseconds) return
        val macAddress = MacAddress(result.device.address)

        if (rejectedRandomMac.contains(macAddress)) return

        val manufacturerData = result.scanRecord?.getManufacturerSpecificData(0x004C)?: return


        if (handleAppleCaseAdvertisement(macAddress, manufacturerData)) {
            return
        }

        val deviceMac = resolveDeviceMac(macAddress)
        if (deviceMac != null) {
            if (received < (lastSeenMap[deviceMac] ?: 0L)) return
            handleResolvedAppleBudsAdvertisement(deviceMac, manufacturerData, received)
        }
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

    @Suppress("unused", "UnusedVariable")
    private fun handleResolvedAppleBudsAdvertisement(
        publicMac: MacAddress,
        data: ByteArray,
        received: Long
    ) {
        if (data.size < 27 || data[0].toInt() != 7 || data[2].toInt() != 1) return
        val encrypted = data.copyOfRange(data.size - 16, data.size)

        val plaintext = try {
            @SuppressLint("GetInstance")
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(encKeyMap[publicMac], "AES"))
            cipher.doFinal(encrypted)
        } catch (_: Exception) {
            Log.e(TAG, "error decrypting data for device ${publicMac.toRedactedString()}")
            return
        }

        if (plaintext == null) {
            return
        }
        lastSeenMap[publicMac] = received

        val paired = data[2].toInt() == 1
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)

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

        val batteries = buildSet {
            for ((component, index) in listOf(
                BatteryComponent.CASE to 3,
                BatteryComponent.LEFT to leftByteIndex,
                BatteryComponent.RIGHT to rightByteIndex
            )) {
                val raw = plaintext[index].toInt() and 0xFF
                if ((raw and 0x7F) > 100) continue
                val charging = raw and 0x80 != 0
                add(
                    Battery(
                        component = component,
                        level = raw and 0x7F,
                        status = if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                        source = BatterySource.BUDS_ADVERT,
                        timestamp = System.currentTimeMillis()
                    )
                )
            }
        }

        val device = getDevices()[publicMac] as? AppleDevice ?: return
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
                battery = current.battery.mergeReadings(batteries),
                primaryComponent = when {
                    report.leftInCase || report.rightInCase -> current.primaryComponent
                    primaryLeft -> DeviceComponent.LEFT
                    else -> DeviceComponent.RIGHT
                },
                componentState = if (device.connectionState.value == ConnectionState.CONNECTED)
                    current.componentState else components
            )
        }
        if (device.metadata.value.color != color) device.updateMetadata { it.copy(color = color) }
        device.markAvailable()
    }

    private fun handleAppleCaseAdvertisement(caseMac: MacAddress, data: ByteArray): Boolean {
        var offset = 0
        while (offset + 2 <= data.size) {
            val kind = data[offset].toInt() and 0xFF
            val rawLength = data[offset + 1].toInt() and 0xFF
            val length = rawLength and 0x1F
            val payloadStart = offset + 2
            val payloadEnd = payloadStart + length

            if (payloadEnd > data.size) break

            if (kind == 0x07 && length >= 17 && data[payloadStart] == 0x06.toByte()) {
                val encrypted = data.copyOfRange(payloadStart + 1, payloadStart + 17)

                for ((publicMac, key) in encKeyMap.toMap()) {
                    val plaintext = try {
                        @SuppressLint("GetInstance")
                        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                        cipher.doFinal(encrypted)
                    } catch (_: Exception) {
                        continue
                    }

                    if (!isValidCasePlaintext(plaintext)) continue

                    val oldCaseMac = caseAddressByPublicMac[publicMac]?.firstOrNull()
                    if (oldCaseMac != caseMac) {
                        caseAddressByPublicMac[publicMac] = mutableSetOf(caseMac)
                        if (oldCaseMac != null) {
                            caseAddressByPublicMac[publicMac]?.add(oldCaseMac)
                        }
                    }

                    rejectedRandomMac.remove(caseMac)

                    val batteries = buildSet {
                        for ((component, index) in listOf(
                            BatteryComponent.CASE to 3,
                            BatteryComponent.LEFT to 4,
                            BatteryComponent.RIGHT to 5
                        )) {
                            val raw = plaintext[index].toInt() and 0xFF
                            if ((raw and 0x7F) > 100) continue
                            val charging = raw and 0x80 != 0
                            add(
                                Battery(
                                    component,
                                    raw and 0x7F,
                                    if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                                    BatterySource.CASE_ADVERT,
                                    System.currentTimeMillis()
                                )
                            )
                        }
                    }

                    if (batteries.isNotEmpty()) {
                        val device = (getDevices()[publicMac] as? AppleDevice) ?: continue
                        device.updateState { it.copy(battery = it.battery.mergeReadings(batteries)) }
                    }

                    return true
                }
            }
            offset = payloadEnd
        }
        return false
    }

    private fun isValidCasePlaintext(pt: ByteArray): Boolean {
        if (pt.size != 16) return false
        if (pt[1] != 0x20.toByte() || pt[15] != 0.toByte()) return false
        return (3..5).all { index ->
            val battery = pt[index].toInt() and 0xFF
            battery == 0xFF || (battery and 0x7F) <= 100
        }
    }

    @Synchronized fun getCandidateDevicesForProxConnect(): List<Pair<AppleDevice, AccessoryState>> {
        val now = SystemClock.elapsedRealtime()
        return getDevices().values
            .filterIsInstance<AppleDevice>()
            .mapNotNull { device ->
                val lastSeen = lastSeenMap[device.macAddress] ?: return@mapNotNull null
                val accState = device.state.value.state

                val isFresh = (now - lastSeen) <= timeoutDuration.inWholeMilliseconds
                val isNotConnectedLocally = device.connectionState.value != ConnectionState.CONNECTED &&
                    device.connectionState.value != ConnectionState.CONNECTING
                val hasBudInEar = device.state.value.componentState.any { it.status == ComponentStatus.IN_EAR }

                if (isFresh && isNotConnectedLocally && hasBudInEar) {
                    device to accState
                } else {
                    null
                }
            }
    }
}
