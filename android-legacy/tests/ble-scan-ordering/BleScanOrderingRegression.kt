package me.kavishdevar.librepods.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.SystemClock
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import me.kavishdevar.librepods.utils.BluetoothCryptography

private val KEY = "9b7d390aa610103405adc857a33402ec".hexToByteArray()
private const val ADDRESS = "70:81:94:0D:FB:AA"
private const val OWNER = "AA:BB:CC:DD:EE:FF"

private fun rotatingAddress(key: ByteArray = KEY): String {
    val random = byteArrayOf(1, 2, 0x40)
    return (BluetoothCryptography.ah(key, random) + random).reversedArray()
        .joinToString(":") { "%02X".format(it) }
}

private class Fixture(
    enabled: Boolean = true, runtimePreferences: SharedPreferences? = null, bootCount: Int = -1,
    peer: String = OWNER
) : AutoCloseable {
    val scanner = BluetoothLeScanner()
    val adapter = BluetoothAdapter(scanner).apply { isEnabled = enabled }
    val battery = mutableListOf<BLEManager.AirPodsStatus>()
    val changed = mutableListOf<BLEManager.AirPodsStatus>()
    val previousStates = mutableListOf<BLEManager.AirPodsStatus?>()
    val newAddresses = mutableListOf<String>()
    val lids = mutableListOf<Boolean>()
    var lidExpiryCount = 0
    var disappearances = 0
    var encryptionKeyLookups = 0
        private set
    var beforeEncryptionKeyLookup: (() -> Unit)? = null
    val values = mutableMapOf("IRK" to Base64.getEncoder().encodeToString(KEY),
        "IRK_owner" to peer, "mac_address" to peer)
    private val preferences = object : SharedPreferences {
        override fun getString(key: String, default: String?): String? {
            if (key == "ENC_KEY") {
                encryptionKeyLookups++
                beforeEncryptionKeyLookup?.invoke()
            }
            return values[key] ?: default
        }
    }
    private val bluetooth = BluetoothManager(adapter)
    private val application = Context(preferences, bluetooth, runtimePreferences = runtimePreferences, bootCount = bootCount)
    val manager = startManager()

    fun startManager() = BLEManager(Context(preferences, bluetooth, application)).apply {
        setAirPodsStatusListener(object : BLEManager.AirPodsStatusListener {
            override fun onBatteryObserved(device: BLEManager.AirPodsStatus) { battery.add(device) }
            override fun onDeviceStatusChanged(device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?) {
                changed.add(device)
                previousStates.add(previousStatus)
            }
            override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) { newAddresses.add(device.address) }
            override fun onLidStateChanged(lidOpen: Boolean) { lids.add(lidOpen) }
            override fun onLidAdvertisementsExpired() { lidExpiryCount++ }
            override fun onDeviceDisappeared() { disappearances++ }
        })
        startScanning()
    }
    fun single(address: String = ADDRESS, seen: Long, state: Int = 5, percent: Int = 80,
               lidOpen: Boolean = true, lidOpenCounter: Int = 0) {
        scanner.callback!!.onScanResult(1, result(address, seen, state, percent, lidOpen, lidOpenCounter = lidOpenCounter))
    }
    override fun close() { manager.stopScanning() }
}

private fun result(address: String = ADDRESS, seen: Long, state: Int = 5, percent: Int = 80,
    lidOpen: Boolean = true, nanos: Long = seen * 1_000_000, valid: Boolean = true,
    model: Int = 0x3020, color: Int = 0, lidOpenCounter: Int = 0): ScanResult {
    val data = ByteArray(27)
    data[0] = 7; data[1] = if (valid) 25 else 24; data[2] = 1
    data[3] = (model ushr 8).toByte(); data[4] = model.toByte()
    data[5] = 0x20; data[6] = ((percent / 10) * 17).toByte(); data[7] = 8
    data[8] = ((if (lidOpen) 0 else 8) or lidOpenCounter).toByte()
    data[9] = color.toByte(); data[10] = state.toByte()
    return ScanResult(BluetoothDevice(address), ScanRecord(data), nanos)
}

private class OpeningPreferences : SharedPreferences {
    var stored: String? = null
        private set
    var writes = 0
        private set

    override fun getString(key: String, default: String?): String? {
        check(key == "opening")
        return stored ?: default
    }

    override fun edit() = object : SharedPreferences.Editor {
        private var next: String? = null

        override fun putString(key: String, value: String) = apply {
            check(key == "opening")
            next = value
        }

        override fun remove(key: String) = apply { check(key == "opening"); next = null }

        override fun apply() {
            stored = next
            writes++
        }
    }
}

private fun saveColdOpening(preferences: OpeningPreferences, counter: Int = 7) {
    Fixture(runtimePreferences = preferences, bootCount = 3).use { first ->
        SystemClock.now = 1_000
        first.single(seen = 1_000, lidOpenCounter = counter)
        check(first.lids == listOf(true))
    }
}

private fun coldRestartDoesNotReplayAnOpenLid() {
    val preferences = OpeningPreferences()
    SystemClock.now = 900
    saveColdOpening(preferences)
    Fixture(runtimePreferences = preferences, bootCount = 3, peer = OWNER.lowercase()).use { successor ->
        SystemClock.now = 2_000
        successor.single(seen = 900, lidOpen = false, lidOpenCounter = 7)
        successor.single(seen = 2_000, lidOpenCounter = 7)
        check(successor.lids.isEmpty()) { "Cold restart replayed the same open lid: ${successor.lids}" }
        check(successor.manager.getMostRecentStatus()?.lidOpen == true)
        check(preferences.writes == 1) { "Restored opening was written again" }
        SystemClock.now = 3_000
        successor.single(seen = 3_000, lidOpen = false, lidOpenCounter = 7)
        check(preferences.stored == null)
        SystemClock.now = 4_000
        successor.single(seen = 4_000, lidOpenCounter = 0)
        check(successor.lids == listOf(false, true))
    }
}

private fun coldRestartAdmitsADifferentOpenCounter() {
    val preferences = OpeningPreferences()
    SystemClock.now = 900
    saveColdOpening(preferences)
    Fixture(runtimePreferences = preferences, bootCount = 3).use { successor ->
        SystemClock.now = 2_000
        successor.single(seen = 2_000, lidOpenCounter = 0)
        check(successor.lids == listOf(true))
    }
    Fixture(runtimePreferences = preferences, bootCount = 3).use { successor ->
        SystemClock.now = 3_000
        successor.single(seen = 3_000, lidOpenCounter = 0)
        check(successor.lids.isEmpty())
    }
}

private fun coldRestartDoesNotReuseAnotherBootOrPeer() {
    for ((bootCount, peer) in listOf(4 to OWNER, 3 to "11:22:33:44:55:66")) {
        val preferences = OpeningPreferences()
        SystemClock.now = 900
        saveColdOpening(preferences)
        Fixture(runtimePreferences = preferences, bootCount = bootCount, peer = peer).use { successor ->
            SystemClock.now = 2_000
            successor.single(seen = 2_000, lidOpenCounter = 7)
            check(successor.lids == listOf(true))
        }
    }
}

private fun coldRestartHonorsAnExplicitConnectionReset() {
    for (initiallyEnabled in listOf(false, true)) {
        val preferences = OpeningPreferences()
        SystemClock.now = 900
        saveColdOpening(preferences)
        Fixture(enabled = initiallyEnabled, runtimePreferences = preferences, bootCount = 3).use { successor ->
            check(successor.manager.resetLidObservation(OWNER))
            successor.adapter.isEnabled = true
            successor.manager.startScanning()
            check(preferences.stored == null)
            SystemClock.now = 2_000
            successor.single(seen = 2_000, lidOpenCounter = 7)
            check(successor.lids == listOf(true))
        }
    }
}

private fun encryptProximityTail(key: ByteArray, primary: Int, secondary: Int, case: Int): ByteArray {
    val clear = ByteArray(16) { (0xa0 + it).toByte() }
    clear[1] = primary.toByte()
    clear[2] = secondary.toByte()
    clear[3] = case.toByte()
    val cipher = Cipher.getInstance("AES/ECB/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
    return cipher.doFinal(clear)
}

private fun encryptedResult(address: String, seen: Long, tail: ByteArray): ScanResult {
    val header = byteArrayOf(7, 25, 1, 0x36, 0x20, 0x48, 0x74, 0x55, 8, 0x0c, 5)
    return ScanResult(BluetoothDevice(address), ScanRecord(header + tail), seen * 1_000_000)
}

private val coarseProximityStatus = BLEManager.AirPodsStatus(
    address = ADDRESS, ownerAddress = OWNER, lastSeen = 0, paired = true, model = "AirPods 5",
    leftBattery = 70, rightBattery = 40, caseBattery = 50,
    isLeftInEar = true, isRightCharging = true, isCaseCharging = true,
    color = "Yellow", connectionState = "Music",
)

private val exactProximityStatus = coarseProximityStatus.copy(
    leftBattery = 27, rightBattery = 63, caseBattery = 95,
    isLeftCharging = true, isRightCharging = false, isCaseCharging = false,
)

private fun Fixture.expectProximity(tail: ByteArray, expected: BLEManager.AirPodsStatus) {
    val observations = battery.size
    SystemClock.now = expected.lastSeen + 250
    checkNotNull(scanner.callback).onScanResult(1, encryptedResult(expected.address, expected.lastSeen, tail))
    check(battery.size == observations + 1) { "Expected one observation for $expected" }
    check(battery.last() == expected && manager.getMostRecentStatus() == expected) {
        "Expected $expected, got ${battery.last()}"
    }
}

private fun encryptedBatteryFollowsKeyOwnershipAndKeepsIndependentFields() = Fixture().use { f ->
    val key = ByteArray(16) { it.toByte() }
    val tail = encryptProximityTail(key, primary = 63, secondary = 0x80 or 27, case = 95)
    val nextAddress = rotatingAddress()
    f.values["ENC_KEY"] = Base64.getEncoder().encodeToString(key)
    f.values["ENC_KEY_owner"] = OWNER.lowercase()
    f.expectProximity(tail, exactProximityStatus.copy(lastSeen = 1_000))

    f.values["ENC_KEY_owner"] = "AA:BB:CC:DD:EE:01"
    f.expectProximity(tail, coarseProximityStatus.copy(address = nextAddress, lastSeen = 2_000))

    f.values.remove("ENC_KEY_owner")
    f.expectProximity(tail, exactProximityStatus.copy(lastSeen = 3_000))

    f.values.remove("IRK_owner")
    f.values["ENC_KEY_owner"] = "AA:BB:CC:DD:EE:01"
    f.expectProximity(tail, exactProximityStatus.copy(address = nextAddress, ownerAddress = null, lastSeen = 4_000))

    f.values.remove("ENC_KEY")
    f.expectProximity(tail, coarseProximityStatus.copy(ownerAddress = null, lastSeen = 5_000))
}

private fun encryptedScanAuthenticatesBeforeDecryptingAndHandlesKeyRotation() = Fixture().use { f ->
    val key = ByteArray(16) { it.toByte() }
    val tail = encryptProximityTail(key, primary = 63, secondary = 0x80 or 27, case = 95)
    f.values["ENC_KEY"] = Base64.getEncoder().encodeToString(key)
    f.values["ENC_KEY_owner"] = OWNER
    val callback = checkNotNull(f.scanner.callback)
    SystemClock.now = 2_000
    callback.onScanResult(1, encryptedResult("70:81:94:0D:FB:AB", 1_600, tail))
    f.values["IRK_owner"] = "AA:BB:CC:DD:EE:01"
    callback.onScanResult(1, encryptedResult(ADDRESS, 1_500, tail))
    check(f.encryptionKeyLookups == 0 && f.battery.isEmpty()) { "A rejected scan reached the proximity decryptor" }

    f.values["IRK_owner"] = OWNER
    f.expectProximity(tail, exactProximityStatus.copy(lastSeen = 1_000))
    f.values["ENC_KEY"] = "!not-base64!"
    f.expectProximity(tail, coarseProximityStatus.copy(lastSeen = 2_000))

    val nextKey = ByteArray(32) { (it + 0x50).toByte() }
    f.values["ENC_KEY"] = Base64.getEncoder().encodeToString(nextKey)
    val nextTail = encryptProximityTail(nextKey, primary = 0x80 or 101, secondary = 100, case = 0xff)
    // The encrypted record stays at the end when the manufacturer payload has extra bytes.
    f.expectProximity(byteArrayOf(0x5a, 0x27, 0x10) + nextTail, coarseProximityStatus.copy(
        address = rotatingAddress(), lastSeen = 3_000, leftBattery = 100, rightBattery = null, caseBattery = null,
    ))
}

private fun olderSameAddressCannotChangeStatus() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    SystemClock.now = 3_000; f.single(seen = 1_000, state = 0, percent = 20, lidOpen = false)
    val status = checkNotNull(f.manager.getMostRecentStatus())
    check(status.connectionState == "Music" && status.leftBattery == 80 && status.lastSeen == 2_000L) { "Old result replaced current state: $status" }
    check(f.battery.size == 1 && f.changed.isEmpty()) { "Old result reached service listeners" }
    check(f.lids == listOf(true))
}

private fun newestRotatingAddressWinsTheWholeBatch() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000, state = 4, percent = 50, lidOpen = false)
    SystemClock.now = 5_000
    // One address rotation: B is new, while A is already known to the manager.
    f.scanner.callback!!.onBatchScanResults(listOf(
        result(ADDRESS, 3_000, state = 0, percent = 20, lidOpen = false),
        result(nextAddress, 4_000)))
    check(f.battery.map { it.leftBattery } == listOf(50, 80)) { "Older rotating address overwrote battery" }
    check(f.changed.map { it.connectionState } == listOf("Music")) { "The newest state was lost or an older disconnected event was replayed" }
    val status = checkNotNull(f.manager.getMostRecentStatus())
    check(status.address == nextAddress && status.connectionState == "Music" && status.lastSeen == 4_000L)
    check(f.lids == listOf(false, true))
}

private fun reopeningWithinABatchDoesNotReplayAnOpenLid() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000)
    check(f.lids == listOf(true))

    SystemClock.now = 1_400
    // The close is fresh and newer than the initial open, but older than the rotating address's open.
    f.scanner.callback!!.onBatchScanResults(listOf(
        result(ADDRESS, 1_175, lidOpen = false),
        result(nextAddress, 1_325)))
    check(f.lids == listOf(true)) { "The older close in the same batch replayed the open lid: ${f.lids}" }
    val latest = checkNotNull(f.manager.getMostRecentStatus())
    check(latest.lidOpen && latest.address == nextAddress && latest.lastSeen == 1_325L)
    check(f.battery.map { it.lastSeen } == listOf(1_000L, 1_325L))

    SystemClock.now = 1_600; f.single(seen = 1_600, lidOpen = false)
    check(f.lids == listOf(true, false))
    SystemClock.now = 1_800; f.single(address = nextAddress, seen = 1_800)
    check(f.lids == listOf(true, false, true)) { "Separately delivered close and open did not rearm exactly once" }
}

private fun disconnectedTransitionSurvivesAddressRotation() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000, state = 4)
    SystemClock.now = 5_000
    f.scanner.callback!!.onBatchScanResults(listOf(
        result(ADDRESS, 3_000, state = 0), result(nextAddress, 4_000, state = 0)))
    SystemClock.now = 6_000; f.single(address = nextAddress, seen = 6_000, state = 0)
    check(f.changed.map { it.connectionState } == listOf("Disconnected")) {
        "Automatic takeover lost the current disconnected transition or received a duplicate"
    }
    check(f.changed.single().address == nextAddress)
    check(f.previousStates.single()?.connectionState == "Idle")
    check(f.newAddresses == listOf(ADDRESS, nextAddress))
}

private fun firstObservationAndUnchangedRotationDoNotEmitStateChanges() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000, state = 0)
    check(f.changed.isEmpty() && f.newAddresses == listOf(ADDRESS))
    SystemClock.now = 2_000; f.single(address = nextAddress, seen = 2_000, state = 0)
    SystemClock.now = 3_000; f.single(seen = 3_000, state = 0)
    check(f.changed.isEmpty()) { "An unchanged rotation invented a state transition" }
    check(f.newAddresses == listOf(ADDRESS, nextAddress))
}

private fun knownAddressTransitionsUseTheLatestIdentityState() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000, state = 4)
    SystemClock.now = 2_000; f.single(address = nextAddress, seen = 2_000, state = 0)
    // A's cached state is already Idle, but the identity's latest state was Disconnected.
    SystemClock.now = 3_000; f.single(seen = 3_000, state = 4)
    SystemClock.now = 4_000; f.single(seen = 4_000, state = 4)
    check(f.changed.map { it.connectionState } == listOf("Disconnected", "Idle"))
    check(f.previousStates.map { it?.connectionState } == listOf("Idle", "Disconnected"))
    check(f.newAddresses == listOf(ADDRESS, nextAddress))
}

private fun knownAddressDoesNotRepeatAnotherAddressStateChange() = Fixture().use { f ->
    val nextAddress = rotatingAddress()
    SystemClock.now = 1_000; f.single(seen = 1_000, state = 4)
    SystemClock.now = 2_000; f.single(address = nextAddress, seen = 2_000, state = 0)
    // A's old Idle cache must not manufacture a second disconnected transition.
    SystemClock.now = 3_000; f.single(seen = 3_000, state = 0)
    check(f.changed.map { it.connectionState } == listOf("Disconnected"))
    check(f.newAddresses == listOf(ADDRESS, nextAddress))
}

private fun staleFirstObservationCannotCreatePresence() = Fixture().use { f ->
    SystemClock.now = 20_000; f.single(seen = 1_000, state = 0, percent = 20)
    check(f.manager.getMostRecentStatus() == null && f.battery.isEmpty()) { "Expired observation created fresh presence" }
    f.single(seen = 19_000)
    check(f.manager.getMostRecentStatus()?.lastSeen == 19_000L)
}

private fun presenceExpiresFromObservationTime() = Fixture().use { f ->
    SystemClock.now = 7_000; f.single(seen = 2_000)
    check(f.manager.getMostRecentStatus()?.lastSeen == 2_000L) { "Delivery time became observation time" }
    // Accepted batches retain the existing arrival-based grace for lid notifications.
    check(f.lids == listOf(true))
    SystemClock.now = 17_000; check(f.manager.getMostRecentStatus() != null)
    SystemClock.now = 17_001; check(f.manager.getMostRecentStatus() == null)
}

private fun equalTimestampCannotRefreshPresence() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    SystemClock.now = 10_000; f.single(seen = 2_000, state = 0, percent = 20)
    check(f.battery.size == 1 && f.changed.isEmpty()) { "Duplicate timestamp republished state" }
    check(f.manager.getMostRecentStatus()?.lastSeen == 2_000L)
}

private fun futureResultCannotBlockValidResultInSameBatch() = Fixture().use { f ->
    SystemClock.now = 10_000
    f.scanner.callback!!.onBatchScanResults(listOf(
        result(seen = 10_000, nanos = 10_000_000_001, state = 0, percent = 20),
        result(seen = 9_000)))
    check(f.battery.size == 1 && f.battery.single().leftBattery == 80) { "Future result blocked the valid batch member" }
    check(f.manager.getMostRecentStatus()?.lastSeen == 9_000L)
}

private fun invalidOrUnverifiedResultsCannotAdvanceOrdering() = Fixture().use { f ->
    SystemClock.now = 10_000
    f.scanner.callback!!.onBatchScanResults(listOf(
        result(seen = 10_000, valid = false),
        result(address = "70:81:94:0D:FB:AB", seen = 9_500),
        result(seen = 9_000)))
    check(f.battery.size == 1 && f.manager.getMostRecentStatus()?.lastSeen == 9_000L)
}

private fun negativeTimestampCannotPublishOrBlockNextResult() = Fixture().use { f ->
    SystemClock.now = 1_000
    f.scanner.callback!!.onScanResult(1, result(seen = 0, nanos = -1))
    check(f.battery.isEmpty()) { "Negative timestamp published" }
    f.single(seen = 900)
    check(f.manager.getMostRecentStatus()?.lastSeen == 900L)
}

private fun restartPreservesOrderingAndRejectsOldCallback() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    val oldCallback = checkNotNull(f.scanner.callback)
    f.manager.stopScanning()
    f.manager.startScanning()
    SystemClock.now = 4_000
    oldCallback.onScanResult(1, result(seen = 4_000, state = 0, percent = 20))
    f.single(seen = 1_000, state = 0, percent = 20)
    check(f.battery.size == 1) { "Restart allowed an old callback or observation" }
    SystemClock.now = 5_000; f.single(seen = 5_000, percent = 70)
    check(f.battery.size == 2 && f.manager.getMostRecentStatus()?.leftBattery == 70)
}

private fun repeatedStartKeepsOneScanAndOneLidEvent() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    val callback = checkNotNull(f.scanner.callback)
    f.manager.startScanning()
    f.manager.startScanning()
    check(f.scanner.starts == 1 && f.scanner.stops == 0 && f.scanner.callback === callback) {
        "Repeated start replaced the active scanner"
    }
    SystemClock.now = 3_000; f.single(seen = 3_000)
    check(f.lids == listOf(true)) { "Repeated start invented a lid-open transition" }
}

private fun maintenanceOnlyRunsForObservedDevices() = Fixture().use { f ->
    check(Handler.pendingCount == 0)
    SystemClock.now = 2_000
    f.scanner.callback!!.onScanResult(1, result(seen = 2_000, valid = false))
    check(Handler.pendingCount == 0)
    f.single(seen = 2_000)
    SystemClock.now = 3_000; f.single(seen = 3_000)
    check(Handler.pendingCount == 1)
    SystemClock.now = 20_000; Handler.runPending()
    check(Handler.pendingCount == 0 && f.disappearances == 1)
    SystemClock.now = 21_000; f.single(seen = 21_000)
    check(Handler.pendingCount == 1)
    f.manager.stopScanning()
    check(Handler.pendingCount == 0)
}

private fun powerChangesPreserveMusicPresenceAndLidOwnership() = Fixture().use { f ->
    fun settings(mode: Int, delayMs: Long) {
        check(f.scanner.settings?.mode == mode && f.scanner.settings?.delayMs == delayMs)
    }
    settings(ScanSettings.SCAN_MODE_LOW_LATENCY, 500)
    SystemClock.now = 2_000; f.single(seen = 2_000, state = 5)
    val before = checkNotNull(f.manager.getMostRecentStatus())
    val retired = checkNotNull(f.scanner.callback)
    repeat(3) { f.manager.startScanning(lowPower = true) }
    settings(ScanSettings.SCAN_MODE_LOW_POWER, 0)
    check(f.scanner.starts == 2 && f.scanner.stops == 1)
    check(f.manager.getMostRecentStatus() == before && Handler.pendingCount == 1)
    SystemClock.now = 4_000
    retired.onScanResult(1, result(seen = 4_000, state = 0, lidOpen = false))
    retired.onScanFailed(2)
    f.single(seen = 3_000, state = 5)
    check(f.manager.getMostRecentStatus()?.connectionState == "Music")
    f.manager.startScanning(lowPower = false)
    settings(ScanSettings.SCAN_MODE_LOW_LATENCY, 500)
    check(f.scanner.starts == 3 && f.scanner.stops == 2)
    f.single(seen = 4_000, state = 5)
    check(f.lids == listOf(true) && f.newAddresses.size == 1 && f.disappearances == 0)
    check(f.changed.isEmpty() && Handler.pendingCount == 1)
}

private fun disabledStartupCanStartAfterAdapterEnabled() = Fixture(enabled = false).use { f ->
    check(f.scanner.starts == 0 && f.scanner.callback == null)
    f.adapter.isEnabled = true
    f.manager.startScanning()
    check(f.scanner.starts == 1 && f.scanner.callback != null)
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(f.lids == listOf(true)) { "First enabled scan did not emit lid-open" }
}

private fun stoppedScanClearsPresenceWithoutRearmingLid() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    val callback = checkNotNull(f.scanner.callback)
    f.manager.stopScanning()
    check(f.manager.getMostRecentStatus() == null)
    SystemClock.now = 3_000
    callback.onScanResult(1, result(seen = 3_000))
    check(f.battery.size == 1)
    f.manager.startScanning()
    check(f.manager.getMostRecentStatus() == null) { "Restart republished the previous scan's cached status" }
    SystemClock.now = 4_000; f.single(seen = 4_000)
    check(f.lids == listOf(true)) { "Restart invented a second opening without a closed advertisement" }
    check(f.changed.isEmpty()) { "New scan compared against retired status" }

    f.manager.resetLidObservation()
    SystemClock.now = 5_000; f.single(seen = 4_000)
    check(f.lids == listOf(true)) { "Explicit reset also cleared the accepted observation watermark" }
    f.single(seen = 5_000)
    check(f.lids == listOf(true, true)) { "Explicit reset suppressed the next admitted opening" }
}

private fun unavailableScannerDoesNotLatchAnActiveStart() = Fixture(enabled = false).use { f ->
    f.adapter.isEnabled = true
    f.adapter.bluetoothLeScanner = null
    f.manager.startScanning()
    check(f.manager.getMostRecentStatus() == null)
    f.adapter.bluetoothLeScanner = f.scanner
    f.manager.startScanning()
    check(f.scanner.starts == 1 && f.scanner.callback != null) { "Missing scanner blocked the next explicit start" }
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(f.lids == listOf(true))
}

private fun deniedStartDoesNotRegisterScan() = Fixture(enabled = false).use { f ->
    f.adapter.isEnabled = true
    f.manager.startScanning { false }
    check(f.scanner.starts == 0 && f.scanner.callback == null && Handler.pendingCount == 0) {
        "Retired scan request registered work"
    }
}

private fun invalidationDuringStartRetiresRegistration() = Fixture(enabled = false).use { f ->
    var current = true
    f.adapter.isEnabled = true
    f.scanner.onStart = { current = false }
    f.manager.startScanning { current }
    check(f.scanner.starts == 1 && f.scanner.stops == 1 && f.scanner.callback == null && Handler.pendingCount == 0) {
        "In-flight start outlived its owner"
    }
    check(f.manager.getMostRecentStatus() == null)
}

private fun invalidationRejectsCallbacksBeforeQueuedStop() = Fixture(enabled = false).use { f ->
    var current = true
    f.adapter.isEnabled = true
    f.manager.startScanning { current }
    SystemClock.now = 2_000; f.single(seen = 2_000)
    val callback = checkNotNull(f.scanner.callback)
    current = false
    SystemClock.now = 3_000
    callback.onScanResult(1, result(seen = 3_000, lidOpen = false))
    callback.onBatchScanResults(listOf(result(seen = 3_000, state = 0, percent = 20)))
    check(f.battery.size == 1 && f.lids == listOf(true) && f.changed.isEmpty()) {
        "Invalidated scan callback reached listeners before queued stop"
    }
}

private fun restartWhileDecodingRejectsTheRetiredObservation() = Fixture().use { f ->
    val retired = checkNotNull(f.scanner.callback)
    SystemClock.now = 3_000
    f.beforeEncryptionKeyLookup = {
        f.beforeEncryptionKeyLookup = null
        f.manager.stopScanning()
        f.manager.startScanning()
    }
    retired.onScanResult(1, result(seen = 3_000))
    check(f.encryptionKeyLookups == 1 && f.scanner.callback !== retired)
    check(f.battery.isEmpty() && f.lids.isEmpty() && f.manager.getMostRecentStatus() == null) {
        "Retired decode published into the replacement scan"
    }
    f.single(seen = 2_000)
    check(f.battery.single().lastSeen == 2_000L && f.lids == listOf(true)) {
        "Retired decode advanced the replacement scan's observation watermark"
    }
}

private fun synchronousFailureCannotRestartMaintenance() = Fixture(enabled = false).use { f ->
    f.adapter.isEnabled = true
    f.scanner.onStart = { checkNotNull(f.scanner.callback).onScanFailed(2) }
    f.manager.startScanning()
    check(f.scanner.starts == 1 && Handler.pendingCount == 0) {
        "Synchronous scan failure restarted maintenance"
    }
    SystemClock.now = 2_000
    f.scanner.callback?.onScanResult(1, result(seen = 2_000))
    check(f.battery.isEmpty() && f.manager.getMostRecentStatus() == null)
    f.scanner.onStart = null
    f.manager.startScanning()
    check(f.scanner.starts == 2 && Handler.pendingCount == 0)
    f.single(seen = 2_000)
    check(Handler.pendingCount == 1)
    check(f.lids == listOf(true))
}

private fun scanFailureClearsVisiblePresence() = Fixture().use { f ->
    SystemClock.now = 2_000
    f.single(seen = 2_000)
    check(f.manager.getMostRecentStatus() != null)
    checkNotNull(f.scanner.callback).onScanFailed(2)
    check(f.disappearances == 1 && f.manager.getMostRecentStatus() == null) {
        "Scan failure left stale presence visible"
    }
}

private fun thrownStartRetiresPartialRegistration() = Fixture(enabled = false).use { f ->
    f.adapter.isEnabled = true
    f.scanner.onStart = { error("Scanner startup failed after registration") }
    f.manager.startScanning()
    check(f.scanner.starts == 1 && f.scanner.stops == 1 && f.scanner.callback == null && Handler.pendingCount == 0) {
        "Startup exception left a registered scan"
    }
    f.scanner.onStart = null
    f.manager.startScanning()
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(f.lids == listOf(true))
}

private fun failureCallbackDoesNotWaitForBlockedStart() = Fixture(enabled = false).use { f ->
    f.adapter.isEnabled = true
    val binderEntered = CountDownLatch(1)
    val releaseBinder = CountDownLatch(1)
    val callbackFinished = CountDownLatch(1)
    val failure = AtomicReference<Throwable?>()
    f.scanner.onStart = {
        binderEntered.countDown()
        if (!releaseBinder.await(10, TimeUnit.SECONDS)) failure.set(IllegalStateException("Start Binder was not released"))
    }
    val start = thread(name = "blocked-scan-start") { f.manager.startScanning() }
    var callback: Thread? = null
    try {
        check(binderEntered.await(3, TimeUnit.SECONDS)) { "Start did not enter Binder" }
        val registered = checkNotNull(f.scanner.callback)
        callback = thread(name = "main-scan-failure") {
            try { registered.onScanFailed(2) }
            catch (error: Throwable) { failure.set(error) }
            finally { callbackFinished.countDown() }
        }
        check(callbackFinished.await(3, TimeUnit.SECONDS)) { "Failure callback waited for blocked startScan Binder" }
        check(releaseBinder.count == 1L && start.isAlive) { "Start Binder was released before callback returned" }
        check(Handler.pendingCount == 0)
    } finally {
        releaseBinder.countDown()
        start.join(5_000)
        callback?.join(5_000)
    }
    check(!start.isAlive && callback?.isAlive != true)
    failure.get()?.let { throw it }
    check(Handler.pendingCount == 0 && f.manager.getMostRecentStatus() == null) {
        "Failure during blocked startup restarted maintenance"
    }
}

private fun retiredFailureDoesNotWaitForBlockedStop() = Fixture().use { f ->
    val registered = checkNotNull(f.scanner.callback)
    val binderEntered = CountDownLatch(1)
    val releaseBinder = CountDownLatch(1)
    val callbackFinished = CountDownLatch(1)
    val failure = AtomicReference<Throwable?>()
    f.scanner.onStop = {
        binderEntered.countDown()
        if (!releaseBinder.await(10, TimeUnit.SECONDS)) failure.set(IllegalStateException("Stop Binder was not released"))
    }
    val stop = thread(name = "blocked-scan-stop") { f.manager.stopScanning() }
    var callback: Thread? = null
    try {
        check(binderEntered.await(3, TimeUnit.SECONDS)) { "Stop did not enter Binder" }
        callback = thread(name = "main-retired-scan-failure") {
            try { registered.onScanFailed(2) }
            catch (error: Throwable) { failure.set(error) }
            finally { callbackFinished.countDown() }
        }
        check(callbackFinished.await(3, TimeUnit.SECONDS)) { "Retired failure callback waited for blocked stopScan Binder" }
        check(releaseBinder.count == 1L && stop.isAlive) { "Stop Binder was released before callback returned" }
        check(Handler.pendingCount == 0)
    } finally {
        releaseBinder.countDown()
        stop.join(5_000)
        callback?.join(5_000)
    }
    check(!stop.isAlive && callback?.isAlive != true)
    failure.get()?.let { throw it }
}

private fun retiredFailureCannotStopReplacementScan() = Fixture().use { f ->
    val retired = checkNotNull(f.scanner.callback)
    f.manager.stopScanning()
    f.manager.startScanning()
    val replacement = checkNotNull(f.scanner.callback)
    retired.onScanFailed(2)
    check(f.scanner.callback === replacement && Handler.pendingCount == 0) {
        "Retired failure disturbed the idle replacement scan"
    }
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(Handler.pendingCount == 1)
    check(f.lids == listOf(true) && f.manager.getMostRecentStatus() != null) {
        "Retired failure invalidated replacement scan"
    }
}

private fun timeoutCleanupDoesNotRestoreDelayedPresence() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    SystemClock.now = 20_000; Handler.runPending()
    check(f.disappearances == 1 && f.manager.getMostRecentStatus() == null)
    SystemClock.now = 21_000; f.single(seen = 3_000, state = 0, percent = 20)
    check(f.battery.size == 1 && f.manager.getMostRecentStatus() == null) { "Delayed batch revived expired presence" }
    f.single(seen = 20_500)
    check(f.manager.getMostRecentStatus()?.lastSeen == 20_500L)
}

private fun silenceDismissesWithoutRearmingTheLid() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    SystemClock.now = 10_000; Handler.runPending()
    SystemClock.now = 10_500; Handler.runPending()
    SystemClock.now = 11_000; f.single(seen = 11_000)
    check(f.manager.getMostRecentStatus()?.lastSeen == 11_000L)
    SystemClock.now = 14_000; Handler.runPending()
    check(f.lids == listOf(true)) { "Advertised open lid reopened after a silence gap: ${f.lids}" }
    check(f.lidExpiryCount == 1) { "Silence must be reported once, separately from a real close" }

    SystemClock.now = 15_000; f.single(seen = 15_000, lidOpen = false)
    SystemClock.now = 16_000; f.single(seen = 16_000)
    check(f.lids == listOf(true, false, true)) { "Real closed advertisement did not rearm the next opening" }
}

private fun serviceRecreationDoesNotReplayAnOpenLid() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(f.lids == listOf(true))
    f.manager.stopScanning()
    val successor = f.startManager()
    try {
        SystemClock.now = 3_000; f.single(seen = 3_000)
        check(f.lids == listOf(true)) { "A new service replayed the same open lid" }
        check(successor.getMostRecentStatus()?.lastSeen == 3_000L)

        // An out-of-order reset from a superseded service cannot reopen its replacement.
        f.manager.resetLidObservation()
        SystemClock.now = 4_000; f.single(seen = 4_000)
        check(f.lids == listOf(true)) { "An obsolete service reset the new service's lid" }

        SystemClock.now = 5_000; f.single(seen = 5_000, lidOpen = false)
        SystemClock.now = 6_000; f.single(seen = 6_000)
        check(f.lids == listOf(true, false, true)) { "A new authenticated close/open was lost" }

        successor.resetLidObservation()
        SystemClock.now = 7_000; f.single(seen = 7_000)
        check(f.lids == listOf(true, false, true, true)) { "A new real connection could not rearm its lid" }
    } finally { successor.stopScanning() }
}

private fun lateCloseFromAnOverlappingManagerCannotRearmTheSuccessor() = Fixture().use { f ->
    SystemClock.now = 2_000
    f.single(seen = 2_000)
    check(f.lids == listOf(true))

    val oldCallback = checkNotNull(f.scanner.callback)
    val decoding = CountDownLatch(1)
    val resume = CountDownLatch(1)
    f.beforeEncryptionKeyLookup = {
        f.beforeEncryptionKeyLookup = null
        decoding.countDown()
        resume.await()
    }
    SystemClock.now = 3_000
    val lateClose = thread(name = "retired-lid-decode", isDaemon = true) {
        oldCallback.onScanResult(1, result(seen = 3_000, lidOpen = false))
    }
    var replacement: BLEManager? = null
    try {
        check(decoding.await(5, TimeUnit.SECONDS)) { "Old closed advertisement did not reach authenticated decode" }
        replacement = f.startManager()
        val replacementCallback = checkNotNull(f.scanner.callback)
        check(replacementCallback !== oldCallback)

        // Leave the old scanner registered while the replacement claims the application lease.
        resume.countDown()
        lateClose.join(5_000)
        check(!lateClose.isAlive) { "Old closed advertisement did not finish decoding" }
        check(f.lids == listOf(true)) { "Superseded scanner published a closed lid: ${f.lids}" }

        f.manager.close()
        check(f.scanner.callback === replacementCallback) { "Late cleanup stopped the replacement scanner" }
        SystemClock.now = 4_000
        f.single(seen = 4_000)
        check(replacement.getMostRecentStatus()?.lastSeen == 4_000L)
        check(f.lids == listOf(true)) { "Retired close rearmed the replacement's unchanged open lid" }

        SystemClock.now = 5_000
        f.single(seen = 5_000, lidOpen = false)
        SystemClock.now = 6_000
        f.single(seen = 6_000)
        check(f.lids == listOf(true, false, true)) { "Genuine close/open was lost after service replacement" }
    } finally {
        resume.countDown()
        lateClose.join(5_000)
        replacement?.close()
    }
}

private fun recreationRetainsOnlyThePopupWatermark() = Fixture().use { f ->
    SystemClock.now = 5_000; f.single(seen = 5_000)
    f.manager.stopScanning()
    val successor = f.startManager()
    try {
        SystemClock.now = 6_000; f.single(seen = 5_000, lidOpen = false)
        check(f.lids == listOf(true)) { "Stale close rearmed the lid after service recreation" }
        check(successor.getMostRecentStatus()?.lidOpen == false && f.battery.size == 2) {
            "A retained popup watermark altered startup scan/status admission"
        }
        f.single(seen = 6_000)
        check(f.lids == listOf(true)) { "Replay during recreation reopened the lid" }
    } finally { successor.stopScanning() }
}

private fun recreationRetainsTheClassicDisconnectBoundary() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    check(f.manager.resetLidObservation(OWNER))
    SystemClock.now = 3_000; f.single(seen = 3_000)
    check(f.lids == listOf(true, true))
    f.manager.stopScanning()

    val successor = f.startManager()
    try {
        check(!successor.resetLidObservation(OWNER)) { "Service replacement accepted a duplicate Classic disconnect" }
        f.manager.classicConnected(OWNER)
        check(!successor.resetLidObservation(OWNER)) { "A retired service recorded Classic connection evidence" }
        SystemClock.now = 4_000; f.single(seen = 4_000)
        check(f.lids == listOf(true, true))

        successor.classicConnected(OWNER)
        check(successor.resetLidObservation(OWNER))
        SystemClock.now = 5_000; f.single(seen = 5_000)
        check(f.lids == listOf(true, true, true))
        check(!successor.resetLidObservation(OWNER))
    } finally { successor.close() }
}

private fun replacementServiceDoesNotShareLidEvidenceWithAnotherIdentity() = Fixture().use { f ->
    SystemClock.now = 5_000; f.single(seen = 5_000)
    f.manager.stopScanning()
    val nextKey = ByteArray(16)
    f.values["IRK"] = Base64.getEncoder().encodeToString(nextKey)
    f.values["IRK_owner"] = "AA:BB:CC:DD:EE:01"
    f.values["mac_address"] = "AA:BB:CC:DD:EE:01"
    val successor = f.startManager()
    try {
        SystemClock.now = 6_000; f.single(address = rotatingAddress(nextKey), seen = 4_000)
        check(f.lids == listOf(true, true)) { "Previous selected identity suppressed a different device" }
    } finally { successor.stopScanning() }
}

private fun changingIrkResetsOrderingForTheNewIdentity() = Fixture().use { f ->
    SystemClock.now = 10_000; f.single(seen = 10_000)
    val nextKey = ByteArray(16)
    f.values["IRK"] = Base64.getEncoder().encodeToString(nextKey)
    f.values["IRK_owner"] = "AA:BB:CC:DD:EE:01"
    f.values["mac_address"] = "AA:BB:CC:DD:EE:01"
    SystemClock.now = 11_000; f.single(address = rotatingAddress(nextKey), seen = 9_000, percent = 70)
    val status = checkNotNull(f.manager.getMostRecentStatus())
    check(status.ownerAddress == "AA:BB:CC:DD:EE:01" && status.leftBattery == 70 && status.lastSeen == 9_000L)
    check(f.lids == listOf(true, true)) { "New identity kept the previous identity's lid state" }
}

private fun newerUnchangedStateRefreshesOnlyObservationTime() = Fixture().use { f ->
    SystemClock.now = 2_000; f.single(seen = 2_000)
    SystemClock.now = 5_000; f.single(seen = 3_000)
    check(f.manager.getMostRecentStatus()?.lastSeen == 3_000L)
    check(f.battery.size == 2 && f.changed.isEmpty() && f.lids == listOf(true))
}

private fun newestNanosecondWinsAcrossAddressesInTheSameMillisecond() {
    val nextAddress = rotatingAddress()
    // Exercise both insertion orders; map traversal order is not observation order.
    for ((older, newer) in listOf(ADDRESS to nextAddress, nextAddress to ADDRESS)) Fixture().use { f ->
        SystemClock.now = 2_001
        f.scanner.callback!!.onScanResult(1, result(address = older, seen = 2_000,
            nanos = 2_000_000_001, state = 0, percent = 20))
        f.scanner.callback!!.onScanResult(1, result(address = newer, seen = 2_000,
            nanos = 2_000_000_002, state = 5, percent = 80))
        val status = checkNotNull(f.manager.getMostRecentStatus())
        check(status.address == newer && status.connectionState == "Music" && status.leftBattery == 80) {
            "Millisecond tie selected old address ${status.address} instead of $newer"
        }
    }
}

private fun scanMetadataKeepsKnownAndUnknownLabels() = Fixture().use { f ->
    val callback = checkNotNull(f.scanner.callback)
    SystemClock.now = 1_000
    callback.onScanResult(1, result(seen = 1_000, model = 0x3620, color = 0x0c, state = 0xff))
    val known = checkNotNull(f.manager.getMostRecentStatus())
    check(known.model == "AirPods 5" && known.color == "Yellow" && known.connectionState == "Unknown")
    SystemClock.now = 2_000
    callback.onScanResult(1, result(seen = 2_000, model = 0xff20, color = 0x80, state = 0x80))
    val unknown = checkNotNull(f.manager.getMostRecentStatus())
    check(unknown.model == "Unknown (65312)" && unknown.color == "Unknown" && unknown.connectionState == "Unknown (-128)")
    check(f.changed.single() == unknown)
}

private fun obsoleteObservationsSkipEncryptionKeyLookup() = Fixture().use { f ->
    SystemClock.now = 20_000
    f.single(seen = 1_000)
    check(f.encryptionKeyLookups == 0 && f.battery.isEmpty())
    f.single(seen = 19_000)
    f.single(seen = 18_999, address = rotatingAddress())
    f.single(seen = 19_000)
    check(f.encryptionKeyLookups == 1 && f.battery.single().lastSeen == 19_000L)
}

private fun finalAdmissionUsesTimeAfterDecoding() = Fixture().use { f ->
    SystemClock.now = 1_000
    f.beforeEncryptionKeyLookup = { SystemClock.now = 1_001 }
    f.single(seen = 1_001)
    check(f.battery.single().lastSeen == 1_001L)

    SystemClock.now = 2_000
    f.beforeEncryptionKeyLookup = { SystemClock.now = 17_001 }
    f.single(seen = 2_000)
    check(f.encryptionKeyLookups == 2 && f.battery.single().lastSeen == 1_001L)
    f.beforeEncryptionKeyLookup = null
    f.single(seen = 17_000)
    check(f.battery.last().lastSeen == 17_000L)
}

fun main() {
    check(BluetoothCryptography.verifyRPA(ADDRESS, KEY) && BluetoothCryptography.verifyRPA(rotatingAddress(), KEY))
    val cases = listOf(
        "older same-address result cannot replace state" to ::olderSameAddressCannotChangeStatus,
        "newest rotating address wins the whole batch" to ::newestRotatingAddressWinsTheWholeBatch,
        "reopening within a batch does not replay an open lid" to ::reopeningWithinABatchDoesNotReplayAnOpenLid,
        "disconnected transition survives address rotation" to ::disconnectedTransitionSurvivesAddressRotation,
        "first observation and unchanged rotation do not emit state changes" to ::firstObservationAndUnchangedRotationDoNotEmitStateChanges,
        "known address transitions use the latest identity state" to ::knownAddressTransitionsUseTheLatestIdentityState,
        "known address does not repeat another address state change" to ::knownAddressDoesNotRepeatAnotherAddressStateChange,
        "stale first observation cannot create presence" to ::staleFirstObservationCannotCreatePresence,
        "presence expires from observation time" to ::presenceExpiresFromObservationTime,
        "equal timestamp cannot refresh presence" to ::equalTimestampCannotRefreshPresence,
        "future result does not block valid same-address batch member" to ::futureResultCannotBlockValidResultInSameBatch,
        "invalid or unverified results do not advance ordering" to ::invalidOrUnverifiedResultsCannotAdvanceOrdering,
        "negative timestamp cannot publish" to ::negativeTimestampCannotPublishOrBlockNextResult,
        "restart preserves ordering and rejects old callback" to ::restartPreservesOrderingAndRejectsOldCallback,
        "repeated start keeps one scan and one lid event" to ::repeatedStartKeepsOneScanAndOneLidEvent,
        "disabled startup starts after adapter enabled" to ::disabledStartupCanStartAfterAdapterEnabled,
        "stopped scan clears presence without rearming lid" to ::stoppedScanClearsPresenceWithoutRearmingLid,
        "idle scanner does not schedule recurring maintenance" to ::maintenanceOnlyRunsForObservedDevices,
        "screen power transitions retain music presence and the current lid event" to ::powerChangesPreserveMusicPresenceAndLidOwnership,
        "unavailable scanner does not latch active start" to ::unavailableScannerDoesNotLatchAnActiveStart,
        "denied start does not register scan" to ::deniedStartDoesNotRegisterScan,
        "invalidation during start retires registration" to ::invalidationDuringStartRetiresRegistration,
        "invalidation rejects callbacks before queued stop" to ::invalidationRejectsCallbacksBeforeQueuedStop,
        "restart while decoding rejects the retired observation" to ::restartWhileDecodingRejectsTheRetiredObservation,
        "synchronous failure cannot restart maintenance" to ::synchronousFailureCannotRestartMaintenance,
        "scan failure clears visible presence" to ::scanFailureClearsVisiblePresence,
        "thrown start retires partial registration" to ::thrownStartRetiresPartialRegistration,
        "failure callback does not wait for blocked start" to ::failureCallbackDoesNotWaitForBlockedStart,
        "retired failure does not wait for blocked stop" to ::retiredFailureDoesNotWaitForBlockedStop,
        "retired failure cannot stop replacement scan" to ::retiredFailureCannotStopReplacementScan,
        "timeout cleanup does not revive delayed presence" to ::timeoutCleanupDoesNotRestoreDelayedPresence,
        "silence dismisses without rearming lid" to ::silenceDismissesWithoutRearmingTheLid,
        "service recreation does not replay an open lid" to ::serviceRecreationDoesNotReplayAnOpenLid,
        "cold restart suppresses the same opening" to ::coldRestartDoesNotReplayAnOpenLid,
        "cold restart admits a different opening counter" to ::coldRestartAdmitsADifferentOpenCounter,
        "cold restart discards history for another boot or peer" to ::coldRestartDoesNotReuseAnotherBootOrPeer,
        "cold restart honors an explicit Classic reset" to ::coldRestartHonorsAnExplicitConnectionReset,
        "overlapping retired scan cannot rearm the replacement lid" to ::lateCloseFromAnOverlappingManagerCannotRearmTheSuccessor,
        "recreation retains only the popup watermark" to ::recreationRetainsOnlyThePopupWatermark,
        "recreation retains the classic disconnect boundary" to ::recreationRetainsTheClassicDisconnectBoundary,
        "replacement service does not share lid evidence with another identity" to ::replacementServiceDoesNotShareLidEvidenceWithAnotherIdentity,
        "new IRK resets ordering" to ::changingIrkResetsOrderingForTheNewIdentity,
        "unchanged newer state refreshes observation time" to ::newerUnchangedStateRefreshesOnlyObservationTime,
        "newest nanosecond wins across addresses in one millisecond" to ::newestNanosecondWinsAcrossAddressesInTheSameMillisecond,
        "scan metadata retains known and unknown labels" to ::scanMetadataKeepsKnownAndUnknownLabels,
        "encrypted battery follows key ownership and keeps independent scan fields" to ::encryptedBatteryFollowsKeyOwnershipAndKeepsIndependentFields,
        "encrypted scan authenticates before decrypting and handles key rotation" to ::encryptedScanAuthenticatesBeforeDecryptingAndHandlesKeyRotation,
        "obsolete observations skip encryption key lookup" to ::obsoleteObservationsSkipEncryptionKeyLookup,
        "final admission uses time after decoding" to ::finalAdmissionUsesTimeAfterDecoding
    )
    var failures = 0
    for ((name, test) in cases) {
        try { test(); println("PASS: $name") }
        catch (failure: Throwable) { failures++; println("FAIL: $name: ${failure.message}"); failure.printStackTrace(System.out) }
    }
    println("BLE scan ordering regression: ${cases.size - failures}/${cases.size} passed")
    check(failures == 0) { "$failures BLE scan ordering regression(s) failed" }
}
