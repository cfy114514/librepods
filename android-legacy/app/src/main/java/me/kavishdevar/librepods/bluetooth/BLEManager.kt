/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap

/**
 * Manager for Bluetooth Low Energy scanning operations specifically for AirPods
 */
class BLEManager(private val context: Context) : Closeable {

    data class AirPodsStatus(
        val address: String,
        val ownerAddress: String? = null,
        val lastSeen: Long = SystemClock.elapsedRealtime(),
        val paired: Boolean = false,
        val model: String = "Unknown",
        val leftBattery: Int? = null,
        val rightBattery: Int? = null,
        val caseBattery: Int? = null,
        val isLeftInEar: Boolean = false,
        val isRightInEar: Boolean = false,
        val isLeftCharging: Boolean = false,
        val isRightCharging: Boolean = false,
        val isCaseCharging: Boolean = false,
        val lidOpen: Boolean = false,
        val color: String = "Unknown",
        val connectionState: String = "Unknown"
    ) {
        internal fun hasSameBatteryAs(other: AirPodsStatus): Boolean =
            ownerAddress == other.ownerAddress && hasSameLevelsAs(other)

        internal fun hasSameLevelsAs(other: AirPodsStatus): Boolean =
            leftBattery == other.leftBattery && rightBattery == other.rightBattery && caseBattery == other.caseBattery &&
                isLeftCharging == other.isLeftCharging && isRightCharging == other.isRightCharging &&
                isCaseCharging == other.isCaseCharging

        /** Transport addresses and observation times can change without a device state transition. */
        internal fun hasSameIdentityStateAs(other: AirPodsStatus): Boolean =
            hasSameBatteryAs(other) && paired == other.paired && model == other.model &&
                isLeftInEar == other.isLeftInEar && isRightInEar == other.isRightInEar &&
                lidOpen == other.lidOpen && color == other.color && connectionState == other.connectionState
    }

    fun getMostRecentStatus(): AirPodsStatus? {
        if (mScanCallback == null) return null
        if (statusIrk != sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.IRK.name, null)) return null
        val selected = sharedPreferences.getString("mac_address", "") ?: ""
        return deviceStatusMap[mostRecentAddress ?: return null]?.takeIf {
            SystemClock.elapsedRealtime() - it.lastSeen <= STALE_DEVICE_TIMEOUT_MS &&
                (it.ownerAddress == null || it.ownerAddress.equals(selected, ignoreCase = true))
        }
    }

    interface AirPodsStatusListener {
        fun onBatteryObserved(device: AirPodsStatus) {}
        fun onDeviceStatusChanged(device: AirPodsStatus, previousStatus: AirPodsStatus?)
        fun onBroadcastFromNewAddress(device: AirPodsStatus)
        fun onLidStateChanged(lidOpen: Boolean)
        fun onLidAdvertisementsExpired() {}
        fun onDeviceDisappeared()
    }

    // Scan operations serialize on this manager; callbacks use only this short
    // state lock, which is never held across Bluetooth framework calls.
    private val scanStateLock = Any()
    private var mBluetoothLeScanner: BluetoothLeScanner? = null
    private var lowPowerScan = false
    @Volatile private var mScanCallback: ScanCallback? = null
    @Volatile private var airPodsStatusListener: AirPodsStatusListener? = null
    private val deviceStatusMap = ConcurrentHashMap<String, AirPodsStatus>()
    @Volatile private var mostRecentAddress: String? = null
    @Volatile private var statusIrk: String? = null
    private val sharedPreferences: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val rpaVerifier = CachedRpaVerifier(onInvalidKey = { Log.e(TAG, "Invalid IRK", it) })
    private val proximityDecryptor = CachedProximityDecryptor(onError = {
        Log.e(TAG, "Unable to decrypt proximity data", it)
    })
    private val lidState = BleLidState()
    private val popupLidHistory = ProcessBleLidHistory.claim(context.applicationContext)
    private val observationOrder = BleObservationOrder(STALE_DEVICE_TIMEOUT_MS)
    private val advertisementDeduplicator = BleAdvertisementDeduplicator()

    val colorNames = mapOf(
        0x00 to "White", 0x01 to "Black", 0x02 to "Red", 0x03 to "Blue",
        0x04 to "Pink", 0x05 to "Gray", 0x06 to "Silver", 0x07 to "Gold",
        0x08 to "Rose Gold", 0x09 to "Space Gray", 0x0A to "Dark Blue",
        0x0B to "Light Blue", 0x0C to "Yellow"
    )

    val connStates = mapOf(
        0x00 to "Disconnected", 0x04 to "Idle", 0x05 to "Music",
        0x06 to "Call", 0x07 to "Ringing", 0x09 to "Hanging Up", 0xFF to "Unknown"
    )

    private val cleanupHandler = Handler(Looper.getMainLooper())
    private val cleanupTask = BleMaintenanceTask(
        schedule = { cleanupHandler.postDelayed(it, CLEANUP_INTERVAL_MS) },
        cancel = { cleanupHandler.removeCallbacks(it) },
        maintain = ::maintainPresence
    )

    private fun maintainPresence() {
        cleanupStaleDevices()
        checkLidStateTimeout()
        if (deviceStatusMap.isEmpty()) cleanupTask.stop()
    }

    fun setAirPodsStatusListener(listener: AirPodsStatusListener) {
        airPodsStatusListener = listener
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun startScanning(lowPower: Boolean = false, canStart: () -> Boolean = { true }) {
        if (!canStart() || (mScanCallback != null && lowPowerScan == lowPower)) return
        try {
            Log.d(TAG, "Starting BLE scanner")

            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val btAdapter = btManager.adapter

            if (btAdapter == null) {
                Log.d(TAG, "No Bluetooth adapter available")
                return
            }

            if (!btAdapter.isEnabled) {
                Log.d(TAG, "Bluetooth is disabled")
                return
            }

            val scanner = btAdapter.bluetoothLeScanner ?: return

            val scanSettings = ScanSettings.Builder()
                .setScanMode(if (lowPower) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                // An idle batched scan still schedules Bluetooth refresh alarms while asleep.
                .setReportDelay(if (lowPower) 0L else 500L)
                .build()

            val manufacturerData = ByteArray(27)
            val manufacturerDataMask = ByteArray(27)

            manufacturerData[0] = 7
            manufacturerData[1] = 25

            manufacturerDataMask[0] = -1
            manufacturerDataMask[1] = -1

            val scanFilter = ScanFilter.Builder()
                .setManufacturerData(76, manufacturerData, manufacturerDataMask)
                .build()

            val callback = object : ScanCallback() {
                private fun isCurrent() = mScanCallback === this && canStart()

                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (!isCurrent()) return
                    processScanResult(result, ::isCurrent)
                }

                override fun onBatchScanResults(results: List<ScanResult>) {
                    if (!isCurrent()) return
                    advertisementDeduplicator.inBatch {
                        // Keep the newest state for each address in this batch.
                        for (result in results.sortedByDescending { it.timestampNanos }) {
                            if (!isCurrent()) break
                            processScanResult(result, ::isCurrent)
                        }
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    val disappeared = synchronized(scanStateLock) {
                        if (!isCurrent()) return
                        val hadDevices = deviceStatusMap.isNotEmpty()
                        mScanCallback = null
                        mBluetoothLeScanner = null
                        cleanupTask.stop()
                        clearVisibleStatus()
                        synchronized(lidState) { lidState.pause() }
                        hadDevices
                    }
                    Log.e(TAG, "BLE scan failed with error code: $errorCode")
                    if (disappeared) airPodsStatusListener?.onDeviceDisappeared()
                }
            }

            // The service starts scans on IO. Load the last opening before a callback can arrive.
            popupLidHistory.prepare { PopupLidCheckpoint.open(context.applicationContext) }
            // Retire the old callback without creating a disconnect, new address or lid event.
            if (mScanCallback != null) retireScanner(keepPresence = true)
            if (!canStart()) {
                stopScanning()
                return
            }
            synchronized(scanStateLock) {
                lowPowerScan = lowPower
                mBluetoothLeScanner = scanner
                mScanCallback = callback
            }
            scanner.startScan(listOf(scanFilter), scanSettings, callback)
            // Shutdown can invalidate an in-flight Binder call. A synchronous
            // failure callback also retires this registration before start returns.
            if (!canStart() || mScanCallback !== callback) {
                stopScanning()
                return
            }
            Log.d(TAG, "BLE scanner started successfully")
        } catch (t: Throwable) {
            stopScanning()
            Log.e(TAG, "Error starting BLE scanner", t)
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    fun stopScanning() = retireScanner(keepPresence = false)

    @SuppressLint("MissingPermission")
    private fun retireScanner(keepPresence: Boolean) {
        val (scanner, callback) = synchronized(scanStateLock) {
            val retired = mBluetoothLeScanner to mScanCallback
            // Invalidate even if stopScan fails after permission/adapter changes.
            mScanCallback = null
            mBluetoothLeScanner = null
            if (!keepPresence) {
                cleanupTask.stop()
                clearVisibleStatus()
                // Preserve the authenticated lid state and ordering watermark for this identity.
                synchronized(lidState) { lidState.pause() }
            }
            retired
        }
        try {
            if (scanner != null && callback != null) {
                Log.d(TAG, "Stopping BLE scanner")
                scanner.stopScan(callback)
            }

        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping BLE scanner", t)
        }
    }

    override fun close() {
        popupLidHistory.close()
        stopScanning()
    }

    // Caller holds scanStateLock. The ordering watermark has its own reset policy.
    private fun clearVisibleStatus() {
        deviceStatusMap.clear()
        mostRecentAddress = null
    }

    internal fun resetLidObservation(disconnectedPeer: String? = null): Boolean = synchronized(scanStateLock) {
        if (!popupLidHistory.reset(disconnectedPeer)) return@synchronized false
        synchronized(lidState) { lidState.reset() }
        true
    }

    internal fun classicConnected(peer: String) = popupLidHistory.classicConnected(peer)

    private fun processScanResult(result: ScanResult, isCurrent: () -> Boolean) {
        try {
            val scanRecord = result.scanRecord ?: return
            val address = result.device.address

            if (advertisementDeduplicator.wasProcessed(address)) {
                return
            }

            val manufacturerData = scanRecord.getManufacturerSpecificData(76) ?: return
            if (!AirPodsProximityModels.isValid(manufacturerData)) return
            val observedAt = result.timestampNanos

            val irkBase64 = sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.IRK.name, null)
            val irkOwner = sharedPreferences.getString("IRK_owner", null)
            if (irkOwner != null && !irkOwner.equals(sharedPreferences.getString("mac_address", ""), ignoreCase = true)) return
            synchronized(scanStateLock) {
                if (!isCurrent() || irkBase64 != sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.IRK.name, null)) return
                if (statusIrk != irkBase64) {
                    clearVisibleStatus()
                    synchronized(lidState) { lidState.reset() }
                    observationOrder.reset()
                    statusIrk = irkBase64
                }
                if (observationOrder.isObsolete(observedAt, SystemClock.elapsedRealtimeNanos())) return
            }
            if (!rpaVerifier.verify(address, irkBase64)) return

            val storedEncryptionKey = sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.ENC_KEY.name, null)
            val encryptionOwner = sharedPreferences.getString("ENC_KEY_owner", null)
            val encryptionKey = if (irkOwner != null && encryptionOwner != null && !irkOwner.equals(encryptionOwner, ignoreCase = true))
                null else storedEncryptionKey
            val decryptedData = proximityDecryptor.decryptLastBlock(manufacturerData, encryptionKey)
            val fields = NativeBleStatus.decode(manufacturerData, decryptedData)
            val parsedStatus = parseProximityMessage(address, fields, irkOwner, observedAt / 1_000_000)
            val previousStatus: AirPodsStatus?
            val previousIdentityStatus: AirPodsStatus?
            val lidChanged: Boolean
            synchronized(scanStateLock) {
                // Decoding may finish after an OFF/ON cycle. Only the active scan can publish.
                if (!isCurrent() || statusIrk != irkBase64 ||
                    irkBase64 != sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.IRK.name, null) ||
                    irkOwner != sharedPreferences.getString("IRK_owner", null)) return
                val selectedPeer = if (irkOwner != null) sharedPreferences.getString("mac_address", "") else null
                if (irkOwner != null && !irkOwner.equals(selectedPeer, ignoreCase = true)) return
                // Admit once across the selected identity, even when its address rotates.
                if (!observationOrder.accept(observedAt, SystemClock.elapsedRealtimeNanos())) return

                advertisementDeduplicator.markProcessed(address)
                previousStatus = deviceStatusMap[address]
                previousIdentityStatus = mostRecentAddress?.let { deviceStatusMap[it] }
                deviceStatusMap[address] = parsedStatus
                mostRecentAddress = address
                cleanupTask.ensureStarted()
                // Persist only popup evidence across service owners, not scan/status admission.
                val popupPeer = selectedPeer ?: sharedPreferences.getString("mac_address", "").orEmpty()
                val transition = popupLidHistory.observe(
                    popupPeer.trim(), irkBase64, observedAt, fields.lidOpen, fields.lidOpenCounter
                )
                synchronized(lidState) {
                    // Retain the lid's grace period after an accepted delivery.
                    lidChanged = transition != null &&
                        lidState.observe(parsedStatus.lidOpen, SystemClock.elapsedRealtime(), transition)
                }
            }

            if (!isCurrent()) return
            airPodsStatusListener?.let { listener ->
                listener.onBatteryObserved(parsedStatus)
                if (previousStatus == null) {
                    listener.onBroadcastFromNewAddress(parsedStatus)
                    Log.d(TAG, "New AirPods device detected: $address")
                }
                // Admission is ordered across the selected identity, so transitions
                // must follow that same identity even when its address rotates.
                if (previousIdentityStatus != null && !parsedStatus.hasSameIdentityStateAs(previousIdentityStatus)) {
                    listener.onDeviceStatusChanged(parsedStatus, previousIdentityStatus)
                }

                if (lidChanged && isCurrent()) {
                    listener.onLidStateChanged(parsedStatus.lidOpen)
                    Log.d(TAG, "Lid state ${if (parsedStatus.lidOpen) "opened" else "closed"}")
                }

                if (previousStatus != null) {
                    if (parsedStatus.isLeftInEar != previousStatus.isLeftInEar ||
                        parsedStatus.isRightInEar != previousStatus.isRightInEar) {
                        Log.d(TAG, "Ear state changed - Left: ${parsedStatus.isLeftInEar}, Right: ${parsedStatus.isRightInEar}")
                    }

                    if (!parsedStatus.hasSameLevelsAs(previousStatus)) {
                        Log.d(TAG, "Battery changed - Left: ${parsedStatus.leftBattery}, Right: ${parsedStatus.rightBattery}, Case: ${parsedStatus.caseBattery}")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error processing scan result", t)
        }
    }

    private fun cleanupStaleDevices() {
        val now = SystemClock.elapsedRealtime()
        val staleCutoff = now - STALE_DEVICE_TIMEOUT_MS
        val hadDevices = deviceStatusMap.isNotEmpty()

        val staleDevices = deviceStatusMap.filter { it.value.lastSeen < staleCutoff }

        for (device in staleDevices) {
            if (!deviceStatusMap.remove(device.key, device.value)) continue
            Log.d(TAG, "Removed stale device from tracking: ${device.key}")
        }

        if (hadDevices && deviceStatusMap.isEmpty()) {
            airPodsStatusListener?.onDeviceDisappeared()
        }
    }

    private fun checkLidStateTimeout() {
        val currentTime = SystemClock.elapsedRealtime()
        val expired = synchronized(lidState) {
            lidState.expireIfTimedOut(currentTime, LID_CLOSE_TIMEOUT_MS)
        }
        if (expired) {
            Log.d(TAG, "Open-lid advertisements expired after ${LID_CLOSE_TIMEOUT_MS}ms")
            airPodsStatusListener?.onLidAdvertisementsExpired()
        }
    }

    private fun parseProximityMessage(
        address: String, fields: BleStatusFields, owner: String?, lastSeen: Long
    ): AirPodsStatus {
        val connection = fields.connectionCode.toInt()
        return AirPodsStatus(
            address = address, ownerAddress = owner, lastSeen = lastSeen,
            paired = fields.paired, model = AirPodsProximityModels.getModelName(fields.modelId),
            leftBattery = fields.left.level, rightBattery = fields.right.level, caseBattery = fields.case.level,
            isLeftCharging = fields.left.charging, isRightCharging = fields.right.charging, isCaseCharging = fields.case.charging,
            isLeftInEar = fields.leftInEar, isRightInEar = fields.rightInEar, lidOpen = fields.lidOpen,
            color = colorNames[fields.colorCode.toInt()] ?: "Unknown",
            connectionState = connStates[connection and 0xFF] ?: "Unknown ($connection)"
        )
    }

    companion object {
        private const val TAG = "AirPodsBLE"
        private const val CLEANUP_INTERVAL_MS = 10000L
        private const val STALE_DEVICE_TIMEOUT_MS = 15000L
        private const val LID_CLOSE_TIMEOUT_MS = 2500L
    }
}
