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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.services

//import me.kavishdevar.librepods.utils.CrossDevice
//import me.kavishdevar.librepods.utils.CrossDevicePackets
import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.MainActivity
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.AirPodsInformation
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.StemPressBudType
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.StemPressType
import me.kavishdevar.librepods.bluetooth.EarDetectionReading
import me.kavishdevar.librepods.bluetooth.NativeAacp
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.bluetooth.ATTManagerv2
import me.kavishdevar.librepods.bluetooth.BLEManager
import me.kavishdevar.librepods.bluetooth.BluetoothConnectionManager
import me.kavishdevar.librepods.bluetooth.HeadTrackingMotion
import me.kavishdevar.librepods.bluetooth.createBluetoothSocket
import me.kavishdevar.librepods.data.AirPodsInstance
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.data.BatteryHistoryStore
import me.kavishdevar.librepods.data.BatterySessionRepository
import me.kavishdevar.librepods.data.BatterySessionStore
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthProfileState
import me.kavishdevar.librepods.data.recordBatterySessionPacket
import me.kavishdevar.librepods.data.canRecordBleBattery
import me.kavishdevar.librepods.data.isAvailableReading
import me.kavishdevar.librepods.data.systemHeadsetBatteryLevel
import me.kavishdevar.librepods.data.appleHeadsetBatteryIndicator
import me.kavishdevar.librepods.data.Capability
import me.kavishdevar.librepods.data.CustomEq
import me.kavishdevar.librepods.data.StemAction
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.StemShortcutPress
import me.kavishdevar.librepods.data.StemShortcutEventGuard
import me.kavishdevar.librepods.data.readStemShortcutBinding
import me.kavishdevar.librepods.data.stemString
import me.kavishdevar.librepods.shortcuts.StemShortcutDispatcher
import me.kavishdevar.librepods.data.XposedRemotePrefProvider
import me.kavishdevar.librepods.data.AirPodsBase
import me.kavishdevar.librepods.presentation.overlays.IslandType
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.presentation.overlays.PopupWindow
import me.kavishdevar.librepods.presentation.widgets.WidgetPublications
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.presentation.widgets.PhoneBatteryUpdateGate
import me.kavishdevar.librepods.utils.GestureDetector
import me.kavishdevar.librepods.utils.CameraRemoteCommand
import me.kavishdevar.librepods.utils.HeadTracking
import me.kavishdevar.librepods.utils.ConflatedCallbackSession
import me.kavishdevar.librepods.utils.CoalescedWorkSession
import me.kavishdevar.librepods.utils.KeyedWorkSession
import me.kavishdevar.librepods.utils.InteractiveCommandQueue
import me.kavishdevar.librepods.utils.MediaController
import me.kavishdevar.librepods.utils.SleepTimerManager
import me.kavishdevar.librepods.utils.SystemApisUtils
import me.kavishdevar.librepods.utils.SystemApisUtils.DEVICE_TYPE_UNTETHERED_HEADSET
import me.kavishdevar.librepods.utils.SystemApisUtils.HeadsetPart
import me.kavishdevar.librepods.utils.SystemApisUtils.METADATA_COMPANION_APP
import me.kavishdevar.librepods.utils.SystemApisUtils.METADATA_DEVICE_TYPE
import me.kavishdevar.librepods.utils.SystemApisUtils.METADATA_MAIN_ICON
import me.kavishdevar.librepods.utils.SystemApisUtils.METADATA_MANUFACTURER_NAME
import me.kavishdevar.librepods.utils.SystemApisUtils.METADATA_MODEL_NAME
import kotlin.coroutines.resume
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import me.kavishdevar.librepods.bluetooth.shouldConnectAtt
import kotlin.reflect.KMutableProperty1
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val SET_ANC_MODE = "me.kavishdevar.librepods.SET_ANC_MODE"
private const val CONVO_DETECT = "me.kavishdevar.librepods.CONVO_DETECT"
private const val TAG = "AirPodsService"
private val wearStates = listOf("[false, false]", "[false, true]", "[true, true]")

object ServiceManager {
    private var service: AirPodsService? = null
    private var version = 0L
    internal data class State(val service: AirPodsService?, val version: Long)
    @Synchronized internal fun captureState() = State(service, version)
    @Synchronized internal fun isCurrentIdle(expected: Long) = service == null && version == expected

    @Synchronized
    fun getService(): AirPodsService? {
        return service
    }

    @Synchronized
    fun setService(service: AirPodsService?) {
        if (this.service !== service) version++
        this.service = service
    }
}

// @Suppress("unused")
class AirPodsService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    @Volatile var macAddress = ""
    @Volatile var localMac = ""
    lateinit var aacpManager: AACPManager
    lateinit var attManager: ATTManagerv2
    @Volatile private var cachedInformation: me.kavishdevar.librepods.data.CachedAirPodsInformation? = null
    private val informationKeys = setOf("mac_address", "name", "airpods_model_address", "airpods_model_number",
        "airpods_serial_number", "airpods_left_serial_number", "airpods_right_serial_number",
        "airpods_version1", "airpods_version2", "airpods_version3")
    val airpodsInstance: AirPodsInstance?
        get() = if (::sharedPreferences.isInitialized) airpodsInstanceFor(
            me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "").orEmpty())
        ) else null

    internal fun airpodsInstanceFor(peer: String?): AirPodsInstance? =
        cachedInformation?.takeIf { it.owner == peer }?.instance

    @Synchronized
    private fun refreshCachedInformation(): Boolean {
        val updated = me.kavishdevar.librepods.data.cachedAirPodsInformation(sharedPreferences.all)
        if (cachedInformation == updated) return false
        cachedInformation = updated
        return true
    }
    @Volatile var cameraActive = cameraOpen
    private val cameraGeneration = AtomicLong()
    private val cameraCaptureInFlight = AtomicBoolean(false)
    @Volatile private var disconnectedBecauseReversed = false

    private class ServiceConfig(
        var deviceName: String = "AirPods",
        var earDetectionEnabled: Boolean = true,
        var showPhoneBatteryInWidget: Boolean = true,
        var headGestures: Boolean = true,
        var disconnectWhenNotWearing: Boolean = false,

        // AirPods state-based takeover
        @Volatile var takeoverWhenDisconnected: Boolean = true,
        @Volatile var takeoverWhenIdle: Boolean = true,
        @Volatile var takeoverWhenMusic: Boolean = false,
        @Volatile var takeoverWhenCall: Boolean = true,

        // Phone state-based takeover
        @Volatile var takeoverWhenRingingCall: Boolean = true,
        @Volatile var takeoverWhenMediaStart: Boolean = true,

        var cameraAction: StemPressType? = null,
    )

    private lateinit var config: ServiceConfig

    inner class LocalBinder : Binder() {
        fun getService(): AirPodsService = this@AirPodsService
    }

    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var packetLogHistory: PacketLogHistory
    val packetLogsFlow: StateFlow<Set<String>> get() = packetLogHistory.flow

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var phoneStateListener: TelephonyCallback
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serviceResources = CloseableResourceScope(closeResources = ::closeResourcesOnIo)
    private val ownedControlSocket = java.util.concurrent.atomic.AtomicReference<BluetoothSocket?>()
    private val ownedAttSocket = java.util.concurrent.atomic.AtomicReference<BluetoothSocket?>()
    private enum class AudioProfileAction { DISCOVER, SDP, ATTACH, PAUSE, POLICY }
    private class AudioProfileRequest(
        val generation: Long, val action: (BluetoothProfile) -> Unit, private val onComplete: () -> Unit = {}
    ) {
        private val completed = AtomicBoolean()
        fun complete() { if (completed.compareAndSet(false, true)) onComplete() }
    }
    private class PendingAudioProfileRecipient(
        service: AirPodsService, val ticket: PendingProfileRequests.Ticket<Int>
    ) {
        val owner = java.lang.ref.WeakReference(service)
        fun currentOwner(): AirPodsService? = owner.get()?.takeIf {
            !it.serviceResources.isClosed && ServiceManager.getService() === it && it.profileRequests.contains(ticket)
        }
        fun reject() { owner.get()?.profileRequests?.rejected(ticket) }
    }
    private val profileRequests = serviceResources.track(PendingProfileRequests<Int, AudioProfileAction, AudioProfileRequest>(
        setOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET), AudioProfileAction.entries.toSet(),
        onDiscard = { it.complete() }))
    private val batteryWidgetUpdates = widgetUpdates(WidgetPublications.Kind.BATTERY, ::batteryWidgetViews)
    private val sleepTimerDeliveries = serviceResources.track(CoalescedWorkSession(
        Dispatchers.IO, windowMillis = 0,
        onError = { Log.w(TAG, "Sleep timer delivery failed", it) }, work = ::deliverSleepTimer))
    private val noiseWidgetUpdates = widgetUpdates(WidgetPublications.Kind.NOISE, ::noiseWidgetViews)

    private fun widgetUpdates(kind: WidgetPublications.Kind, prepare: () -> WidgetPublications.Views) =
        serviceResources.track(CoalescedWorkSession(Dispatchers.IO,
            onError = { Log.w(TAG, "$kind widget refresh failed", it) }) {
            WidgetPublications.offer(this, kind,
                valid = { !serviceResources.isClosed && ServiceManager.getService() === this }, prepare = prepare)
        })

    private fun <K : Any, V : Any> serialUpdates(keys: Set<K>, errorMessage: String, consume: (V) -> Unit) =
        serviceResources.track(KeyedWorkSession(keys, Dispatchers.IO,
            onError = { Log.w(TAG, errorMessage, it) }, consume = consume))

    private enum class MetadataKind { INFORMATION, BATTERY }
    private data class MetadataScope(val peer: String, val selection: Long, val deviceSession: Long)
    private data class MetadataRequest(val kind: MetadataKind, val target: BluetoothDevice,
        val scope: MetadataScope, val values: Map<Int, String>, val modelNumber: String? = null,
        val batterySnapshot: List<Battery>? = null)
    private val metadataSelection = AtomicLong()
    private data class InteractiveCommand(val packet: ByteArray, val socket: BluetoothSocket, val deviceSession: Long,
        val onDispatch: (() -> Unit)? = null, val onWritten: ((Boolean) -> Unit)? = null)
    private val interactiveValues = mapOf(
        ControlCommandIdentifiers.LISTENING_MODE.value to 1..4,
        ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value to 1..2,
        ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG.value to 1..2,
        ControlCommandIdentifiers.STEM_CONFIG.value to 0..15)
    private val interactiveCommands = serviceResources.track(InteractiveCommandQueue<Byte, InteractiveCommand>(
        interactiveValues.keys, Dispatchers.IO, onError = { Log.w(TAG, "Interactive command failed", it) }
    ) { request, current ->
        val written = aacpManager.sendPacketObserved(request.packet, request.socket, request.onDispatch) {
            current() && ServiceManager.getService() === this@AirPodsService &&
                aacpManager.isCurrentDeviceSession(request.deviceSession) && isCurrentControlSocket(request.socket)
        }
        runCatching { request.onWritten?.invoke(written) }.onFailure { Log.w(TAG, "Command write observer failed", it) }
    })
    private val metadataBindingLock = Any()
    @Volatile private var desiredInformationMetadata: MetadataRequest? = null
    @Volatile private var desiredBatteryMetadata: MetadataRequest? = null
    // Only the serial metadata worker reads or mutates this cache.
    private val metadataWriter by lazy(LazyThreadSafetyMode.NONE) {
        MetadataValueWriter<MetadataScope>(SystemApisUtils.writableMetadataKeys)
    }
    private val metadataUpdates = serialUpdates(MetadataKind.entries.toSet(), "Metadata update failed", ::publishMetadata)
    private val localMacLookupFinished = CountDownLatch(1)
    private lateinit var inMemoryLogs: PacketLogBuffer
    private val packetLogFormatter = PacketLogFormatter()
    @Volatile private var lastBatterySnapshot: Pair<String?, List<Battery>>? = null
    private val audioChargingState = AudioChargingState()
    private data class ConversationUpdate(
        val generation: Long, val level: Int? = null, val peer: String? = null,
        val socket: BluetoothSocket? = null, val resumeMedia: Boolean = false,
        val speaking: Boolean? = null
    )
    private val conversationQueueLock = Any()
    private val conversationGeneration = AtomicLong(0)
    private val conversationState = ConversationAwarenessState()
    private val incomingConversationState = ConversationAwarenessState()
    private var handledConversationGeneration = -1L
    private val conversationUpdates = serviceResources.track(
        ConflatedCallbackSession<ConversationUpdate>(Dispatchers.Main, ::handleConversationUpdate)
    )
    private val audioProfileOwnership = AudioProfileOwnership(setOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET))
    private val audioConnectDeadline = serviceResources.track(AudioConnectDeadline(audioProfileOwnership, serviceScope))
    private data class MediaInformationRequest(
        val socket: BluetoothSocket, val selfMac: String, val streaming: Boolean,
        val ticket: AudioProfileOwnership.MediaTicket, val deviceSession: Long
    )
    private val mediaInformationUpdates = serialUpdates(setOf(Unit), "Media information update failed", ::publishMediaInformation)
    private val headTrackingSession = serviceResources.track(HeadTrackingSession())
    private data class HeadTrackingRequest(
        val ticket: HeadTrackingSession.Ticket, val socket: BluetoothSocket, val deviceSession: Long,
        val attempt: Long, val preferredAlternate: Boolean, val alternate: Boolean = preferredAlternate,
        val retryOf: Long? = null, val motionService: Int? = null
    )
    @Volatile private var appliedHeadTrackingRequest: HeadTrackingRequest? = null
    private val headTrackingBindingLock = Any()
    private val headTrackingAttempts = AtomicLong()
    private val headTrackingStartup = HeadTrackingStartup<HeadTrackingRequest>()
    val headTrackingStatus = headTrackingStartup.status
    private var headTrackingStartupJob: Job? = null
    private val headTrackingCommands = serialUpdates(setOf(Unit), "Head tracking command failed", ::writeHeadTrackingRequest)
    private data class RenameRequest(
        val peer: String, val name: String, val socket: BluetoothSocket, val deviceSession: Long,
        val target: BluetoothDevice?
    )
    private val renameBindingLock = Any()
    @Volatile private var desiredRename: RenameRequest? = null
    @Volatile private var appliedRename: RenameRequest? = null
    private val renameCommands = serialUpdates(setOf(Unit), "Rename command failed", ::writeRenameRequest)
    private enum class TakeoverAction { MUSIC, CALL, REVERSE, MANUAL, HEAD_TRACKING }
    private data class TakeoverRequest(
        val action: TakeoverAction, val reason: String, val peer: String, val generation: Long, val deviceSession: Long?,
        val socket: BluetoothSocket?, val selfMac: String?, val manual: Boolean, val headTracking: Boolean,
        val headGeneration: Long? = null, val bleGeneration: Long
    ) {
        val explicit: Boolean get() = action == TakeoverAction.REVERSE || manual || headTracking
    }
    private val takeoverGeneration = AtomicLong()
    private val blePresenceGeneration = AtomicLong()
    private val takeoverRequests = serialUpdates(TakeoverAction.entries.toSet(), "Audio takeover failed", ::performTakeover)
    private class A2dpWatch(
        val receiver: BroadcastReceiver, val ticket: AudioProfileOwnership.Ticket,
        val deviceSession: Long, val registration: DeferredRegistration
    ) : java.io.Closeable {
        val timeout = java.util.concurrent.atomic.AtomicReference<Job?>()
        fun arm(job: Job) {
            timeout.getAndSet(job)?.cancel()
            if (registration.isClosed) timeout.getAndSet(null)?.cancel()
        }
        override fun close() {
            registration.close()
            timeout.getAndSet(null)?.cancel()
        }
    }
    private val a2dpWatch = java.util.concurrent.atomic.AtomicReference<A2dpWatch?>()
    private val profileActionCurrent = ThreadLocal<() -> Boolean>()
    private lateinit var batteryHistory: BatteryHistoryStore
    private lateinit var batterySessionLease: BatterySessionRepository.Lease
    private val connectionHealth = serviceResources.track(ConnectionHealthMonitor(SystemClock::elapsedRealtime))
    private inner class ControlObservations(
        val socket: BluetoothSocket,
        val battery: BatterySessionRepository.Connection?,
        val health: ConnectionHealthMonitor.ControlTicket?
    ) : Closeable {
        override fun close() {
            battery?.close()
            health?.let(connectionHealth::controlClosed)
        }
    }
    private class ReceivedControlObservations(
        val binding: ControlObservations,
        val deviceSession: Long
    ) {
        var receivedAt = 0L
    }
    private val ownedControlObservations = java.util.concurrent.atomic.AtomicReference<ControlObservations?>()
    private val receivedControlObservations = ThreadLocal<ReceivedControlObservations>()
    private var lastBleBatteryStatus: BLEManager.AirPodsStatus? = null
    private val packetSourceSocket = ThreadLocal<BluetoothSocket>()

    private val notificationGeneration = AtomicLong()
    @Volatile private var notificationLease: me.kavishdevar.librepods.utils.LatestPublication.Lease<ConnectionNotice>? = null
    private val notificationRefreshes = serviceResources.track(CoalescedWorkSession(
        Dispatchers.IO, onError = { Log.w(TAG, "Connection notification refresh failed", it) },
        work = ::refreshConnectionNotification))

    @Volatile private var handleIncomingCallOnceConnected = false
    private var showIslandReceiver: BroadcastReceiver? = null
    private var phoneBatteryReceiverRegistered = false
    private var ownershipResetJob: Job? = null

    lateinit var bleManager: BLEManager
    @Volatile private var bleScanningRequested = false
    private val bleScanGeneration = AtomicLong()
    private var appliedBleScanGeneration = -1L
    private val bleScanUpdates = serviceResources.track(CoalescedWorkSession(
        Dispatchers.IO, windowMillis = 0,
        onError = { Log.w(TAG, "BLE scan lifecycle update failed", it) }, work = ::refreshBleScanning))

    private fun updateBleScanning(enabled: Boolean) {
        if (!enabled) bleScanGeneration.incrementAndGet()
        bleScanningRequested = enabled
        bleScanUpdates.request()
    }

    private fun bleScanCurrent(generation: Long): Boolean =
        bleScanningRequested && generation == bleScanGeneration.get() &&
            !serviceResources.isClosed && ServiceManager.getService() === this

    private fun refreshBleScanning() {
        if (!::bleManager.isInitialized) return
        val generation = bleScanGeneration.get()
        // Even a coalesced OFF/ON must retire the old platform registration.
        if (appliedBleScanGeneration != generation || !bleScanCurrent(generation)) {
            bleManager.stopScanning()
            appliedBleScanGeneration = generation
        }
        if (bleScanCurrent(generation)) bleManager.startScanning { bleScanCurrent(generation) }
    }

    companion object {
        private val pendingAudioProfiles = PendingAcquisitions<Int, PendingAudioProfileRecipient>(
            setOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET))
        private val profileAcquisitionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private fun beginAudioProfileAcquisition(context: Context, adapter: BluetoothAdapter, ticket: PendingAcquisitions.Ticket<Int>) {
            profileAcquisitionScope.launch {
                val admission = pendingAudioProfiles.start(ticket) { it.currentOwner() != null }
                if (!admission.ready) { admission.rejected?.reject(); return@launch }
                try {
                    if (adapter.getProfileProxy(context, WeakAudioProfileListener(context, adapter, ticket), ticket.key)) return@launch
                    Log.w(TAG, "Audio profile acquisition was rejected")
                } catch (error: Exception) {
                    Log.w(TAG, "Could not obtain audio profile", error)
                }
                pendingAudioProfiles.rejected(ticket)?.reject()
            }
        }
        private fun completeAudioProfileAcquisition(context: Context, adapter: BluetoothAdapter, ticket: PendingAcquisitions.Ticket<Int>) {
            pendingAudioProfiles.finished(ticket)?.let { beginAudioProfileAcquisition(context, adapter, it) }
        }
        init {
            System.loadLibrary("bluetooth_socket")
        }
    }

    private val bleStatusListener = object : BLEManager.AirPodsStatusListener {
        override fun onBatteryObserved(device: BLEManager.AirPodsStatus) {
            if (BluetoothConnectionManager.aacpSocket?.isConnected == true) return
            recordBleBatteryHistory(device)
            val previous = lastBleBatteryStatus
            lastBleBatteryStatus = device
            if (lastBatterySnapshot != null && previous != null && device.hasSameBatteryAs(previous)) return
            batteryNotification.setBatteryDirect(device.leftBattery ?: -1, device.isLeftCharging,
                device.rightBattery ?: -1, device.isRightCharging, device.caseBattery ?: -1, device.isCaseCharging)
            updateBattery()
        }
        @SuppressLint("NewApi")
        override fun onDeviceStatusChanged(
            device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?
        ) {
            val generation = takeoverGeneration.get()
            val bleGeneration = blePresenceGeneration.get()
            if (config.takeoverWhenDisconnected &&
                device.connectionState == "Disconnected" && BluetoothConnectionManager.aacpSocket?.isConnected != true) {
                Log.d(TAG, "Seems no device has taken over, we will.")
                val bluetoothManager = getSystemService(BluetoothManager::class.java)
                val bluetoothAdapter = bluetoothManager.adapter
                val savedAddress = sharedPreferences.getString("mac_address", "") ?: ""
                if (BluetoothAdapter.checkBluetoothAddress(savedAddress)) {
                    val bluetoothDevice = bluetoothAdapter.getRemoteDevice(savedAddress)
                    val canConnect = {
                        generation == takeoverGeneration.get() && bleGeneration == blePresenceGeneration.get() &&
                            config.takeoverWhenDisconnected &&
                            savedAddress.equals(macAddress, ignoreCase = true) && !serviceResources.isClosed
                    }
                    synchronized(BluetoothConnectionManager) {
                        if (!canConnect() || BluetoothConnectionManager.aacpSocket?.isConnected == true) return
                        if (!audioProfileOwnership.claim(savedAddress)) return
                    }
                    enqueueSocketConnection(bluetoothAdapter, bluetoothDevice, manual = false, canConnect = canConnect)
                }
            }
            Log.d(TAG, "Device status changed")

        }

        override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) {
            Log.d(TAG, "New address detected")
        }

        override fun onLidStateChanged(
            lidOpen: Boolean,
        ) {
            if (lidOpen) {
                Log.d(TAG, "Lid opened")
                showPopup(
                    this@AirPodsService,
                    getSharedPreferences("settings", MODE_PRIVATE).getString("name", "AirPods Pro")
                        ?: "AirPods"
                )

            } else {
                Log.d(TAG, "Lid closed")
                dismissPopup()
            }
        }

        override fun onEarStateChanged(
            device: BLEManager.AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean
        ) {
            Log.d(TAG, "Ear state changed - Left: $leftInEar, Right: $rightInEar")
        }

        override fun onBatteryChanged(device: BLEManager.AirPodsStatus) {
            Log.d(TAG, "Battery changed")
        }

        override fun onDeviceDisappeared() {
            Log.d(TAG, "All disappeared")
            expireBlePresence()
        }
    }

    private fun expireBlePresence() {
        // Serialize with socket publication: a live control link is independent of BLE.
        synchronized(BluetoothConnectionManager) {
            if (serviceResources.isClosed || ServiceManager.getService() !== this ||
                BluetoothConnectionManager.aacpSocket?.isConnected == true) return
            blePresenceGeneration.incrementAndGet()
            audioProfileOwnership.expireClaim()
            clearConnectionNotification()
        }
    }

    fun isBluetoothSocketExempted(): Boolean {
        return try {
            BluetoothSocket::class.java.declaredConstructors // will throw if still blocked
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }


    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerExported(receiver: BroadcastReceiver?, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag", "HardwareIds")
    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "lib exempt worked: ${isBluetoothSocketExempted()}")

        packetLogHistory = PacketLogs.open(applicationContext)
        inMemoryLogs = packetLogHistory.buffer

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        batteryHistory = BatteryHistoryStore(this, writable = true)
        batterySessionLease = BatterySessionStore.claim()
        synchronized(BluetoothConnectionManager) {
            connectionHealth.selectPeer(sharedPreferences.getString("mac_address", null))
        }
        initializeConfig()
        refreshCachedInformation()

        aacpManager = AACPManager()
        aacpManager.setListeningModePolicy(::supportedListeningModes)
        initializeAACPManagerCallback()

        attManager = ATTManagerv2()

        sharedPreferences.registerOnSharedPreferenceChangeListener(this)

        ServiceManager.setService(this)
        notificationLease = serviceResources.track(ConnectionNotifications.claim(this))
        startForegroundNotification()
        initializeLocalMac()
        initGestureDetector()

        bleManager = BLEManager(this)
        bleManager.setAirPodsStatusListener(bleStatusListener)
        serviceResources.track(Closeable { bleManager.stopScanning() })

        with(sharedPreferences) {
            edit {
                for (flag in flagSettings) if (!contains(flag.key)) putBoolean(flag.key, flag.default)
                if (!contains("adaptive_strength")) putInt("adaptive_strength", 51)
                if (!contains("tone_volume")) putInt("tone_volume", 75)
                if (!contains("conversational_awareness_volume")) putInt("conversational_awareness_volume", 43)
                if (!contains("name")) putString("name", "AirPods")
                for ((key, default) in stemPreferences) if (!contains(key)) putString(key, default.name)
            }
        }

        initializeConfig()

        externalBroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    SET_ANC_MODE -> if (intent.hasExtra("mode")) {
                        intent.getIntExtra("mode", -1).takeIf { it in 1..4 }?.let(::setListeningMode)
                    } else {
                        val current = ancNotification.status
                        val modes = sharedPreferences.getInt("long_press_byte", 0b0111)
                        val next = getNextMode(current, modes, isOffListeningModeEnabled())
                        setListeningModeAsync(next)
                        Log.d(TAG, "Cycling ANC mode from $current to $next")
                    }
                    CONVO_DETECT -> if (intent.hasExtra("enabled")) {
                        val enabled = intent.getBooleanExtra("enabled", false)
                        enqueueInteractiveCommand(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                            byteArrayOf(if (enabled) 1 else 2))
                    }
                }
            }
        }

        registerExported(externalBroadcastReceiver, externalBroadcastFilter)
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        MediaController.initialize(audioManager, sharedPreferences, owner = this)

        macAddress = sharedPreferences.getString("mac_address", "") ?: ""
        audioProfileOwnership.select(macAddress)

        telephonyManager = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        phoneStateListener = object: TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                when (state) {
                    TelephonyManager.CALL_STATE_RINGING, TelephonyManager.CALL_STATE_OFFHOOK -> {
                        val worn = bleManager.getMostRecentStatus()?.isLeftInEar == true ||
                            bleManager.getMostRecentStatus()?.isRightInEar == true
                        if (worn) serviceScope.launch { takeOver("call") }
                        if (state == TelephonyManager.CALL_STATE_OFFHOOK) isInCall = true
                        else if (config.headGestures) handleIncomingCall()
                    }

                    TelephonyManager.CALL_STATE_IDLE -> {
                        isInCall = false
                        gestureDetector?.stopDetection()
                    }
                }
            }
        }
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.registerTelephonyCallback(mainExecutor, phoneStateListener)
        }

        widgetMobileBatteryEnabled = config.showPhoneBatteryInWidget
        updatePhoneBatteryReceiver()
        val serviceIntentFilter = IntentFilter().apply {
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
            addAction("android.bluetooth.device.action.BOND_STATE_CHANGED")
            addAction("android.bluetooth.device.action.NAME_CHANGED")
            addAction("android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.adapter.action.STATE_CHANGED")
            addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT")
            addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED")
            addAction("android.bluetooth.device.action.UUID")
        }

        connectionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AirPodsNotifications.AIRPODS_CONNECTION_DETECTED) {
                    val detectedDevice = intent.getParcelableExtra("device", BluetoothDevice::class.java) ?: return
                    attachControlIfAudioConnected(detectedDevice)
                }
            }
        }
        showIslandReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == "me.kavishdevar.librepods.cross_device_island") {
                    showIsland(
                        this@AirPodsService,
                        connectedEarbudLevel()
                    )
                }
            }
        }

        registerExported(showIslandReceiver, IntentFilter("me.kavishdevar.librepods.cross_device_island"))

        val deviceIntentFilter = IntentFilter().apply {
            addAction(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(connectionReceiver, deviceIntentFilter, RECEIVER_EXPORTED)
            registerReceiver(bluetoothReceiver, serviceIntentFilter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                connectionReceiver, deviceIntentFilter
            )
            registerReceiver(bluetoothReceiver, serviceIntentFilter)
        }

        // Query connected profiles; discovery alone must not attach control or claim audio.
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            withAudioProfile(this, profile, AudioProfileAction.DISCOVER) { proxy ->
                val connected = proxy.connectedDevices
                connected.filter { it.uuids == null }.forEach { if (isCurrentProfileAction()) it.fetchUuidsWithSdp() }
                val candidate = connected.filter(::isKnownAirPods)
                    .let { connected -> connected.find { it.address.equals(macAddress, true) } ?: connected.firstOrNull() }
                candidate?.let { attachControlDevice(it) }
            }
        }

//        if (!isConnectedLocally && !CrossDevice.isAvailable) {
//            clearPacketLogs()
//        }

        updateBleScanning(true)
    }

    @SuppressLint("HardwareIds", "MissingPermission")
    private fun initializeLocalMac() {
        localMac = sharedPreferences.getString("self_mac_address", "").orEmpty()
        if (localMac.isNotEmpty()) {
            localMacLookupFinished.countDown()
            return
        }
        if (checkSelfPermission("android.permission.LOCAL_MAC_ADDRESS") == PackageManager.PERMISSION_GRANTED) {
            localMac = getSystemService(BluetoothManager::class.java).adapter.address
            sharedPreferences.edit { putString("self_mac_address", localMac) }
            localMacLookupFinished.countDown()
            return
        }

        serviceScope.launch {
            var ownedProcess: Closeable? = null
            try {
                val process = ProcessBuilder("su", "-c", "settings get secure bluetooth_address")
                    .redirectErrorStream(true)
                    .start()
                val resource = Closeable {
                    process.destroy()
                    runCatching { process.inputStream.close() }
                    runCatching { process.errorStream.close() }
                    runCatching { process.outputStream.close() }
                }
                ownedProcess = resource
                serviceResources.track(resource)
                val resolved = if (process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    process.inputStream.bufferedReader().use { it.readLine()?.trim().orEmpty() }
                } else ""
                if (BluetoothAdapter.checkBluetoothAddress(resolved)) {
                    withContext(Dispatchers.Main) {
                        serviceResources.whileOpen {
                            localMac = resolved
                            sharedPreferences.edit { putString("self_mac_address", resolved) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!serviceResources.isClosed) {
                    Log.w(TAG, "Could not resolve the local Bluetooth address: ${e.message}")
                }
            } finally {
                ownedProcess?.let {
                    runCatching { it.close() }
                    serviceResources.release(it)
                }
                localMacLookupFinished.countDown()
            }
        }.invokeOnCompletion { localMacLookupFinished.countDown() }
    }

    @Suppress("unused")
    fun cameraOpened() {
        if (cameraActive || serviceResources.isClosed) return
        Log.d(TAG, "Camera opened, gonna handle stem presses and take action if visible")
        cameraActive = true
        cameraGeneration.incrementAndGet()
        setupStemActions()
    }

    @Suppress("unused")
    fun cameraClosed() {
        if (!cameraActive || serviceResources.isClosed) return
        cameraActive = false
        cameraGeneration.incrementAndGet()
        setupStemActions()
    }

    fun setupStemActions() {
        fun customized(press: StemPressType): Boolean {
            val default = StemAction.defaultActions.getValue(press)
            return getActionFor(StemPressBudType.LEFT, press) != default ||
                getActionFor(StemPressBudType.RIGHT, press) != default ||
                (cameraActive && config.cameraAction == press &&
                    (press == StemPressType.SINGLE_PRESS || press == StemPressType.LONG_PRESS))
        }
        val single = customized(StemPressType.SINGLE_PRESS)
        val double = customized(StemPressType.DOUBLE_PRESS)
        val triple = customized(StemPressType.TRIPLE_PRESS)
        val long = customized(StemPressType.LONG_PRESS)
        if (BuildConfig.DEBUG) Log.d(TAG, "Setting up stem actions: Single Press Customized: $single, Double Press Customized: $double, Triple Press Customized: $triple, Long Press Customized: $long")
        val value = aacpManager.createStemConfigValue(single, double, triple, long)
        enqueueInteractiveCommand(AACPManager.Companion.ControlCommandIdentifiers.STEM_CONFIG.value, byteArrayOf(value))
    }

    @ExperimentalEncodingApi
    private fun initializeAACPManagerCallback() {
        aacpManager.setPacketCallback(object : AACPManager.PacketCallback {
            @SuppressLint("MissingPermission")
            override fun onBatteryInfoReceived(batteryInfo: ByteArray) {
                val owner = currentPacketPeer() ?: return
                val readings = batteryNotification.updateFromPacket(batteryInfo)
                if (readings.isNotEmpty()) {
                    receivedControlObservations.get()?.let { received ->
                        recordBatterySessionPacket(received.binding.battery, batteryInfo, readings, received.receivedAt)
                    }
                    batteryHistory.record(owner, readings)
                }
                updateBattery()

                val batteries = batteryNotification.getBattery()
                for (battery in batteries) {
                    Log.d(
                        "AirPodsParser",
                        "${battery.getComponentName()}: ${battery.getStatusName()} at ${battery.level}% "
                    )
                }

                val buds = batteries.take(2)
                val bothCharging = when {
                    buds.all { it.level in 0..100 && (it.status == BatteryStatus.CHARGING || it.status == BatteryStatus.OPTIMIZED_CHARGING) } -> true
                    buds.any { it.level in 0..100 && it.status == BatteryStatus.NOT_CHARGING } -> false
                    else -> return // Unknown readings do not establish an audio policy.
                }
                if (audioChargingState.changed(owner, bothCharging)) {
                    if (bothCharging) disconnectAudio(this@AirPodsService, device, restorable = true)
                    else restoreAudio()
                }
            }

            override fun onEarDetectionReceived(earDetection: ByteArray) {
                currentPacketPeer() ?: return
                val reading = NativeAacp.readEarDetection(earDetection)
                if (!reading.isValid) return
                broadcastToApp(AirPodsNotifications.EAR_DETECTION_DATA) {
                    putExtra("data", byteArrayOf(reading.left, reading.right))
                }
                Log.d(
                    "AirPodsParser",
                    "Ear Detection: ${earDetectionNotification.status[0]} ${earDetectionNotification.status[1]}"
                )
                processEarDetectionChange(reading)
            }

            override fun onConversationAwarenessReceived(conversationAwareness: ByteArray) {
                val peer = currentPacketPeer() ?: return
                val level = conversationAwarenessNotification.updateFromPacket(conversationAwareness)
                if (level < 0) return
                val socket = packetSourceSocket.get() ?: return
                synchronized(conversationQueueLock) {
                    if (socket !== BluetoothConnectionManager.aacpSocket || !socket.isConnected || !peer.equals(macAddress, true)) return
                    incomingConversationState.update(level)
                    // Intermediate packets may replace the start packet in the Main queue;
                    // retain the speech phase derived from every accepted packet.
                    conversationUpdates.offer(ConversationUpdate(conversationGeneration.get(),
                        level, peer, socket, speaking = incomingConversationState.isSpeaking))
                }
            }

            override fun onControlCommandReceived(controlCommand: AACPManager.ControlCommand) {
                val peer = currentPacketPeer() ?: return
                when (controlCommand.identifier) {
                    ControlCommandIdentifiers.LISTENING_MODE.value -> {
                        ancNotification.setStatus(byteArrayOf(controlCommand.value.firstOrNull() ?: 0))
                        publishListeningMode()
                    }
                    ControlCommandIdentifiers.ALLOW_OFF_OPTION.value -> {
                        synchronized(BluetoothConnectionManager) {
                            if (currentPacketPeer() != peer) return
                            me.kavishdevar.librepods.data.saveOffListeningMode(sharedPreferences, peer,
                                controlCommand.value.firstOrNull() == 0x01.toByte())
                        }
                        publishListeningMode()
                        requestSleepTimerDelivery()
                    }
                    ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value -> if (controlCommand.value.firstOrNull() == 0x02.toByte()) {
                        resetConversation(resumeMedia = true, peer = peer, socket = packetSourceSocket.get())
                    }
                }
            }

            override fun onOwnershipChangeReceived(owns: Boolean) {
                currentPacketPeer() ?: return
                if (!owns) {
                    revokeAudioRestore(ownershipLost = true)
                    MediaController.recentlyLostOwnership = true
                    ownershipResetJob?.cancel()
                    ownershipResetJob = serviceScope.launch(Dispatchers.Main) {
                        delay(3000)
                        MediaController.recentlyLostOwnership = false
                    }
                    Log.d(TAG, "ownership lost")
                    MediaController.sendPause()
                    MediaController.pausedForOtherDevice = true
                    disconnectAudio(
                        this@AirPodsService, device
                    )
                }
            }

            override fun onOwnershipToFalseRequest(sender: String, reasonReverseTapped: Boolean) {
                currentPacketPeer() ?: return
                revokeAudioRestore(ownershipLost = true)
                val senderName = deviceName(sender)
                Log.d(
                    TAG,
                    "other device has hijacked the connection, reasonReverseTapped: $reasonReverseTapped"
                )
                releaseConnectionOwnership()
                disconnectAudio(
                    this@AirPodsService, device
                )
                if (reasonReverseTapped) {
                    Log.d(TAG, "reverse tapped, disconnecting audio")
                    disconnectedBecauseReversed = true
                    sendBatteryNotification()
                    disconnectAudio(this@AirPodsService, device)
                    showMovedToDevice(senderName, reversed = true)
                }
                if (!aacpManager.owns) {
                    showMovedToDevice(senderName, reversed = reasonReverseTapped)
                }
                MediaController.sendPause()
            }

            override fun onShowNearbyUI(sender: String) {
                currentPacketPeer() ?: return
                showMovedToDevice(deviceName(sender), reversed = false)
            }

            private fun releaseConnectionOwnership() {
                aacpManager.sendControlCommand(AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, byteArrayOf(0))
            }

            private fun deviceName(address: String) =
                aacpManager.connectedDevices.find { it.mac == address }?.type ?: "Other device"

            private fun showMovedToDevice(name: String, reversed: Boolean) {
                showIsland(this@AirPodsService, earbudBatteryLevel(), IslandType.MOVED_TO_OTHER_DEVICE,
                    reversed = reversed, otherDeviceName = name)
            }

            override fun onDeviceInformationReceived(deviceInformation: AirPodsInformation) {
                val peer = currentPacketPeer() ?: return
                Log.d(
                    "AirPodsParser",
                    "Device Information: name: ${deviceInformation.name}, modelNumber: ${deviceInformation.modelNumber}, manufacturer: ${deviceInformation.manufacturer}, serialNumber: ${deviceInformation.serialNumber}, version1: ${deviceInformation.version1}, version2: ${deviceInformation.version2}, hardwareRevision: ${deviceInformation.hardwareRevision}, updaterIdentifier: ${deviceInformation.updaterIdentifier}, leftSerialNumber: ${deviceInformation.leftSerialNumber}, rightSerialNumber: ${deviceInformation.rightSerialNumber}, version3: ${deviceInformation.version3}"
                )
                val changed: Boolean
                val informationDevice = synchronized(BluetoothConnectionManager) {
                    // A delayed old information callback cannot overwrite a replacement
                    // session's owned snapshot after that session has been published.
                    if (currentPacketPeer() != peer) return
                    sharedPreferences.edit {
                        putString("name", deviceInformation.name)
                        putString("airpods_model_number", deviceInformation.modelNumber)
                        putString("airpods_model_address", peer)
                        putString("airpods_manufacturer", deviceInformation.manufacturer)
                        putString("airpods_serial_number", deviceInformation.serialNumber)
                        putString("airpods_left_serial_number", deviceInformation.leftSerialNumber)
                        putString("airpods_right_serial_number", deviceInformation.rightSerialNumber)
                        putString("airpods_version1", deviceInformation.version1)
                        putString("airpods_version2", deviceInformation.version2)
                        putString("airpods_version3", deviceInformation.version3)
                        putString("airpods_hardware_revision", deviceInformation.hardwareRevision)
                        putString("airpods_updater_identifier", deviceInformation.updaterIdentifier)
                    }
                    changed = refreshCachedInformation()
                    device
                }
                if (changed) broadcastToApp(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED)
                requestSleepTimerDelivery()
                informationDevice?.let(::setMetadatas)
            }

            @SuppressLint("NewApi")
            override fun onHeadTrackingReceived(motion: HeadTrackingMotion) {
                currentPacketPeer() ?: return
                val applied = appliedHeadTrackingRequest
                if (applied != null && applied.ticket.enabled && headTrackingRequestCurrent(applied)) {
                    // AACP has decoded and validated this sample; both consumers share it.
                    headTrackingStartup.received(applied)
                    HeadTracking.processMotion(motion)
                    processHeadTrackingData(motion)
                }
            }

            override fun onHeadTrackingServiceDiscovered() {
                currentPacketPeer() ?: return
                val ticket = headTrackingSession.capture()
                if (ticket.enabled) enqueueHeadTrackingCommand(ticket, restart = true)
            }

            override fun onProximityKeysReceived(proximityKeys: ByteArray) {
                val owner = currentPacketPeer() ?: return
                val keys = aacpManager.parseProximityKeysResponse(proximityKeys)
                sharedPreferences.edit {
                    for (key in keys) {
                        putString(key.key.name, Base64.encode(key.value))
                        putString("${key.key.name}_owner", owner)
                    }
                }
            }

            override fun onStemPressReceived(stemPress: ByteArray) {
                currentPacketPeer() ?: return
                val (stemPressType, bud) = aacpManager.parseStemPressResponse(stemPress)

                Log.d(
                    "AirPodsParser",
                    "Stem press received: $stemPressType on $bud, cameraActive: $cameraActive, cameraAction: ${config.cameraAction}"
                )
                if (cameraActive && config.cameraAction != null && stemPressType == config.cameraAction) {
                    captureCamera()
                } else {
                    val action = getActionFor(bud, stemPressType)
                    Log.d("AirPodsParser", "$bud $stemPressType action: $action")
                    executeStemAction(action, bud, stemPressType)
                }
            }

            override fun onAudioSourceReceived(audioSource: ByteArray) {
                currentPacketPeer() ?: return
                Log.d(
                    "AirPodsParser",
                    "Audio source changed mac: ${aacpManager.audioSource?.mac}, type: ${aacpManager.audioSource?.type?.name}"
                )
                if (localMac!="" && (aacpManager.audioSource?.type != AACPManager.Companion.AudioSourceType.NONE && aacpManager.audioSource?.mac != localMac)) {
                    Log.d(
                        "AirPodsParser",
                        "Audio source is another device, better to give up aacp control"
                    )
                    releaseConnectionOwnership()
                    revokeAudioRestore(ownershipLost = true)
                }
            }

            override fun onConnectedDevicesReceived(connectedDevices: List<AACPManager.Companion.ConnectedDevice>) {
                currentPacketPeer() ?: return
                fun logDevice(event: String, device: AACPManager.Companion.ConnectedDevice) {
                    Log.d("AirPodsParser", "$event device: ${device.mac}, info1: ${device.info1}, info2: ${device.info2})")
                }
                for (device in connectedDevices) logDevice("Connected", device)
                val newDevices = connectedDevices.filter { device ->
                    val isNew = aacpManager.oldConnectedDevices.none { it.mac == device.mac }
                    val isOther = device.mac != localMac
                    isNew && isOther
                }
                for (device in newDevices) {
                    logDevice("New connected", device)
                    Log.d(TAG, "Sending new Tipi packet for device ${device.mac}, and sending media info to the device")
                    aacpManager.sendMediaInformationNewDevice(localMac, device.mac)
                    aacpManager.sendAddTiPiDevice(localMac, device.mac)
                }
            }

            override fun onHeadphoneAccommodationReceived(eqData: FloatArray) {
                currentPacketPeer() ?: return
                broadcastToApp(AirPodsNotifications.EQ_DATA) { putExtra("eqData", eqData) }
            }

            override fun onCustomEqReceived(customEq: CustomEq) {
                // TODO
            }

            override fun onCapabilitiesReceived(capabilities: List<Capability>) {
                // TODO
            }

            override fun onUnknownPacketReceived(packet: ByteArray) {
                Log.d(
                    "AACPManager",
                    "Unknown packet received: ${packet.joinToString(" ") { "%02X".format(it) }}"
                )
            }
        })
    }

    @SuppressLint("MissingPermission")
    private inline fun currentSocketPeer(socket: BluetoothSocket, published: () -> BluetoothSocket?): String? {
        if (serviceResources.isClosed || ServiceManager.getService() !== this ||
            socket !== published() || !socket.isConnected ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null
        return socket.remoteDevice.address.takeIf { it.equals(sharedPreferences.getString("mac_address", ""), ignoreCase = true) }
    }

    private fun currentPacketPeer(): String? = packetSourceSocket.get()?.let { socket ->
        currentSocketPeer(socket) { BluetoothConnectionManager.aacpSocket }
    }

    /** No profile acquisition or reconnect: only a response from this live bound service. */
    internal fun captureConnectionHealth(): ConnectionHealthSnapshot? {
        if (serviceResources.isClosed || ServiceManager.getService() !== this) return null
        deviceObservationAvailable()
        return synchronized(BluetoothConnectionManager) {
            if (serviceResources.isClosed || ServiceManager.getService() !== this) null
            else connectionHealth.snapshot()
        }
    }

    /** Retire a segment when permission/adapter loss is actually observed, including by battery UI. */
    internal fun deviceObservationAvailable(): Boolean {
        val read = beginConnectionObservationRead() ?: return false
        val permitted = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        @SuppressLint("MissingPermission")
        val enabled = if (permitted) runCatching {
            getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled
        }.getOrNull() else null
        return synchronized(BluetoothConnectionManager) {
            if (!isCurrentConnectionObservationRead(read)) return@synchronized false
            if (!permitted || enabled != true) invalidateConnectionObservations()
            permitted && enabled == true
        }
    }

    private class ConnectionObservationRead(
        val control: ControlObservations?,
        val selection: ConnectionHealthMonitor.Selection?,
    )

    private fun beginConnectionObservationRead(): ConnectionObservationRead? = synchronized(BluetoothConnectionManager) {
        if (serviceResources.isClosed || ServiceManager.getService() !== this) return@synchronized null
        ConnectionObservationRead(ownedControlObservations.get(), connectionHealth.selection())
    }

    /** Call with the socket publication lock held; no Binder work belongs inside this check. */
    private fun isCurrentConnectionObservationRead(read: ConnectionObservationRead): Boolean =
        !serviceResources.isClosed && ServiceManager.getService() === this &&
            ownedControlObservations.get() === read.control && connectionHealth.selection() === read.selection

    private fun invalidateConnectionObservationRead(read: ConnectionObservationRead) {
        synchronized(BluetoothConnectionManager) {
            if (isCurrentConnectionObservationRead(read)) invalidateConnectionObservations()
        }
    }

    private fun invalidateConnectionObservations() {
        synchronized(BluetoothConnectionManager) {
            ownedControlObservations.getAndSet(null)?.close()
            connectionHealth.invalidateBluetooth()
        }
    }

    private fun healthProfile(profile: Int): HealthAudioProfile? = when (profile) {
        BluetoothProfile.A2DP -> HealthAudioProfile.MEDIA
        BluetoothProfile.HEADSET -> HealthAudioProfile.CALLS
        else -> null
    }

    private fun healthProfileState(state: Int): HealthProfileState? = when (state) {
        BluetoothProfile.STATE_CONNECTED -> HealthProfileState.CONNECTED
        BluetoothProfile.STATE_CONNECTING -> HealthProfileState.CONNECTING
        BluetoothProfile.STATE_DISCONNECTED -> HealthProfileState.DISCONNECTED
        BluetoothProfile.STATE_DISCONNECTING -> HealthProfileState.DISCONNECTING
        else -> null
    }

    /** Observe an already-required query without adding Binder calls or profile registrations. */
    @SuppressLint("MissingPermission")
    private fun observedProfileConnectionState(proxy: BluetoothProfile, target: BluetoothDevice, profile: Int): Int {
        val read = beginConnectionObservationRead()
        val selection = read?.selection?.takeIf { it.peer.equals(target.address, true) }
        val kind = healthProfile(profile)
        val ticket = if (selection != null && kind != null)
            connectionHealth.beginProfileObservation(selection, kind) else null
        val state = try { proxy.getConnectionState(target) }
        catch (error: SecurityException) { read?.let(::invalidateConnectionObservationRead); throw error }
        if (ticket != null) healthProfileState(state)?.let { connectionHealth.profileObserved(ticket, it) }
        return state
    }

    @SuppressLint("MissingPermission")
    internal fun isCurrentControlSocket(socket: BluetoothSocket): Boolean =
        currentSocketPeer(socket) { BluetoothConnectionManager.aacpSocket } != null

    internal fun isCurrentAttSocket(socket: BluetoothSocket): Boolean =
        currentSocketPeer(socket) { BluetoothConnectionManager.attSocket } != null

    @SuppressLint("MissingPermission")
    fun sendMediaInformationAsync(streamingState: Boolean) {
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (!isCurrentControlSocket(socket)) return
        val self = me.kavishdevar.librepods.data.batteryHistoryIdentity(localMac) ?: return
        val ticket = audioProfileOwnership.captureMedia(socket.remoteDevice.address) ?: return
        mediaInformationUpdates.offer(Unit, MediaInformationRequest(socket, self, streamingState, ticket,
            aacpManager.captureDeviceSession()))
    }

    private fun mediaOperationCurrent(socket: BluetoothSocket, ticket: AudioProfileOwnership.MediaTicket): Boolean =
        ServiceManager.getService() === this && isCurrentControlSocket(socket) &&
            audioProfileOwnership.isCurrentMedia(ticket)

    private fun publishMediaInformation(request: MediaInformationRequest) {
        val current = {
            !mediaInformationUpdates.isClosed && aacpManager.isCurrentDeviceSession(request.deviceSession) &&
                mediaOperationCurrent(request.socket, request.ticket) &&
                request.selfMac == me.kavishdevar.librepods.data.batteryHistoryIdentity(localMac)
        }
        if (!current()) return
        val packet = aacpManager.createMediaInformationData(request.selfMac, request.streaming) ?: return
        aacpManager.sendPacket(packet, request.socket, current)
    }

    private fun captureCamera() {
        if (!cameraActive || serviceResources.isClosed || !cameraCaptureInFlight.compareAndSet(false, true)) return
        val generation = cameraGeneration.get()
        serviceScope.launch {
            try {
                val captured = runInterruptible {
                    CameraRemoteCommand().capture {
                        cameraActive && cameraGeneration.get() == generation && !serviceResources.isClosed
                    }
                }
                if (!captured && cameraActive && cameraGeneration.get() == generation && !serviceResources.isClosed) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@AirPodsService, R.string.camera_remote_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Camera remote could not inject the camera key", e)
                if (!serviceResources.isClosed) withContext(Dispatchers.Main) {
                    Toast.makeText(this@AirPodsService, R.string.camera_remote_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }.invokeOnCompletion { cameraCaptureInFlight.set(false) }
    }

    private fun executeStemAction(action: StemAction, bud: AACPManager.Companion.StemPressBudType, type: StemPressType) {
        when (action) {
            StemAction.defaultActions[StemPressType.SINGLE_PRESS] -> {
                Log.d(
                    "AirPodsParser", "Default single press action: Play/Pause, not taking action."
                )
            }

            StemAction.PLAY_PAUSE -> MediaController.sendPlayPause()
            StemAction.PREVIOUS_TRACK -> MediaController.sendPreviousTrack()
            StemAction.NEXT_TRACK -> MediaController.sendNextTrack()
            StemAction.DIGITAL_ASSISTANT, StemAction.CUSTOM_SHORTCUT -> {
                val side = if (bud == AACPManager.Companion.StemPressBudType.LEFT) StemShortcutSide.LEFT else StemShortcutSide.RIGHT
                val press = StemShortcutPress.fromString(type.name) ?: return
                val received = receivedControlObservations.get() ?: return
                val source = received.binding.socket
                val peer = currentPacketPeer() ?: return
                val guard = StemShortcutEventGuard(source, this, received.deviceSession, peer)
                val binding = readStemShortcutBinding(side, press, sharedPreferences::stemString)
                    ?.takeIf { it.action == action } ?: return
                val acceptedAt = received.receivedAt
                serviceScope.launch(Dispatchers.Main) {
                    val isSourceCurrent = {
                        guard.isCurrent(BluetoothConnectionManager.aacpSocket, ServiceManager.getService(),
                            aacpManager.captureDeviceSession(), sharedPreferences.stemString("mac_address"),
                            isCurrentControlSocket(source))
                    }
                    if (isSourceCurrent()) {
                        StemShortcutDispatcher.request(this@AirPodsService, binding, acceptedAt, isSourceCurrent)
                    }
                }
            }

            StemAction.CYCLE_NOISE_CONTROL_MODES -> {
                Log.d("AirPodsParser", "Cycling noise control modes")
                broadcastToApp(SET_ANC_MODE)
            }
        }
    }

    private fun processEarDetectionChange(reading: EarDetectionReading) {
        fun worn(left: Byte, right: Byte) = (if (left == 0.toByte()) 1 else 0) + (if (right == 0.toByte()) 1 else 0)
        val previous = earDetectionNotification.status.let { worn(it[0], it[1]) }
        earDetectionNotification.updateStatus(reading)
        if (!audioProfileOwnership.allowsMediaControl(macAddress) || !config.earDetectionEnabled) return

        val current = reading.wornCount
        var restoring = false
        if (previous == 0 && current > 0) {
            if (islandWindow?.isVisible != true) showIsland(this, earbudBatteryLevel())
            restoring = restoreAudio(playWhenConnected = true)
            if (MediaController.getMusicActive()) MediaController.userPlayedTheMedia = true
        } else if (current == 0) {
            if (islandWindow?.isVisible == true) islandWindow?.close()
            audioProfileOwnership.cancelPendingRestore()
            serviceScope.launch(Dispatchers.Main.immediate) { clearStaleA2dpConnectionReceiver() }
            MediaController.sendPause(force = true)
            if (config.disconnectWhenNotWearing) disconnectAudio(this, device, restorable = true)
        }

        if (previous != 2 && current == 2) {
            Log.d("AirPodsParser", "User put in both AirPods from just one.")
            MediaController.userPlayedTheMedia = false
        }
        if (previous == 2 && current != 2) {
            Log.d("AirPodsParser", "User took one of two out.")
            MediaController.userPlayedTheMedia = false
        }
        if (previous != 0 || current != 1) {
            Log.d("AirPodsParser", "inEarData: ${wearStates[previous]}, newInEarData: ${wearStates[current]}")
        }
        if (previous == current) return
        if (current == 2 || (previous == 0 && current == 1)) {
            if (!restoring) {
                MediaController.sendPlay()
                MediaController.iPausedTheMedia = false
            }
        } else MediaController.sendPause()
    }

    private fun resetConversation(resumeMedia: Boolean = false, peer: String? = null, socket: BluetoothSocket? = null) {
        synchronized(conversationQueueLock) {
            incomingConversationState.reset()
            conversationUpdates.offer(ConversationUpdate(conversationGeneration.incrementAndGet(),
                peer = peer, socket = socket, resumeMedia = resumeMedia))
        }
    }

    /** All volume work runs on Main; stale control packets cannot attenuate a replacement link. */
    private fun handleConversationUpdate(update: ConversationUpdate) {
        if (serviceResources.isClosed || update.generation != conversationGeneration.get()) return
        if (update.socket != null && (update.socket !== BluetoothConnectionManager.aacpSocket ||
            !update.socket.isConnected || !update.peer.equals(macAddress, ignoreCase = true))) return
        if (handledConversationGeneration != update.generation) {
            conversationState.reset()
            handledConversationGeneration = update.generation
            MediaController.stopSpeaking(this, resumeMedia = update.resumeMedia &&
                update.peer?.let(audioProfileOwnership::allowsMediaControl) == true)
        }
        val level = update.level ?: return
        broadcastToApp(AirPodsNotifications.CA_DATA) { putExtra("data", level.toByte()) }
        when (conversationState.applyDesired(update.speaking ?: return)) {
            ConversationAwarenessState.Change.LOWER -> {
                if (update.peer?.let(audioProfileOwnership::allowsMediaControl) == true) MediaController.startSpeaking(this)
            }
            ConversationAwarenessState.Change.RESTORE -> MediaController.stopSpeaking(this,
                resumeMedia = update.peer?.let(audioProfileOwnership::allowsMediaControl) == true)
            ConversationAwarenessState.Change.NONE -> Unit
        }
    }

    private fun revokeAudioRestore(ownershipLost: Boolean = false) {
        takeoverGeneration.incrementAndGet()
        manualConnectionGeneration.incrementAndGet()
        audioProfileOwnership.revoke(ownershipLost)
        resetConversation()
        serviceScope.launch(Dispatchers.Main.immediate) { clearStaleA2dpConnectionReceiver() }
    }

    private fun restoreAudio(playWhenConnected: Boolean = false): Boolean {
        val target = device ?: return false
        val ticket = audioProfileOwnership.beginRestore(target.address) ?: return false
        val socket = BluetoothConnectionManager.aacpSocket ?: return false
        connectAudioProfiles(this, target, ticket, socket, playWhenConnected)
        return BluetoothProfile.A2DP in ticket.profiles
    }

    private fun clearStaleA2dpConnectionReceiver() {
        val watch = a2dpWatch.get() ?: return
        if (!audioProfileOwnership.isCurrentSnapshot(watch.ticket) && a2dpWatch.compareAndSet(watch, null)) watch.close()
    }

    private fun clearA2dpConnectionReceiver(expected: BroadcastReceiver? = null) {
        while (true) {
            val watch = a2dpWatch.get() ?: return
            if (expected != null && watch.receiver !== expected) return
            if (a2dpWatch.compareAndSet(watch, null)) { watch.close(); return }
        }
    }

    private fun dispatchProfileCleanup(action: () -> Unit) {
        CoroutineScope(NonCancellable + Dispatchers.IO).launch {
            try { action() } catch (error: Exception) { Log.w(TAG, "Audio profile cleanup failed", error) }
        }
    }

    /** Register on IO before requesting connect; callback identity and retirement are atomic. */
    @SuppressLint("MissingPermission")
    private fun registerA2dpConnectionReceiver(
        target: BluetoothDevice, ticket: AudioProfileOwnership.Ticket, socket: BluetoothSocket
    ): BroadcastReceiver? {
        if (serviceResources.isClosed || !audioProfileOwnership.isCurrentSnapshot(ticket)) return null
        lateinit var watch: A2dpWatch
        fun current() = !watch.registration.isClosed && audioOperationValid(target, ticket, socket) &&
            audioProfileOwnership.isCurrentSnapshot(ticket) && aacpManager.isCurrentDeviceSession(watch.deviceSession)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (a2dpWatch.get() !== watch) return
                if (!current()) { clearA2dpConnectionReceiver(this); return }
                val connected = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED
                val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                val peer = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                if (connected && previous != BluetoothProfile.STATE_CONNECTED &&
                    peer?.address.equals(target.address, ignoreCase = true) && a2dpWatch.compareAndSet(watch, null)) {
                    watch.close()
                    // The registration is retired now; validate the ticket independently of it.
                    serviceScope.launch {
                        if (audioOperationValid(target, ticket, socket) && audioProfileOwnership.isCurrentSnapshot(ticket) &&
                            aacpManager.isCurrentDeviceSession(watch.deviceSession)) {
                            MediaController.sendPlay()
                            MediaController.iPausedTheMedia = false
                        }
                    }
                }
            }
        }
        watch = A2dpWatch(receiver, ticket, aacpManager.captureDeviceSession(), DeferredRegistration {
            dispatchProfileCleanup { applicationContext.unregisterReceiver(receiver) }
        })
        a2dpWatch.getAndSet(watch)?.close()
        try {
            applicationContext.registerReceiver(receiver, IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED), RECEIVER_EXPORTED)
            if (!watch.registration.didRegister()) return null
        } catch (error: Exception) {
            a2dpWatch.compareAndSet(watch, null)
            watch.close()
            dispatchProfileCleanup { runCatching { applicationContext.unregisterReceiver(receiver) } }
            Log.w(TAG, "Could not observe the A2DP connection", error)
            return null
        }
        if (!current() || a2dpWatch.get() !== watch) { clearA2dpConnectionReceiver(receiver); return null }
        watch.arm(serviceScope.launch {
            delay(10_000)
            clearA2dpConnectionReceiver(receiver)
        })
        return receiver
    }

    private val stemPreferences = buildMap {
        for ((press, default) in StemAction.defaultActions) {
            for (bud in StemPressBudType.entries) put(stemPreferenceKey(bud, press), default)
        }
    }

    private fun stemPreferenceKey(bud: StemPressBudType, press: StemPressType) =
        "${bud.name.lowercase()}_${press.name.lowercase()}_action"

    private fun getActionFor(bud: StemPressBudType, press: StemPressType): StemAction {
        val default = StemAction.defaultActions.getValue(press)
        val saved = sharedPreferences.getString(stemPreferenceKey(bud, press), default.name)
        return StemAction.fromString(saved.orEmpty()) ?: default
    }

    // Load and observe the same keys. A few older takeover settings have different
    // defaults at startup and when a previously saved preference is removed.
    private data class FlagSetting(
        val key: String, val default: Boolean, val field: KMutableProperty1<ServiceConfig, Boolean>? = null,
        val removed: Boolean = default
    )
    private val flagSettings = listOf(
        FlagSetting("conversational_awareness_pause_music", false),
        FlagSetting("personalized_volume", false),
        FlagSetting("automatic_ear_detection", true, ServiceConfig::earDetectionEnabled),
        FlagSetting("long_press_nc", true),
        FlagSetting("show_phone_battery_in_widget", true, ServiceConfig::showPhoneBatteryInWidget),
        FlagSetting("single_anc", true),
        FlagSetting("long_press_transparency", true),
        FlagSetting("conversational_awareness", true),
        FlagSetting("relative_conversational_awareness_volume", true),
        FlagSetting("long_press_adaptive", true),
        FlagSetting("loud_sound_reduction", true),
        FlagSetting("long_press_off", false),
        FlagSetting("volume_control", true),
        FlagSetting("head_gestures", true, ServiceConfig::headGestures),
        FlagSetting("disconnect_when_not_wearing", false, ServiceConfig::disconnectWhenNotWearing),
        FlagSetting("takeover_when_disconnected", false, ServiceConfig::takeoverWhenDisconnected),
        FlagSetting("takeover_when_idle", false, ServiceConfig::takeoverWhenIdle, removed = true),
        FlagSetting("takeover_when_music", false, ServiceConfig::takeoverWhenMusic),
        FlagSetting("takeover_when_call", false, ServiceConfig::takeoverWhenCall, removed = true),
        FlagSetting("takeover_when_ringing_call", false, ServiceConfig::takeoverWhenRingingCall, removed = true),
        FlagSetting("takeover_when_media_start", false, ServiceConfig::takeoverWhenMediaStart, removed = true),
    )

    private val configReaders = buildMap<String, (ServiceConfig, SharedPreferences, Boolean) -> Unit> {
        fun text(key: String, field: KMutableProperty1<ServiceConfig, String>, default: String = "") {
            put(key) { config, prefs, _ -> field.set(config, prefs.getString(key, default) ?: default) }
        }
        for ((key, default, field, removed) in flagSettings) {
            if (field != null) put(key) { config, prefs, initial ->
                field.set(config, prefs.getBoolean(key, if (initial) default else removed))
            }
        }
        text("name", ServiceConfig::deviceName, "AirPods")
        put("camera_action") { config, prefs, _ -> config.cameraAction = cameraActionFromString(prefs.getString("camera_action", null)) }
    }

    private fun initializeConfig() {
        config = ServiceConfig().also { fresh ->
            for (read in configReaders.values) read(fresh, sharedPreferences, true)
        }
    }

    override fun onSharedPreferenceChanged(preferences: SharedPreferences?, key: String?) {
        if (preferences == null || key == null) return
        updatePopupPreference(preferences, key)
        if (key in informationKeys && refreshCachedInformation()) {
            broadcastToApp(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED)
        }

        configReaders[key]?.invoke(config, preferences, false)
        when (key) {
            "name" -> sendBatteryNotification()
            "mac_address" -> {
                notificationGeneration.incrementAndGet()
                metadataSelection.incrementAndGet()
                takeoverGeneration.incrementAndGet()
                manualConnectionGeneration.incrementAndGet()
                val previousHeadPeer = me.kavishdevar.librepods.data.batteryHistoryIdentity(macAddress)
                macAddress = preferences.getString(key, "") ?: ""
                synchronized(BluetoothConnectionManager) { connectionHealth.selectPeer(macAddress) }
                if (previousHeadPeer != me.kavishdevar.librepods.data.batteryHistoryIdentity(macAddress)) HeadTracking.reset()
                headTrackingSession.selectPeer(me.kavishdevar.librepods.data.batteryHistoryIdentity(macAddress))
                appliedHeadTrackingRequest = null
                headTrackingStartup.clear()
                gestureDetector?.stopDetection()
                audioProfileOwnership.select(macAddress)
                retireControlForChangedPeer()
                SleepTimerManager.restore(this)
                updateBatteryWidget()
                updateNoiseControlWidget()
            }
            "show_battery_history", "battery_history_days" -> updateBatteryWidget()
            "show_phone_battery_in_widget" -> {
                widgetMobileBatteryEnabled = config.showPhoneBatteryInWidget
                updatePhoneBatteryReceiver()
                updateBatteryWidget()
            }
            "off_listening_mode", "off_listening_mode_address", "airpods_model_address", "airpods_model_number" -> updateNoiseControlWidget()
            "head_gestures" -> if (!config.headGestures) gestureDetector?.stopDetection()
            "use_alternate_head_tracking_packets" -> applyHeadTrackingDesired(headTrackingSession.capture())
            "takeover_when_disconnected" -> if (!config.takeoverWhenDisconnected) audioProfileOwnership.cancelClaim()
            in stemPreferences -> setupStemActions()
            "camera_action" -> {
                cameraGeneration.incrementAndGet()
                setupStemActions()
            }
        }
    }

    private fun logPacket(packet: ByteArray, @Suppress("SameParameterValue") source: String) {
        val received = synchronized(inMemoryLogs) {
            // Formatting and history share this monitor; avoid a second per-packet lock.
            packetLogFormatter.format(packet, source)
            packetLogHistory.add(packetLogFormatter.entry)
            packetLogFormatter.received
        }
        // The immutable text survives a later formatter update; logging cannot hold up history.
        Log.d("AirPodsData", received)
    }

    private fun clearPacketLogs() {
        synchronized(inMemoryLogs) {
            packetLogFormatter.clear()
            packetLogHistory.clear()
        }
    }

    fun clearLogs() {
        if (serviceResources.isClosed) return
        clearPacketLogs()
    }

    override fun onBind(intent: Intent?): IBinder {
        return LocalBinder()
    }

    private var gestureDetector: GestureDetector? = null
    private var isInCall = false

    private fun initGestureDetector() {
        if (gestureDetector == null) {
            gestureDetector = GestureDetector(this)
        }
    }


    var popupShown = false
    private var popupWindow: PopupWindow? = null
    private val popupGeneration = AtomicLong()

    private fun updatePopupPreference(preferences: SharedPreferences, key: String) {
        if (key == "mac_address" || key == "IRK" || key == "IRK_owner" ||
            (key == "show_bottom_sheet_popup" && !preferences.getBoolean(key, true))) dismissPopup()
    }

    private fun dismissPopup() {
        val generation = popupGeneration.incrementAndGet()
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (generation != popupGeneration.get()) return@launch
            val window = popupWindow
            popupWindow = null
            popupShown = false
            window?.close()
        }
    }

    fun showPopup(service: Service, name: String) {
        if (service !== this || serviceResources.isClosed) return
        val generation = popupGeneration.get()
        val selectedAddress = sharedPreferences.getString("mac_address", null)
        val irk = sharedPreferences.getString("IRK", null)
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (popupShown || generation != popupGeneration.get() || serviceResources.isClosed ||
                ServiceManager.getService() !== this@AirPodsService || !bleScanningRequested ||
                selectedAddress != sharedPreferences.getString("mac_address", null) ||
                irk != sharedPreferences.getString("IRK", null) ||
                !sharedPreferences.getBoolean("show_bottom_sheet_popup", true) ||
                !Settings.canDrawOverlays(service) || bleManager.getMostRecentStatus()?.lidOpen != true) return@launch
            try {
                popupWindow?.close()
                lateinit var window: PopupWindow
                window = PopupWindow(service.applicationContext) {
                    // An old animated dismissal must not clear a newer popup.
                    if (popupWindow === window) {
                        popupWindow = null
                        popupShown = false
                    }
                }
                popupWindow = window
                val model = airpodsInstance?.model
                val opened = window.open(name, batteryNotification, model?.connectionArtworkRes)
                if (popupWindow === window) {
                    popupShown = opened
                    if (!opened) popupWindow = null
                }
            } catch (error: Exception) {
                val window = popupWindow
                popupWindow = null
                popupShown = false
                window?.close()
                Log.w(TAG, "Could not show bottom popup", error)
            }
        }
    }

    private fun launchOverlay(service: Service, preference: String, show: () -> Unit) {
        if (!sharedPreferences.getBoolean(preference, true)) return
        if (!Settings.canDrawOverlays(service)) {
            Log.d(TAG, "No permission for SYSTEM_ALERT_WINDOW")
            return
        }
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (!serviceResources.isClosed) show()
        }
    }

    var islandOpen = false
    var islandWindow: IslandWindow? = null

    @SuppressLint("MissingPermission")
    fun showIsland(
        service: Service,
        batteryPercentage: Int,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = false,
        otherDeviceName: String? = null
    ) {
        Log.d(TAG, "Showing island window")
        launchOverlay(service, "show_island_popup") {
            islandWindow?.close()
            islandWindow = IslandWindow(service.applicationContext)
            islandWindow!!.show(
                sharedPreferences.getString("name", "AirPods Pro").toString(),
                batteryPercentage,
                this@AirPodsService,
                type,
                reversed,
                otherDeviceName,
                artworkRes = airpodsInstance?.model?.connectionArtworkRes
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun startMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    //    var isConnectedLocally = false
    @Volatile var device: BluetoothDevice? = null

    var widgetMobileBatteryEnabled = false
    private val phoneBatteryUpdates = PhoneBatteryUpdateGate()

    private val phoneBatteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED && !serviceResources.isClosed &&
                phoneBatteryUpdates.changed(intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
                    intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING)) {
                // A phone battery event does not change earbud metadata or notifications.
                updateBatteryWidget()
            }
        }
    }

    private fun updatePhoneBatteryReceiver() {
        if (widgetMobileBatteryEnabled && !phoneBatteryReceiverRegistered && !serviceResources.isClosed) {
            registerReceiver(phoneBatteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), RECEIVER_NOT_EXPORTED)
            phoneBatteryReceiverRegistered = true
        } else if (!widgetMobileBatteryEnabled && phoneBatteryReceiverRegistered) {
            unregisterReceiver(phoneBatteryReceiver)
            phoneBatteryReceiverRegistered = false
            phoneBatteryUpdates.reset()
        }
    }

    fun startForegroundNotification() {
        if (ConnectionNotifications.startForeground(this)) connectionHealth.started()
    }

    private inline fun broadcastToApp(action: String, extras: Intent.() -> Unit = {}) {
        sendBroadcast(Intent(action).apply(extras).setPackage(packageName))
    }

    private fun publishListeningMode() {
        sendANCBroadcast()
        updateNoiseControlWidget()
    }

    fun sendANCBroadcast() {
        broadcastToApp(AirPodsNotifications.ANC_DATA) { putExtra("data", ancNotification.status) }
    }

    fun sendBatteryBroadcast() = sendBatteryBroadcast(device, batteryNotification.getBattery())

    private fun sendBatteryBroadcast(target: BluetoothDevice?, batteries: List<Battery>) {
        if (target != null) broadcastBatteryInformation(target, batteries)
        broadcastToApp(AirPodsNotifications.BATTERY_DATA) {
            putParcelableArrayListExtra("data", ArrayList(batteries))
        }
    }

    private fun sendBatteryNotification(batteries: List<Battery> = batteryNotification.getBattery()) =
        updateNotificationContent(true, batteries)

    private fun setBatteryMetadata(target: BluetoothDevice, snapshot: List<Battery>) {
        val values = linkedMapOf<Int, String>()
        for (battery in snapshot) {
            if (!battery.isAvailableReading()) continue
            val part = when (battery.component) {
                BatteryComponent.CASE -> HeadsetPart.CASE
                BatteryComponent.LEFT -> HeadsetPart.LEFT
                BatteryComponent.RIGHT -> HeadsetPart.RIGHT
                else -> continue
            }
            values[part.level] = battery.level.toString()
            values[part.charging] = if (battery.status == BatteryStatus.CHARGING ||
                battery.status == BatteryStatus.OPTIMIZED_CHARGING) "1" else "0"
        }
        requestMetadata(MetadataKind.BATTERY, target, values, batterySnapshot = snapshot)
    }

    fun updateBatteryWidget() {
        if (!serviceResources.isClosed) batteryWidgetUpdates.request()
    }

    @SuppressLint("MissingPermission")
    private fun batteryWidgetViews(): WidgetPublications.Views {
        val socket = BluetoothConnectionManager.aacpSocket
        val selectedAddress = sharedPreferences.getString("mac_address", "") ?: ""
        val aacpAvailable = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            socket?.isConnected == true && socket.remoteDevice.address.equals(selectedAddress, ignoreCase = true)
        val status = (if (::bleManager.isInitialized) bleManager.getMostRecentStatus() else null)?.takeIf {
            it.ownerAddress == null || it.ownerAddress.equals(selectedAddress, ignoreCase = true)
        }
        val live = if (aacpAvailable) batteryNotification.getBattery() else status?.batteryReadings().orEmpty()
        val available = aacpAvailable || status != null
        return BatteryWidget.prepareViews(this, batteryHistory.loadedSnapshot(), live, available) {
            selectedAddress.equals(sharedPreferences.getString("mac_address", ""), ignoreCase = true) &&
                (!aacpAvailable || (socket === BluetoothConnectionManager.aacpSocket && socket.isConnected))
        }
    }

    private fun BLEManager.AirPodsStatus.batteryReadings(): List<Battery> {
        fun reading(component: Int, level: Int?, charging: Boolean) =
            Battery(component, level ?: -1, if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING)
        return listOf(reading(BatteryComponent.LEFT, leftBattery, isLeftCharging),
            reading(BatteryComponent.RIGHT, rightBattery, isRightCharging),
            reading(BatteryComponent.CASE, caseBattery, isCaseCharging))
    }

    private fun recordBleBatteryHistory(status: BLEManager.AirPodsStatus) {
        if (BluetoothConnectionManager.aacpSocket?.isConnected == true) return
        val address = sharedPreferences.getString("mac_address", "") ?: ""
        if (status.ownerAddress?.equals(address, ignoreCase = true) == true &&
            canRecordBleBattery(address, sharedPreferences.getString("IRK_owner", null),
                sharedPreferences.getString("ENC_KEY", null) != null, sharedPreferences.getString("ENC_KEY_owner", null))) {
            batteryHistory.record(address, status.batteryReadings())
        }
    }

    @SuppressLint("MissingPermission")
    @Synchronized
    private fun updateBattery() {
        val target = device
        val batteries = batteryNotification.getBattery()
        val snapshot = target?.address to batteries
        if (snapshot == lastBatterySnapshot) return
        if (target != null) setBatteryMetadata(target, batteries)
        updateBatteryWidget()
        sendBatteryBroadcast(target, batteries)
        sendBatteryNotification(batteries)
        lastBatterySnapshot = snapshot
    }

    fun updateNoiseControlWidget() { noiseWidgetUpdates.request() }

    private fun noiseWidgetViews(): WidgetPublications.Views {
        val selected = sharedPreferences.getString("mac_address", "")
        val modes = supportedListeningModes()
        val mode = ancNotification.status
        return WidgetPublications.Views(valid = { selected == sharedPreferences.getString("mac_address", "") }) {
            NoiseControlWidget.createViews(this, modes, mode)
        }
    }

    fun isOffListeningModeEnabled(): Boolean = offListeningModeEnabled(sharedPreferences.all)

    @SuppressLint("MissingPermission")
    private fun offListeningModeEnabled(values: Map<String, *>): Boolean {
        val socket = BluetoothConnectionManager.aacpSocket
        val value = if (socket != null && isCurrentControlSocket(socket) &&
            socket.remoteDevice.address.equals(values["mac_address"] as? String, ignoreCase = true))
            aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.ALLOW_OFF_OPTION)?.value else null
        return me.kavishdevar.librepods.data.isOffListeningModeAllowed(value,
            me.kavishdevar.librepods.data.cachedOffListeningMode(values))
    }

    fun supportedListeningModes(): List<Int> {
        if (serviceResources.isClosed) return emptyList()
        val values = sharedPreferences.all
        return me.kavishdevar.librepods.data.cachedListeningModes(values, offListeningModeEnabled(values))
    }

    fun requestConnectionNotificationRefresh() {
        if (!serviceResources.isClosed) notificationRefreshes.request()
    }

    @Synchronized
    private fun refreshConnectionNotification() {
        if (serviceResources.isClosed || ServiceManager.getService() !== this) return
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (!isCurrentControlSocket(socket)) return
        // Returning from notification settings must re-check delivery even with unchanged data.
        notificationGeneration.incrementAndGet()
        sendBatteryNotification()
    }

    @Synchronized
    fun updateNotificationContent(connected: Boolean, batteries: List<Battery> = emptyList()) {
        if (serviceResources.isClosed || ServiceManager.getService() !== this) return
        if (!connected) {
            headTrackingStartup.clear()
            takeoverGeneration.incrementAndGet()
            resetConversation()
            audioChargingState.reset()
            audioProfileOwnership.socketClosed()
            serviceScope.launch(Dispatchers.Main.immediate) { clearStaleA2dpConnectionReceiver() }
            clearConnectionNotification()
            return
        }
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (!isCurrentControlSocket(socket)) return
        val peer = me.kavishdevar.librepods.data.batteryHistoryIdentity(socket.remoteDevice.address) ?: return
        val notice = ConnectionNotice(config.deviceName, batteries,
            disconnectedBecauseReversed, peer, notificationGeneration.get(), aacpManager.captureDeviceSession(), socket)
        notificationLease?.offer(notice) {
            !serviceResources.isClosed && ServiceManager.getService() === this &&
                notice.selection == notificationGeneration.get() && aacpManager.isCurrentDeviceSession(notice.deviceSession) &&
                isCurrentControlSocket(notice.socket) && notice.peer == me.kavishdevar.librepods.data.batteryHistoryIdentity(
                    sharedPreferences.getString("mac_address", "") ?: "")
        }
    }

    @Synchronized
    private fun clearConnectionNotification() {
        notificationGeneration.incrementAndGet()
        batteryNotification.invalidate()
        lastBatterySnapshot = null
        if (::batteryHistory.isInitialized) { batteryHistory.flush(); updateBatteryWidget() }
        notificationLease?.clear()
    }

    fun handleIncomingCall() {
        if (isInCall) return
        if (config.headGestures) {
            initGestureDetector()
            gestureDetector?.startDetection { accepted ->
                respondToCall(accepted)
                handleIncomingCallOnceConnected = false
            }

        }
    }

    suspend fun testHeadGestures(): Boolean? {
        initGestureDetector()
        val detector = gestureDetector ?: return null
        return withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine { continuation ->
                if (!continuation.isActive) return@suspendCancellableCoroutine
                val completed = AtomicBoolean(false)
                fun finish(result: Boolean?) {
                    if (completed.compareAndSet(false, true) && continuation.isActive) continuation.resume(result)
                }
                val detection = detector.startDetection(onStopped = { finish(null) }) { accepted -> finish(accepted) }
                if (detection == null) {
                    finish(null)
                } else continuation.invokeOnCancellation {
                    completed.set(true)
                    detection.close()
                }
            }
        }
    }

    private fun respondToCall(accept: Boolean) {
        try {
            val telecom = getSystemService(TELECOM_SERVICE) as TelecomManager
            if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                if (accept) telecom.acceptRingingCall() else telecom.endCall()
            }
            sendToast(if (accept) "Call answered via head gesture" else "Call rejected via head gesture")
        } catch (error: Exception) {
            error.printStackTrace()
            val action = if (accept) "answer" else "reject"
            sendToast("Failed to $action call: ${error.message}")
        } finally {
            islandWindow?.close()
        }
    }

    fun sendToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun processHeadTrackingData(motion: HeadTrackingMotion) {
        try {
            gestureDetector?.processHeadOrientation(motion.horizontal, motion.vertical)
        } catch (e: Exception) {
            Log.w(TAG, "gesture detector on $motion: ${e.message}")
        }
    }

    private lateinit var connectionReceiver: BroadcastReceiver

    private fun resToUri(resId: Int): Uri? {
        return try {
            Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority("me.kavishdevar.librepods")
                .appendPath(applicationContext.resources.getResourceTypeName(resId))
                .appendPath(applicationContext.resources.getResourceEntryName(resId)).build()
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    @Suppress("PrivatePropertyName")
    private val VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV = "+IPHONEACCEV"

    @Suppress("PrivatePropertyName")
    private val VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV_BATTERY_LEVEL = 1

    @Suppress("PrivatePropertyName")
    private val APPLE = 0x004C

    @Suppress("PrivatePropertyName")
    private val ACTION_BATTERY_LEVEL_CHANGED =
        "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"

    @Suppress("PrivatePropertyName")
    private val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    @Suppress("PrivatePropertyName")
    private val PACKAGE_ASI = "com.google.android.settings.intelligence"

    @Suppress("PrivatePropertyName")
    private val ACTION_ASI_UPDATE_BLUETOOTH_DATA = "batterywidget.impl.action.update_bluetooth_data"

    @SuppressLint("MissingPermission")
    private fun broadcastBatteryInformation(target: BluetoothDevice, batteryList: List<Battery>) {
        if (checkSelfPermission("android.permission.INTERACT_ACROSS_USERS") != PackageManager.PERMISSION_GRANTED) return
        val batteryUnified = systemHeadsetBatteryLevel(batteryList) ?: return
        val vendorIndicator = appleHeadsetBatteryIndicator(batteryUnified)

        // Create arguments for vendor-specific event
        val arguments = arrayOf<Any>(
            1, // Number of key/value pairs
            VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV_BATTERY_LEVEL, // IndicatorType: Battery Level
            vendorIndicator ?: 0 // Only sent when representable by Apple's coarse indicator.
        )

        // Broadcast vendor-specific event
        val intent = Intent(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT).apply {
            putExtra(
                BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD,
                VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV
            )
            putExtra(
                BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD_TYPE,
                BluetoothHeadset.AT_CMD_TYPE_SET
            )
            putExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS, arguments)
            putExtra(BluetoothDevice.EXTRA_DEVICE, target)
            putExtra(BluetoothDevice.EXTRA_NAME, target.name)
            addCategory("${BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY}.$APPLE")
        }
        if (vendorIndicator != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    sendBroadcastAsUser(
                        intent,
                        UserHandle.getUserHandleForUid(-1),
                        Manifest.permission.BLUETOOTH_CONNECT
                    )
                } else {
                    sendBroadcastAsUser(intent, UserHandle.getUserHandleForUid(-1))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send vendor-specific event: ${e.message}")
            }
        }

        // Broadcast battery level changes
        val batteryIntent = Intent(ACTION_BATTERY_LEVEL_CHANGED).apply {
            putExtra(BluetoothDevice.EXTRA_DEVICE, target)
            putExtra(EXTRA_BATTERY_LEVEL, batteryUnified)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sendBroadcast(batteryIntent, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                sendBroadcastAsUser(batteryIntent, UserHandle.getUserHandleForUid(-1))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send battery level broadcast: ${e.message}")
        }

        // Update Android Settings Intelligence's battery widget
        val statusIntent = Intent(ACTION_ASI_UPDATE_BLUETOOTH_DATA).apply {
            setPackage(PACKAGE_ASI)
            putExtra(ACTION_BATTERY_LEVEL_CHANGED, batteryIntent)
        }

        try {
            sendBroadcastAsUser(statusIntent, UserHandle.getUserHandleForUid(-1))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send ASI battery level broadcast: ${e.message}")
        }

        Log.d(TAG, "Broadcast battery level $batteryUnified% to system")
    }

    private fun hasMetadataPermission(): Boolean =
        checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun requestMetadata(kind: MetadataKind, target: BluetoothDevice, values: Map<Int, String>,
                                modelNumber: String? = null, batterySnapshot: List<Battery>? = null) {
        if (serviceResources.isClosed || !::sharedPreferences.isInitialized || !hasMetadataPermission() || values.isEmpty()) return
        val peer = me.kavishdevar.librepods.data.batteryHistoryIdentity(target.address) ?: return
        if (peer != me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")) return
        val request = MetadataRequest(kind, target,
            MetadataScope(peer, metadataSelection.get(), aacpManager.captureDeviceSession()), values.toMap(), modelNumber, batterySnapshot)
        synchronized(metadataBindingLock) {
            // Keep publication and queue replacement ordered across callback threads.
            if (kind == MetadataKind.INFORMATION) desiredInformationMetadata = request else desiredBatteryMetadata = request
            metadataUpdates.offer(kind, request)
        }
    }

    private fun metadataRequestCurrent(request: MetadataRequest): Boolean =
        !serviceResources.isClosed && !metadataUpdates.isClosed && ServiceManager.getService() === this &&
            request.scope.selection == metadataSelection.get() &&
            aacpManager.isCurrentDeviceSession(request.scope.deviceSession) &&
            request.scope.peer == me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "") &&
            (if (request.kind == MetadataKind.INFORMATION) desiredInformationMetadata else desiredBatteryMetadata) === request &&
            (request.batterySnapshot == null || request.batterySnapshot == batteryNotification.getBattery()) &&
            (request.modelNumber == null || cachedInformation?.let {
                it.owner == request.scope.peer && it.instance.actualModelNumber == request.modelNumber
            } == true)

    private fun publishMetadata(request: MetadataRequest) {
        metadataWriter.write(request.scope, request.values,
            current = { metadataRequestCurrent(request) && hasMetadataPermission() },
            onError = { Log.w(TAG, "Metadata field update failed", it) }) { key, value ->
            SystemApisUtils.setMetadata(request.target, key, value.toByteArray(Charsets.UTF_8))
        }
    }

    @SuppressLint("MissingPermission")
    private fun setMetadatas(target: BluetoothDevice) {
        if (!hasMetadataPermission()) return
        val information = cachedInformation?.takeIf {
            it.owner == me.kavishdevar.librepods.data.batteryHistoryIdentity(target.address) &&
                it.owner == me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")
        } ?: return
        val model = information.instance.model
        val values = linkedMapOf(
            METADATA_MODEL_NAME to model.name,
            METADATA_DEVICE_TYPE to DEVICE_TYPE_UNTETHERED_HEADSET,
            METADATA_MANUFACTURER_NAME to model.manufacturer,
            METADATA_COMPANION_APP to packageName,
            HeadsetPart.CASE.threshold to "20",
            HeadsetPart.LEFT.threshold to "20",
            HeadsetPart.RIGHT.threshold to "20")
        listOf(METADATA_MAIN_ICON to model.budCaseRes, HeadsetPart.CASE.icon to model.caseRes,
            HeadsetPart.RIGHT.icon to model.rightBudsRes, HeadsetPart.LEFT.icon to model.leftBudsRes)
            .forEach { (key, resource) -> resToUri(resource)?.let { values[key] = it.toString() } }
        requestMetadata(MetadataKind.INFORMATION, target, values, information.instance.actualModelNumber)
    }

    @Suppress("ClassName")
    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            val receivedAt = SystemClock.elapsedRealtime()
            val healthSelection = connectionHealth.selection()
            val action = intent.action ?: return
            if (serviceResources.isClosed) return
            // Adapter state broadcasts have no EXTRA_DEVICE. Retire evidence before extracting it.
            if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val enabled = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON
                updateBleScanning(enabled)
                if (!enabled) {
                    dismissPopup()
                    // Stopping the scanner also stops its eventual presence timeout.
                    expireBlePresence()
                    invalidateConnectionObservations()
                }
                return
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                invalidateConnectionObservations()
                return
            }
            val target = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            when (action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val profile = if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) BluetoothProfile.A2DP else BluetoothProfile.HEADSET
                    val observed = healthProfileState(intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1))
                    if (healthSelection != null && observed != null && target.address.equals(healthSelection.peer, true)) {
                        healthProfile(profile)?.let { connectionHealth.profileChanged(healthSelection, it, observed, receivedAt) }
                    }
                    if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED) {
                        if (isKnownAirPods(target)) {
                            val changed = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1) != BluetoothProfile.STATE_CONNECTED
                            attachControlIfAudioConnected(target, freshProfile = profile.takeIf { changed })
                        } else if (target.uuids == null) {
                            withAudioProfile(this@AirPodsService, profile, AudioProfileAction.SDP) { proxy ->
                                if (observedProfileConnectionState(proxy, target, profile) == BluetoothProfile.STATE_CONNECTED && isCurrentProfileAction()) target.fetchUuidsWithSdp()
                            }
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_UUID -> {
                    if (isKnownAirPods(target)) attachControlIfAudioConnected(target)
                    // Avoid proactively creating an SDP/ACL link to idle paired devices.
                }
            }
        }
    }

    val externalBroadcastFilter = IntentFilter().apply {
        addAction(SET_ANC_MODE)
        addAction(CONVO_DETECT)
    }
    var externalBroadcastReceiver: BroadcastReceiver? = null

    @SuppressLint("InlinedApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "Service started with intent action: ${intent?.action}")

        if (intent?.action == SleepTimerManager.ACTION_APPLY_MODE) {
            val token = intent.getStringExtra(SleepTimerManager.EXTRA_TOKEN)
            if (token != null && SleepTimerManager.ownsToken(this, token)) requestSleepTimerDelivery()
        }

        if (intent?.action == "me.kavishdevar.librepods.RECONNECT_AFTER_REVERSE") {
            Log.d(TAG, "reconnect after reversed received, taking over")
            takeOver("music", manualTakeOverAfterReversed = true)
        }

        return START_STICKY
    }

    fun setListeningMode(mode: Int) {
        setListeningModeAsync(mode)
    }

    fun requestSleepTimerDelivery() {
        sleepTimerDeliveries.request()
    }

    private fun deliverSleepTimer() {
        val record = SleepTimerManager.prepareDelivery(this) ?: return
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (!isCurrentControlSocket(socket) || !record.matches(macAddress)) return
        val packet = aacpManager.createFramedControlCommandPacket(
            AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
            byteArrayOf(record.mode.toByte()))
        val written = aacpManager.sendPacket(packet, socket) {
            ServiceManager.getService() === this@AirPodsService && isCurrentControlSocket(socket) &&
                SleepTimerManager.canDeliver(this, record, macAddress)
        }
        if (written) SleepTimerManager.complete(this, record.token)
    }

    fun setListeningModeAsync(mode: Int, onComplete: (() -> Unit)? = null) {
        enqueueInteractiveCommand(AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
            byteArrayOf(mode.toByte()), onComplete = onComplete, valid = { mode in 1..4 })
    }

    internal fun canRequestListeningMode(mode: Int): Boolean {
        val socket = BluetoothConnectionManager.aacpSocket
        return mode in 1..4 && socket != null && isCurrentControlSocket(socket) &&
            ServiceManager.getService() === this
    }

    internal fun enqueueInteractiveCommand(identifier: Byte, value: ByteArray,
        valid: () -> Boolean = { true }, onComplete: (() -> Unit)? = null,
        onDispatch: (() -> Unit)? = null, onWritten: ((Boolean) -> Unit)? = null): Boolean {
        val socket = BluetoothConnectionManager.aacpSocket
        val legalValue = value.size == 1 && interactiveValues[identifier]?.contains(value[0].toInt()) == true
        if (!legalValue || socket == null || !isCurrentControlSocket(socket) ||
            ServiceManager.getService() !== this || !valid()) {
            runCatching { onComplete?.invoke() }.onFailure { Log.w(TAG, "Command completion failed", it) }
            return false
        }
        val session = aacpManager.captureDeviceSession()
        val packet = aacpManager.createFramedControlCommandPacket(identifier, value)
        return interactiveCommands.offer(identifier, InteractiveCommand(packet, socket, session, onDispatch, onWritten), valid) { onComplete?.invoke() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun takeOver(
        takingOverFor: String, manualTakeOverAfterReversed: Boolean = false,
        startHeadTrackingAgain: Boolean = false
    ) {
        if (takingOverFor !in setOf("music", "call", "reverse") || serviceResources.isClosed) return
        val action = when {
            takingOverFor == "reverse" -> TakeoverAction.REVERSE
            manualTakeOverAfterReversed -> TakeoverAction.MANUAL
            startHeadTrackingAgain -> TakeoverAction.HEAD_TRACKING
            takingOverFor == "call" -> TakeoverAction.CALL
            else -> TakeoverAction.MUSIC
        }
        val peer = me.kavishdevar.librepods.data.batteryHistoryIdentity(
            sharedPreferences.getString("mac_address", "") ?: "") ?: return
        val socket = BluetoothConnectionManager.aacpSocket
        val request = TakeoverRequest(action, takingOverFor, peer, takeoverGeneration.get(),
            socket?.let { aacpManager.captureDeviceSession() }, socket,
            me.kavishdevar.librepods.data.batteryHistoryIdentity(localMac),
            manualTakeOverAfterReversed, startHeadTrackingAgain,
            if (startHeadTrackingAgain) headTrackingSession.capture().id else null,
            blePresenceGeneration.get())
        if (takeoverEnabled(request)) takeoverRequests.offer(action, request)
    }

    private fun takeoverEnabled(request: TakeoverRequest): Boolean = request.explicit || when (request.reason) {
        "music" -> config.takeoverWhenMediaStart
        "call" -> config.takeoverWhenRingingCall
        else -> false
    }

    private fun takeoverCurrent(request: TakeoverRequest, socket: BluetoothSocket? = request.socket): Boolean =
        !takeoverRequests.isClosed && !serviceResources.isClosed && ServiceManager.getService() === this &&
            request.generation == takeoverGeneration.get() && takeoverEnabled(request) &&
            (request.explicit || request.socket != null || request.bleGeneration == blePresenceGeneration.get()) &&
            (request.headGeneration == null || headTrackingSession.currentStart(request.headGeneration) != null) &&
            (request.deviceSession == null || aacpManager.isCurrentDeviceSession(request.deviceSession)) &&
            request.peer == me.kavishdevar.librepods.data.batteryHistoryIdentity(
                sharedPreferences.getString("mac_address", "") ?: "") &&
            if (socket != null) isCurrentControlSocket(socket) else
                request.socket == null && BluetoothConnectionManager.aacpSocket?.let {
                    !it.isConnected || isCurrentControlSocket(it)
                } != false

    @SuppressLint("MissingPermission")
    private fun performTakeover(request: TakeoverRequest) {
        if (!takeoverCurrent(request)) return
        // A request which had no control link may use a newly attached link for the same peer.
        // A request with a link always retains that exact link and cannot be rerouted.
        val socket = request.socket ?: BluetoothConnectionManager.aacpSocket?.takeIf(::isCurrentControlSocket)
        if (socket != null) {
            val self = request.selfMac ?: me.kavishdevar.librepods.data.batteryHistoryIdentity(localMac) ?: return
            val deviceSession = request.deviceSession ?: aacpManager.captureDeviceSession()
            val current = { takeoverCurrent(request, socket) && aacpManager.isCurrentDeviceSession(deviceSession) &&
                self == me.kavishdevar.librepods.data.batteryHistoryIdentity(localMac) }
            val owns = aacpManager.getControlCommandStatus(
                AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)?.value?.firstOrNull()?.toInt()
            val reverse = request.reason == "reverse"
            if (!reverse) {
                if (!XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false) ||
                    (!request.explicit && owns == 0)) return
                val source = aacpManager.audioSource
                if (owns == 1 && (source?.mac.equals(self, ignoreCase = true) ||
                        source?.type == AACPManager.Companion.AudioSourceType.NONE)) return
                if (disconnectedBecauseReversed && !request.manual) return
            }
            if (!current() || !aacpManager.sendTakeoverPackets(self, reverse, socket, current) || !current()) return
            val media = connectAudioForTakeover(request, socket.remoteDevice, socket, sourceCurrent = current) ?: return
            if (!current()) return
            if (request.manual || reverse) {
                disconnectedBecauseReversed = false
                sendBatteryNotification()
            }
            showTakeoverIsland(request, socket, IslandType.CONNECTED, deviceSession)
            scheduleTakeoverResume(request, socket, media, deviceSession)
            return
        }

        val status = bleManager.getMostRecentStatus()
        if (!request.explicit) {
            if (status?.isLeftInEar == false && status.isRightInEar == false) return
            val allowed = when (status?.connectionState) {
                "Disconnected" -> config.takeoverWhenDisconnected
                "Idle" -> config.takeoverWhenIdle
                "Music" -> config.takeoverWhenMusic
                "Call", "Ringing", "Hanging Up" -> config.takeoverWhenCall
                else -> false
            }
            if (!allowed) return
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return
        val target = adapter.bondedDevices.firstOrNull { it.address.equals(request.peer, ignoreCase = true) } ?: return
        if (!takeoverCurrent(request)) return
        val media = connectAudioForTakeover(request, target, null) {
            device = target
            if (request.reason == "music") {
                MediaController.pausedWhileTakingOver = true
                MediaController.sendPause(true)
            } else if (request.reason == "call" && !request.headTracking) handleIncomingCallOnceConnected = true
        } ?: return
        if (!takeoverCurrent(request) || !audioProfileOwnership.isCurrentMedia(media)) return
        // The primary connection timeout must not stall the routing request queue.
        enqueueSocketConnection(adapter, target, manual = false, canConnect = { takeoverCurrent(request) })
        showTakeoverIsland(request, null, IslandType.TAKING_OVER)
    }

    private fun showTakeoverIsland(
        request: TakeoverRequest, socket: BluetoothSocket?, type: IslandType, deviceSession: Long? = request.deviceSession
    ) {
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (!takeoverCurrent(request, socket)) return@launch
            if (deviceSession != null && !aacpManager.isCurrentDeviceSession(deviceSession)) return@launch
            if (type == IslandType.TAKING_OVER && BluetoothConnectionManager.aacpSocket?.isConnected == true) return@launch
            showIsland(this@AirPodsService, earbudBatteryLevel(), type)
        }
    }

    private fun connectedEarbudLevel(): Int {
        val batteries = batteryNotification.getBattery()
        fun requiredLevel(component: Int) = batteries.first { it.component == component }.level
        return minOf(requiredLevel(BatteryComponent.LEFT), requiredLevel(BatteryComponent.RIGHT))
    }

    private fun earbudBatteryLevel(): Int {
        val batteries = batteryNotification.getBattery()
        return (batteries.firstOrNull { it.component == BatteryComponent.LEFT }?.level ?: 0)
            .coerceAtMost(batteries.firstOrNull { it.component == BatteryComponent.RIGHT }?.level ?: 0)
    }

    private fun scheduleTakeoverResume(
        request: TakeoverRequest, socket: BluetoothSocket, media: AudioProfileOwnership.MediaTicket, deviceSession: Long
    ) {
        if (request.reason != "music" && !request.headTracking) return
        fun current() = takeoverCurrent(request, socket) && aacpManager.isCurrentDeviceSession(deviceSession) &&
            mediaOperationCurrent(socket, media)
        serviceScope.launch {
            delay(500)
            if (!current()) return@launch
            if (request.reason == "music") MediaController.sendPlay(replayWhenPaused = true)
            else if (request.headTracking) launch(Dispatchers.Main) {
                delay(500)
                val ticket = request.headGeneration?.let(headTrackingSession::currentStart)
                if (current() && ticket != null) enqueueHeadTrackingCommand(ticket, restart = true)
            }
            delay(1000)
            if (current() && request.reason == "music") MediaController.sendPlay(force = true)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectAudioForTakeover(
        request: TakeoverRequest, target: BluetoothDevice, socket: BluetoothSocket?,
        sourceCurrent: () -> Boolean = { true }, beforeConnect: () -> Unit = {}
    ): AudioProfileOwnership.MediaTicket? {
        val valid = { takeoverCurrent(request, socket) && sourceCurrent() }
        val ticket = if (request.explicit) audioProfileOwnership.beginExplicitConnectIfSelected(target.address, valid)
        else {
            val selection = audioProfileOwnership.captureSelection(target.address) ?: return null
            audioProfileOwnership.beginExplicitConnectIfCurrent(selection, valid, userInitiated = false)
        } ?: return null
        audioConnectDeadline.start(ticket)
        try {
            if (!valid()) { audioConnectDeadline.abandon(ticket); return null }
            beforeConnect()
            connectAudioProfiles(this, target, ticket, socket, playWhenConnected = false, canConnect = valid)
        } catch (error: Exception) {
            audioConnectDeadline.abandon(ticket)
            throw error
        }
        return audioProfileOwnership.captureMedia(target.address)
    }

    @SuppressLint("MissingPermission")
    private fun isKnownAirPods(target: BluetoothDevice): Boolean =
        target.address.equals(macAddress, ignoreCase = true) ||
            target.uuids?.contains(ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")) == true

    @SuppressLint("MissingPermission")
    private fun attachControlIfAudioConnected(target: BluetoothDevice, freshProfile: Int? = null) {
        if (freshProfile == null && audioProfileOwnership.hasReleased(target.address)) {
            attachControlDevice(target)
            return
        }
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            withAudioProfile(this, profile, AudioProfileAction.ATTACH) { proxy ->
                if (observedProfileConnectionState(proxy, target, profile) == BluetoothProfile.STATE_CONNECTED) {
                    if (freshProfile == profile && isCurrentProfileAction()) audioProfileOwnership.localProfileConnected(target.address, profile)
                    attachControlDevice(target)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun attachControlDevice(target: BluetoothDevice) {
        val current = profileActionCurrent.get() ?: { !serviceResources.isClosed }
        if (!current()) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            serviceScope.launch(Dispatchers.Main.immediate) { if (current()) attachControlDevice(target) }
            return
        }
        if (serviceResources.isClosed) return
        val socket = BluetoothConnectionManager.aacpSocket
        if (socket?.isConnected == true) return
        if (connectionAttempts.inProgress && device?.address != target.address) return
        device = target
        if (config.deviceName == "AirPods" && target.name != null) {
            config.deviceName = target.name ?: "AirPods"
            sharedPreferences.edit { putString("name", config.deviceName) }
        }
        macAddress = target.address
        audioProfileOwnership.select(macAddress)
        sharedPreferences.edit { putString("mac_address", macAddress) }
        setMetadatas(target)
        connectToSocket(getSystemService(BluetoothManager::class.java).adapter, target)
    }

    private val connectionAttempts = ConnectionAttempts(serviceResources)
    // A transport failure must not revoke the user's independent audio reconnect request.
    private val manualConnectionGeneration = AtomicLong()

    internal fun shouldOpenAttChannel(model: AirPodsBase?): Boolean =
        // Known models without hearing features need neither ATT nor its framework lookup.
        shouldConnectAtt(model, true) &&
            XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false)

    fun connectToSocket(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean = false
    ) {
        enqueueSocketConnection(adapter, device, manual)
    }

    private fun enqueueSocketConnection(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean,
        canConnect: () -> Boolean = { true }, afterConnect: (() -> Unit)? = null
    ) {
        // Admit before dispatch; disconnect must also cancel work still queued on IO.
        val connection = connectionAttempts.begin(canConnect)
        if (connection == null) {
            Log.d(TAG, "Connection already in progress or service stopped; ignoring request")
            // Manual reconnect still requests audio when an automatic control attempt
            // already owns admission. Its callback checks the captured user request.
            if (afterConnect != null && !serviceResources.isClosed) serviceScope.launch { afterConnect() }
            return
        }
        serviceScope.launch {
            connectToSocketOnce(adapter, device, manual, connection)
            if (isActive && connectionAttempts.isCurrent(connection)) afterConnect?.invoke()
        }.invokeOnCompletion { connectionAttempts.finish(connection) }
    }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    private fun connectToSocketOnce(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean,
        connection: ConnectionAttempts.Attempt
    ) {
        val attempt = connection.resources
        var socket: BluetoothSocket? = null
        val pendingAttSocket = java.util.concurrent.atomic.AtomicReference<BluetoothSocket?>()
        var handedToReader = false
        var observations: ControlObservations? = null
        var packetGeneration = -1L
        val connectionPhaseFinished = AtomicBoolean(false)
        var timeoutJob: kotlinx.coroutines.Job? = null

        fun closeAttempt(notifyDisconnect: Boolean = false) {
            // Potentially blocking close stays outside the publication lock.
            attempt.close()
            serviceResources.release(attempt)
            val att = pendingAttSocket.get()
            att?.let { attManager.stopReader(it) }
            ownedControlSocket.compareAndSet(socket, null)
            att?.let { ownedAttSocket.compareAndSet(it, null) }
            synchronized(BluetoothConnectionManager) { unpublishSockets(socket, att, notifyDisconnect) }
        }

        fun isCurrentConnection(): Boolean =
            !serviceResources.isClosed && !attempt.isClosed &&
                BluetoothConnectionManager.aacpSocket === socket

        try {
            if (!connectionAttempts.isCurrent(connection) || BluetoothConnectionManager.aacpSocket?.isConnected == true) return
            // Preserve MAC-before-handshake ordering without blocking the main thread.
            localMacLookupFinished.await(5500, TimeUnit.MILLISECONDS)
            if (!connectionAttempts.isCurrent(connection) || !device.address.equals(macAddress, ignoreCase = true)) return
            attempt.ensureOpen()
            Log.d(TAG, "<LogCollector:Start> Connecting to socket")
            timeoutJob = serviceScope.launch {
                delay(5000)
                if (connectionPhaseFinished.compareAndSet(false, true)) {
                    // BluetoothSocket.connect() is blocking. Closing it from another worker
                    // aborts the call; a coroutine timeout alone cannot interrupt it.
                    attempt.close()
                }
            }
            val connectedSocket = attempt.track(createBluetoothSocket(
                adapter, device, ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a"), 4097
            ))
            socket = connectedSocket
            connectedSocket.connect()
            attempt.ensureOpen()

            if (!connectionPhaseFinished.compareAndSet(false, true)) {
                throw IOException("Bluetooth socket connection timed out")
            }
            timeoutJob.cancel()
            attempt.ensureOpen()

            // Publish AACP without waiting for the optional hearing-feature channel.
            connectionAttempts.whileCurrent(connection) {
                synchronized(BluetoothConnectionManager) {
                    // BLE can expire while this publisher is waiting for the socket lock.
                    if (!connectionAttempts.isCurrent(connection)) throw CancellationException("Connection request expired")
                    attempt.ensureOpen()
                    if (!device.address.equals(sharedPreferences.getString("mac_address", ""), ignoreCase = true)) throw CancellationException("Selected AirPods changed")
                    batteryNotification.invalidate()
                    packetGeneration = aacpManager.beginDeviceSession()
                    BluetoothConnectionManager.aacpSocket = connectedSocket
                    BluetoothConnectionManager.attSocket = null
                    ownedControlSocket.set(connectedSocket)
                    ownedAttSocket.set(null)
                    val healthSelection = connectionHealth.selection()?.takeIf { it.peer.equals(device.address, true) }
                    observations = ControlObservations(connectedSocket, batterySessionLease.connect(device.address),
                        healthSelection?.let(connectionHealth::controlOpened)).also {
                        ownedControlObservations.getAndSet(it)?.close()
                    }
                    this@AirPodsService.device = device
                }
            }
            attempt.ensureOpen()
            serviceResources.ensureOpen()

            if (refreshCachedInformation()) broadcastToApp(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED)
            setMetadatas(device)
            if (!isCurrentConnection()) return
            sendBatteryNotification()
            Log.d(TAG, "<LogCollector:Complete:Success> Socket connected")
            sharedPreferences.edit {
                putBoolean("connection_successful", true)
                if (!sharedPreferences.contains("first_connection_successful_time")) {
                    putLong("first_connection_successful_time", System.currentTimeMillis())
                }
            }
            broadcastToApp(AirPodsNotifications.AIRPODS_L2CAP_CONNECTED)
            aacpManager.sendPacket(aacpManager.createHandshakePacket())
            aacpManager.sendSetFeatureFlagsPacket()
            aacpManager.sendNotificationRequest()
            requestSleepTimerDelivery()
            val bothKeys = (AACPManager.Companion.ProximityKeyType.IRK.value +
                AACPManager.Companion.ProximityKeyType.ENC_KEY.value).toByte()
            aacpManager.sendRequestProximityKeys(bothKeys)

            val readerJob = serviceScope.launch {
                var startupSequence: Job? = null
                try {
                    // Drain incoming replies immediately while the spaced startup requests run.
                    startupSequence = launch startup@ {
                        delay(200)
                        if (!isCurrentConnection()) return@startup
                        aacpManager.sendPacket(aacpManager.createHandshakePacket())
                        delay(200)
                        if (!isCurrentConnection()) return@startup
                        aacpManager.sendSetFeatureFlagsPacket()
                        delay(200)
                        if (!isCurrentConnection()) return@startup
                        aacpManager.sendNotificationRequest()
                        delay(200)
                        if (!isCurrentConnection()) return@startup
                        aacpManager.sendSomePacketIDontKnowWhatItIs()
                        aacpManager.sendPacket(me.kavishdevar.librepods.bluetooth.RtBuddyHeadTracking.discoveryPacket())
                        delay(200)
                        if (!isCurrentConnection()) return@startup
                        aacpManager.sendRequestProximityKeys(bothKeys)
                        // Resume only an explicitly requested session for this exact peer. Settings
                        // discovery alone never enables head tracking or claims audio ownership.
                        val head = headTrackingSession.capture()
                        if (head.enabled && head.peer.equals(device.address, true)) enqueueHeadTrackingCommand(head)
                        if (handleIncomingCallOnceConnected) handleIncomingCall()
                        launch handshake@ {
                            delay(5000)
                            if (!isCurrentConnection()) return@handshake
                            aacpManager.sendPacket(aacpManager.createHandshakePacket())
                            aacpManager.sendSetFeatureFlagsPacket()
                            aacpManager.sendNotificationRequest()
                            aacpManager.sendRequestProximityKeys(AACPManager.Companion.ProximityKeyType.IRK.value)
                        }
                        broadcastToApp(AirPodsNotifications.AIRPODS_CONNECTED) { putExtra("device", device) }
                        setupStemActions()
                    }

                    val buffer = ByteArray(1024)
                    val received = observations?.let { ReceivedControlObservations(it, packetGeneration) }
                    while (isActive && isCurrentConnection() && connectedSocket.isConnected) {
                        val bytesRead = connectedSocket.inputStream.read(buffer)
                        val receivedAt = SystemClock.elapsedRealtime()
                        if (bytesRead == -1) break
                        if (bytesRead > 0 && isCurrentConnection()) {
                            packetSourceSocket.set(connectedSocket)
                            val diagnosticPacket = try {
                                received?.let {
                                    it.receivedAt = receivedAt
                                    receivedControlObservations.set(it)
                                    if (ownedControlObservations.get() === it.binding)
                                        it.binding.health?.let { ticket -> connectionHealth.controlPacket(ticket, receivedAt) }
                                }
                                aacpManager.receiveSocketPacket(buffer, bytesRead, packetGeneration) {
                                    isCurrentConnection() && isCurrentControlSocket(connectedSocket)
                                }
                            } finally {
                                packetSourceSocket.remove()
                                receivedControlObservations.remove()
                            }
                            if (diagnosticPacket != null) logPacket(diagnosticPacket, "AirPods")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isCurrentConnection()) Log.w(TAG, "Error reading Bluetooth data", e)
                } finally {
                    startupSequence?.cancel()
                    closeAttempt(notifyDisconnect = true)
                }
            }
            // Also covers cancellation before the coroutine body ever starts.
            readerJob.invokeOnCompletion { closeAttempt() }
            handedToReader = true

            serviceScope.launch {
                // Unknown models get a short discovery window. AACP is already receiving
                // device information, so an AirPods 5 reply can avoid opening ATT at all.
                if (airpodsInstance == null) delay(1000)
                if (!isCurrentConnection() || !isCurrentControlSocket(connectedSocket)) return@launch
                val model = airpodsInstance?.model
                if (!shouldOpenAttChannel(model)) return@launch
                val attSocket = connectOptionalChannel(attempt, timeoutMillis = 5000,
                    connect = { resources ->
                        resources.track(createBluetoothSocket(adapter, device,
                            ParcelUuid.fromString("00000000-0000-0000-0000-000000000000"), 31)).also { it.connect() }
                    },
                    publish = { attached ->
                        synchronized(BluetoothConnectionManager) {
                            if (!isActive || !isCurrentConnection() || !isCurrentControlSocket(connectedSocket)) false
                            else {
                                pendingAttSocket.set(attached)
                                BluetoothConnectionManager.attSocket = attached
                                ownedAttSocket.set(attached)
                                true
                            }
                        }
                    },
                    onError = { if (isCurrentConnection()) Log.w(TAG, "Optional ATT connection failed; AACP remains active", it) }
                ) ?: return@launch
                if (!isCurrentConnection() || BluetoothConnectionManager.attSocket !== attSocket) {
                    runCatching { attSocket.close() }
                    return@launch
                }
                if (!attManager.startReader(attSocket)) {
                    runCatching { attSocket.close() }
                    synchronized(BluetoothConnectionManager) { unpublishSockets(null, attSocket) }
                    return@launch
                }
                if (!isCurrentConnection() || BluetoothConnectionManager.attSocket !== attSocket) return@launch
                broadcastToApp(AirPodsNotifications.AIRPODS_ATT_CONNECTED)
                for (handle in ATTHandles.entries) {
                    if (!isActive || !isCurrentConnection() || BluetoothConnectionManager.attSocket !== attSocket) break
                    attManager.readCharacteristic(handle)
                }
            }
        } catch (e: Exception) {
            if (connectionAttempts.isCurrent(connection) && e !is CancellationException) {
                Log.d(TAG, "<LogCollector:Complete:Failed> Socket not connected, ${e.message}")
                val reason = if (attempt.isClosed) "Bluetooth socket connection timed out" else e.localizedMessage
                if (manual) sendToast("Couldn't connect to socket: $reason")
            }
        } finally {
            connectionPhaseFinished.set(true)
            timeoutJob?.cancel()
            if (!handedToReader) closeAttempt(notifyDisconnect = true)
        }
    }

    /** Called by the retiring connection while holding the publication lock. */
    private fun finishControlDisconnection() {
        device = null
        aacpManager.disconnected()
        updateNotificationContent(false)
        val retiredSession = aacpManager.captureDeviceSession()
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (aacpManager.isCurrentDeviceSession(retiredSession) &&
                BluetoothConnectionManager.aacpSocket?.isConnected != true) dismissPopup()
        }
        // Observers need this notice; service state was already retired synchronously.
        sendBroadcast(Intent(AirPodsNotifications.AIRPODS_DISCONNECTED).setPackage(packageName))
    }

    /** Hold the publication lock so a late cleanup cannot retire a replacement socket. */
    private fun unpublishSockets(control: BluetoothSocket?, att: BluetoothSocket?, notifyDisconnect: Boolean = false) {
        if (control != null && BluetoothConnectionManager.aacpSocket === control) {
            BluetoothConnectionManager.aacpSocket = null
            retireControlObservations(control)
            if (notifyDisconnect && !serviceResources.isClosed) finishControlDisconnection()
        }
        if (att != null && BluetoothConnectionManager.attSocket === att) BluetoothConnectionManager.attSocket = null
    }

    /** Called under the publication lock. */
    private fun retireControlObservations(socket: BluetoothSocket) {
        val observations = ownedControlObservations.get() ?: return
        if (observations.socket === socket) ownedControlObservations.getAndSet(null)?.close()
    }

    fun disconnectForCD() {
        revokeAudioRestore(ownershipLost = true)
        val socket = synchronized(BluetoothConnectionManager) {
            BluetoothConnectionManager.aacpSocket?.also(::retireControlObservations)
        }
        socket?.close()
        MediaController.pausedWhileTakingOver = false
        Log.d(TAG, "Disconnected from AirPods, showing island.")
        showIsland(
            this,
            connectedEarbudLevel(),
            IslandType.MOVED_TO_REMOTE
        )
        pauseConnectedProfile(BluetoothProfile.A2DP)
    }

    private fun pauseConnectedProfile(profile: Int) {
        withAudioProfile(this, profile, AudioProfileAction.PAUSE) { proxy ->
            if (proxy.connectedDevices.isNotEmpty() && isCurrentProfileAction()) MediaController.sendPause()
        }
    }

    fun disconnectAirPods() {
        if (serviceResources.isClosed || ServiceManager.getService() !== this) return
        revokeAudioRestore()
        connectionAttempts.cancel()
        val retiredDevice: BluetoothDevice?
        val (retiredControl, retiredAtt) = synchronized(BluetoothConnectionManager) {
            val control = BluetoothConnectionManager.aacpSocket
            val att = BluetoothConnectionManager.attSocket
            if (control == null && att == null) return
            retiredDevice = device
            // Revoke the old reader and writes before close can unblock them.
            unpublishSockets(control, att)
            finishControlDisconnection()
            control to att
        }
        retiredAtt?.let { attManager.detachReader(it) }
        closeRetiredSockets(retiredControl, retiredAtt)
        if (canSetAudioPolicy(BluetoothProfile.A2DP)) {
            pauseConnectedProfile(BluetoothProfile.A2DP)
            try {
                val currentDevice = retiredDevice
                if (currentDevice != null) {
                    if (Build.VERSION.SDK_INT >= 37) {
                        currentDevice.disconnect()
                    } else {
                        // Older privileged builds may expose this as a hidden API.
                        // Reflection is best-effort; failures are handled below.
                        BluetoothDevice::class.java.getMethod("disconnect").invoke(currentDevice)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "device.disconnect() failed, $e")
            }
        }
        if (canSetAudioPolicy(BluetoothProfile.HEADSET)) pauseConnectedProfile(BluetoothProfile.HEADSET)
        Log.d(TAG, "Disconnected AirPods upon user request")
    }

    private fun closeRetiredSockets(control: BluetoothSocket?, att: BluetoothSocket?) {
        // The references were revoked synchronously. Cleanup must survive service
        // cancellation and must never look up (or close) a replacement connection.
        CoroutineScope(NonCancellable + Dispatchers.IO).launch {
            for (socket in listOfNotNull(control, att).distinct()) {
                try { socket.close() }
                catch (error: Exception) { Log.w(TAG, "Retired Bluetooth socket close failed", error) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun retireControlForChangedPeer() {
        if (serviceResources.isClosed) return
        val (retiredControl, retiredAtt) = synchronized(BluetoothConnectionManager) {
            val control = BluetoothConnectionManager.aacpSocket ?: return
            val selected = me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")
            val peer = if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
                me.kavishdevar.librepods.data.batteryHistoryIdentity(control.remoteDevice.address) else null
            if (peer != null && peer == selected) return
            val att = BluetoothConnectionManager.attSocket
            unpublishSockets(control, att)
            finishControlDisconnection()
            control to att
        }
        // Both sockets still belong to their tracked connection scope if cancellation
        // happens before this worker starts. Existing Bluetooth audio is left playing.
        serviceScope.launch {
            retiredAtt?.let { attManager.stopReader(it) }
            runCatching { retiredControl.close() }
        }
    }

    val earDetectionNotification = AirPodsNotifications.EarDetection()
    val ancNotification = AirPodsNotifications.ANC()
    val batteryNotification = AirPodsNotifications.BatteryNotification()
    val conversationAwarenessNotification =
        AirPodsNotifications.ConversationalAwarenessNotification()

    fun getBattery(): List<Battery> = batteryNotification.getBattery()
    fun getANC(): Int = ancNotification.status

    private fun withAudioProfile(
        context: Context, requestedProfile: Int, purpose: AudioProfileAction,
        onComplete: () -> Unit = {}, canEnqueue: () -> Boolean = { true }, action: (BluetoothProfile) -> Unit
    ) {
        val offered = profileRequests.offer(requestedProfile, purpose,
            AudioProfileRequest(takeoverGeneration.get(), action, onComplete), canEnqueue) ?: return
        if (offered.acquire) acquireAudioProfile(context.applicationContext, offered.ticket)
    }

    private fun acquireAudioProfile(context: Context, ticket: PendingProfileRequests.Ticket<Int>) {
        serviceScope.launch {
            try {
                if (serviceResources.isClosed || !profileRequests.contains(ticket)) {
                    profileRequests.rejected(ticket)
                    return@launch
                }
                val adapter = context.getSystemService(BluetoothManager::class.java).adapter
                if (adapter == null) { profileRequests.rejected(ticket); return@launch }
                val recipient = PendingAudioProfileRecipient(this@AirPodsService, ticket)
                val offered = pendingAudioProfiles.offer(ticket.profile, recipient) { recipient.currentOwner() != null }
                if (offered == null) recipient.reject()
                else {
                    offered.previous?.takeUnless { it.owner.get() === this@AirPodsService && it.ticket == ticket }?.reject()
                    if (offered.acquire) beginAudioProfileAcquisition(context, adapter, offered.ticket)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                profileRequests.rejected(ticket)
                Log.w(TAG, "Audio profile acquisition failed", error)
            }
        }.invokeOnCompletion { error ->
            // A cancelled scope can prevent even the first line of the coroutine running.
            if (error != null) profileRequests.rejected(ticket)
        }
    }

    // A framework listener may wait while Bluetooth is off. It must not retain the service,
    // pending actions or a service Context. Only the service-owned queue holds those actions.
    private class WeakAudioProfileListener(
        private val context: Context, private val adapter: BluetoothAdapter,
        private val acquisition: PendingAcquisitions.Ticket<Int>
    ) : BluetoothProfile.ServiceListener {
        private var delivered = false
        private var proxy = java.lang.ref.WeakReference<BluetoothProfile>(null)
        override fun onServiceConnected(profile: Int, value: BluetoothProfile) {
            val first = synchronized(this) {
                if (delivered) {
                    if (proxy.get() === value) return
                    false
                } else {
                    delivered = true
                    proxy = java.lang.ref.WeakReference(value)
                    true
                }
            }
            val recipient = if (first) pendingAudioProfiles.take(acquisition) else null
            val service = recipient?.currentOwner()
            if (recipient != null && service != null) {
                service.acceptAudioProfile(adapter, recipient.ticket, profile, value, acquisition, context)
            } else closeOrphan(context, adapter, acquisition.key, value, acquisition.takeIf { recipient != null })
        }
        override fun onServiceDisconnected(profile: Int) {}
        companion object {
            fun closeOrphan(context: Context, adapter: BluetoothAdapter, profile: Int, proxy: BluetoothProfile,
                            acquisition: PendingAcquisitions.Ticket<Int>? = null) {
                CoroutineScope(NonCancellable + Dispatchers.IO).launch {
                    try { adapter.closeProfileProxy(profile, proxy) }
                    catch (error: Exception) { Log.w(TAG, "Could not release late audio profile", error) }
                    finally { if (acquisition != null) completeAudioProfileAcquisition(context, adapter, acquisition) }
                }
            }
        }
    }

    private fun acceptAudioProfile(
        adapter: BluetoothAdapter, ticket: PendingProfileRequests.Ticket<Int>, profile: Int, proxy: BluetoothProfile,
        acquisition: PendingAcquisitions.Ticket<Int>, context: Context
    ) {
        val requests = profileRequests.take(ticket)
        if (requests == null) { WeakAudioProfileListener.closeOrphan(context, adapter, ticket.profile, proxy, acquisition); return }
        lateinit var operation: AsyncResourceOperation<BluetoothProfile>
        operation = AsyncResourceOperation(proxy, Dispatchers.IO,
            release = { adapter.closeProfileProxy(ticket.profile, it) },
            onError = { Log.w(TAG, "Audio profile operation failed", it) },
            onFinished = {
                try {
                    // Also settles work cancelled before start, or after an earlier action.
                    requests.forEach { it.complete() }
                    serviceResources.release(operation)
                    profileRequests.finished(ticket)?.let { acquireAudioProfile(applicationContext, it) }
                } finally { completeAudioProfileAcquisition(context, adapter, acquisition) }
            })
        try {
            serviceResources.track(operation)
            operation.start(serviceScope, { profile == ticket.profile && profileRequests.contains(ticket) }) { value ->
                for (request in requests) {
                    val current = { !serviceResources.isClosed && profileRequests.contains(ticket) &&
                        request.generation == takeoverGeneration.get() }
                    if (!current()) { request.complete(); continue }
                    profileActionCurrent.set(current)
                    try { request.action(value) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { Log.w(TAG, "Audio profile action failed", error) }
                    finally { profileActionCurrent.remove(); request.complete() }
                }
            }
        } catch (_: java.util.concurrent.CancellationException) {
            // track() retires a late resource and schedules cleanup independently of the service.
        }
    }

    private fun isCurrentProfileAction(): Boolean = profileActionCurrent.get()?.invoke() != false

    @SuppressLint("MissingPermission")
    private fun audioOperationValid(
        target: BluetoothDevice, ticket: AudioProfileOwnership.Ticket, socket: BluetoothSocket?
    ): Boolean = !serviceResources.isClosed && target.address.equals(macAddress, ignoreCase = true) &&
        ((socket == null && ticket.operation == AudioProfileOwnership.Operation.EXPLICIT_CONNECT) ||
            (socket != null && isCurrentControlSocket(socket)))

    private fun Context.canSetAudioPolicy(profile: Int): Boolean {
        val permission = if (profile == BluetoothProfile.A2DP) Manifest.permission.BLUETOOTH_PRIVILEGED
            else Manifest.permission.MODIFY_PHONE_STATE
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun BluetoothProfile.setAudioPolicy(target: BluetoothDevice, policy: Int): Boolean =
        javaClass.getMethod("setConnectionPolicy", BluetoothDevice::class.java, Int::class.java)
            .invoke(this, target, policy) == true

    fun disconnectAudio(context: Context, device: BluetoothDevice?, restorable: Boolean = false) {
        val target = device ?: return
        val ticket = audioProfileOwnership.beginRelease(target.address, restorable) ?: return
        val socket = BluetoothConnectionManager.aacpSocket
        serviceScope.launch(Dispatchers.Main.immediate) { clearStaleA2dpConnectionReceiver() }
        fun valid() = isCurrentProfileAction() && audioOperationValid(target, ticket, socket)
        for (profile in ticket.profiles) {
            if (!canSetAudioPolicy(profile)) continue
            withAudioProfile(context, profile, AudioProfileAction.POLICY,
                canEnqueue = { audioProfileOwnership.isCurrent(ticket) }) { proxy ->
                audioProfileOwnership.withCurrent(ticket, profile, { audioOperationValid(target, ticket, socket) }) {
                    if (observedProfileConnectionState(proxy, target, profile) == BluetoothProfile.STATE_CONNECTED && valid()) {
                        audioProfileOwnership.applyReleasePolicy(ticket, profile, ::valid) { proxy.setAudioPolicy(target, 0) }
                    }
                }
            }
        }
    }

    fun connectAudio(context: Context, device: BluetoothDevice?) {
        val target = device ?: return
        val ticket = audioProfileOwnership.beginExplicitConnect(target.address)
        connectAudioProfiles(context, target, ticket, socket = null, playWhenConnected = false)
    }

    private fun connectAudioProfiles(
        context: Context, target: BluetoothDevice, ticket: AudioProfileOwnership.Ticket,
        socket: BluetoothSocket?, playWhenConnected: Boolean, canConnect: () -> Boolean = { true }
    ) {
        fun valid() = isCurrentProfileAction() && canConnect() && audioOperationValid(target, ticket, socket)
        fun current() = audioProfileOwnership.isCurrent(ticket) && valid()

        audioConnectDeadline.start(ticket)
        try {
            if (ticket.operation == AudioProfileOwnership.Operation.EXPLICIT_CONNECT)
                serviceScope.launch(Dispatchers.Main.immediate) { clearStaleA2dpConnectionReceiver() }
            for (profile in ticket.profiles) {
                val canSetPolicy = context.canSetAudioPolicy(profile)
                if (profile == BluetoothProfile.HEADSET && !canSetPolicy) {
                    audioConnectDeadline.complete(ticket, profile)
                    continue
                }
                withAudioProfile(context, profile, AudioProfileAction.POLICY,
                    onComplete = { audioConnectDeadline.complete(ticket, profile) },
                    canEnqueue = { audioProfileOwnership.isCurrent(ticket) }) { proxy ->
                    var explicitMediaConnected = false
                    var enteredOperation = false
                    audioProfileOwnership.withCurrent(ticket, profile, ::valid) operation@ {
                        enteredOperation = true
                        // Never undo a released policy after the permission needed to restore it was revoked.
                        if (profile in ticket.releasedProfiles && !canSetPolicy) return@operation
                        if (canSetPolicy) {
                            if (proxy.setAudioPolicy(target, 100)) audioProfileOwnership.recordRestored(ticket, profile)
                            else if (ticket.operation == AudioProfileOwnership.Operation.RESTORE) return@operation
                        }
                        if (!current()) return@operation
                        val receiver = if (playWhenConnected && profile == BluetoothProfile.A2DP && socket != null)
                            registerA2dpConnectionReceiver(target, ticket, socket) else null
                        try {
                            val accepted = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(proxy, target) == true
                            if (current() && accepted) {
                                if (profile !in ticket.releasedProfiles) audioProfileOwnership.recordRestored(ticket, profile)
                                explicitMediaConnected = profile == BluetoothProfile.A2DP &&
                                    ticket.operation == AudioProfileOwnership.Operation.EXPLICIT_CONNECT
                            } else if (receiver != null) clearA2dpConnectionReceiver(receiver)
                        } catch (e: Exception) {
                            if (receiver != null) clearA2dpConnectionReceiver(receiver)
                            throw e
                        }
                    }
                    // A returning wearer can queue behind a policy write that is later rejected.
                    // Resume an existing local profile without granting or attempting a connection.
                    if (!enteredOperation && playWhenConnected && profile == BluetoothProfile.A2DP &&
                        ticket.operation == AudioProfileOwnership.Operation.RESTORE && current() &&
                        observedProfileConnectionState(proxy, target, profile) == BluetoothProfile.STATE_CONNECTED && current()) MediaController.sendPlay()
                    // MediaController may call takeOver while holding its own lock. Keep its lock
                    // outside the profile policy transaction to avoid an inverse lock order.
                    if (explicitMediaConnected && isCurrentProfileAction() && audioProfileOwnership.isCurrent(ticket) && canConnect() &&
                        !serviceResources.isClosed && MediaController.pausedWhileTakingOver) MediaController.sendPlay()
                }
            }
        } catch (error: Exception) {
            audioConnectDeadline.abandon(ticket)
            throw error
        }
    }

    fun setName(name: String) {
        requestRename(name, me.kavishdevar.librepods.data.batteryHistoryIdentity(macAddress))
    }

    internal fun requestRename(name: String, expectedPeer: String?): Boolean {
        if (serviceResources.isClosed || !::sharedPreferences.isInitialized ||
            me.kavishdevar.librepods.data.airPodsNameProblem(name) != null || expectedPeer == null ||
            expectedPeer != me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")) return false
        val socket = BluetoothConnectionManager.aacpSocket ?: return false
        if (!isCurrentControlSocket(socket)) return false
        val offered = RenameRequest(expectedPeer, name, socket, aacpManager.captureDeviceSession(),
            device?.takeIf { me.kavishdevar.librepods.data.batteryHistoryIdentity(it.address) == expectedPeer })
        val request = synchronized(renameBindingLock) {
            desiredRename?.takeIf { it == offered } ?: offered.also { desiredRename = it; appliedRename = null }
        }
        if (!renameRequestCurrent(request)) return false
        if (appliedRename === request) return true
        return renameCommands.offer(Unit, request)
    }

    private fun renameRequestCurrent(request: RenameRequest): Boolean =
        !serviceResources.isClosed && !renameCommands.isClosed && ServiceManager.getService() === this &&
            desiredRename === request && aacpManager.isCurrentDeviceSession(request.deviceSession) &&
            request.peer == me.kavishdevar.librepods.data.batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "") &&
            isCurrentControlSocket(request.socket)

    private fun writeRenameRequest(request: RenameRequest) {
        if (!renameRequestCurrent(request) || appliedRename === request) return
        val packet = aacpManager.createFramedRenamePacket(request.name)
        if (!aacpManager.sendPacket(packet, request.socket) { renameRequestCurrent(request) } || !renameRequestCurrent(request)) return
        try {
            request.target?.let {
                val status = it.setAlias(request.name)
                if (status != android.bluetooth.BluetoothStatusCodes.SUCCESS) Log.w(TAG, "Bluetooth alias update returned $status")
            }
        } catch (error: Exception) { Log.w(TAG, "Bluetooth alias update failed", error) }
        synchronized(renameBindingLock) {
            if (!renameRequestCurrent(request)) return
            appliedRename = request
        }
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (!renameRequestCurrent(request)) return@launch
            try {
                // Publish after checking selection on Main; output and alias calls stay on IO.
                config.deviceName = request.name
                sharedPreferences.edit { putString("name", request.name) }
            } catch (error: Exception) { Log.w(TAG, "Rename display update failed", error) }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        notificationLease?.close()
        notificationLease = null
        synchronized(renameBindingLock) { desiredRename = null; appliedRename = null }
        if (::batteryHistory.isInitialized) { batteryHistory.flush(); batteryHistory.close() }
        takeoverGeneration.incrementAndGet()
        manualConnectionGeneration.incrementAndGet()
        audioProfileOwnership.revoke()
        cameraGeneration.incrementAndGet()
        cameraActive = false
        appliedHeadTrackingRequest = null
        headTrackingStartup.clear()
        headTrackingSession.close()
        updateBleScanning(false)
        serviceResources.close()
        val retiredControl = ownedControlSocket.getAndSet(null)
        val retiredAtt = ownedAttSocket.getAndSet(null)
        synchronized(BluetoothConnectionManager) {
            unpublishSockets(retiredControl, retiredAtt)
            ownedControlObservations.getAndSet(null)?.close()
            if (::batterySessionLease.isInitialized) batterySessionLease.close()
            connectionHealth.close()
        }
        val retiredReader = attManager.detachReader()
        closeRetiredSockets(retiredControl, retiredAtt)
        if (retiredReader != null && retiredReader !== retiredAtt) closeRetiredSockets(null, retiredReader)
        serviceScope.cancel()
        if (::aacpManager.isInitialized) aacpManager.disconnected()
        localMacLookupFinished.countDown()
        gestureDetector?.release()
        MediaController.release(this)
        popupGeneration.incrementAndGet()
        popupShown = false
        popupWindow?.close()
        popupWindow = null
        islandWindow?.close()
        islandWindow = null
        if (ServiceManager.getService() === this) ServiceManager.setService(null)
        // History belongs to the process; retiring a service must not clear its successor.
        synchronized(inMemoryLogs) { packetLogFormatter.clear() }
        clearA2dpConnectionReceiver()
        showIslandReceiver?.let { runCatching { unregisterReceiver(it) } }
        showIslandReceiver = null
        if (phoneBatteryReceiverRegistered) {
            runCatching { unregisterReceiver(phoneBatteryReceiver) }
            phoneBatteryReceiverRegistered = false
        }
        Log.d(TAG, "Service stopped is being destroyed for some reason!")

        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this)

        fun cleanup(action: () -> Unit) {
            try { action() } catch (error: Exception) { error.printStackTrace() }
        }
        cleanup { unregisterReceiver(bluetoothReceiver) }
        cleanup { unregisterReceiver(externalBroadcastReceiver) }
        cleanup { unregisterReceiver(connectionReceiver) }
        if (::batteryHistory.isInitialized && ServiceManager.getService() == null) {
            // A manifest receiver keeps its short background publication alive after
            // this service retires, without constructing views or querying hosts on Main.
            BatteryWidget.requestRefresh(this)
            NoiseControlWidget.requestRefresh(this)
        }
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.unregisterTelephonyCallback(phoneStateListener)
        }
//        isConnectedLocally = false
//        CrossDevice.isAvailable = true
        super.onDestroy()
    }

    val isHeadTrackingActive: Boolean get() = headTrackingSession.capture().enabled

    private fun selectedHeadTrackingPeer() = me.kavishdevar.librepods.data.batteryHistoryIdentity(
        sharedPreferences.getString("mac_address", "") ?: "")

    fun startHeadTracking() {
        headTrackingSession.request(true, selectedHeadTrackingPeer())?.let(::applyHeadTrackingDesired)
    }

    fun stopHeadTracking() {
        headTrackingSession.request(false, selectedHeadTrackingPeer())?.let(::applyHeadTrackingDesired)
    }

    internal fun acquireHeadTracking(consumer: HeadTrackingSession.Consumer): Closeable? {
        if (serviceResources.isClosed) return null
        val peer = selectedHeadTrackingPeer() ?: return null
        val lease = headTrackingSession.acquire(consumer, peer) ?: return null
        applyHeadTrackingDesired(headTrackingSession.capture())
        val closed = AtomicBoolean()
        return Closeable {
            if (closed.compareAndSet(false, true)) headTrackingSession.release(lease)?.let(::applyHeadTrackingDesired)
        }
    }

    private fun applyHeadTrackingDesired(ticket: HeadTrackingSession.Ticket) {
        if (serviceResources.isClosed || !headTrackingSession.isCurrent(ticket)) return
        if (!ticket.enabled) synchronized(headTrackingBindingLock) {
            headTrackingStartupJob?.cancel()
            headTrackingStartupJob = null
            headTrackingStartup.clear()
        }
        val alreadyApplied = synchronized(headTrackingBindingLock) {
            val applied = appliedHeadTrackingRequest
            if (applied != null && applied.ticket == ticket &&
                applied.preferredAlternate == sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true) &&
                headTrackingRequestCurrent(applied) &&
                (!ticket.enabled || headTrackingStatus.value != HeadTrackingStatus.UNAVAILABLE)) true
            else false
        }
        if (alreadyApplied) return
        if (ticket.enabled && aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)
                ?.value?.firstOrNull()?.toInt() != 1) takeOver("call", startHeadTrackingAgain = true)
        enqueueHeadTrackingCommand(ticket)
    }

    private fun enqueueHeadTrackingCommand(ticket: HeadTrackingSession.Ticket, restart: Boolean = false) {
        if (!headTrackingSession.isCurrent(ticket) || serviceResources.isClosed) return
        val applied = appliedHeadTrackingRequest
        if (!restart && applied != null && applied.ticket == ticket &&
            applied.preferredAlternate == sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true) &&
            headTrackingRequestCurrent(applied) &&
            (!ticket.enabled || headTrackingStatus.value != HeadTrackingStatus.UNAVAILABLE)) return
        val socket = BluetoothConnectionManager.aacpSocket
        if (socket == null || !isCurrentControlSocket(socket)) {
            headTrackingStartup.clear(if (ticket.enabled) HeadTrackingStatus.UNAVAILABLE else HeadTrackingStatus.INACTIVE)
            return
        }
        val preferred = sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true)
        // Use the matching stop packet after a successful automatic fallback. A restart
        // on the same link also keeps the working variant instead of reselecting it.
        val alternate = applied?.takeIf {
            it.socket === socket && it.ticket.peer == ticket.peer && it.preferredAlternate == preferred &&
                aacpManager.isCurrentDeviceSession(it.deviceSession)
        }?.alternate ?: preferred
        val request = HeadTrackingRequest(ticket, socket, aacpManager.captureDeviceSession(),
            headTrackingAttempts.incrementAndGet(), preferred, alternate, motionService = aacpManager.headTrackingService)
        headTrackingCommands.offerIf(Unit, request) { headTrackingRequestCurrent(request) }
    }

    private fun headTrackingRequestCurrent(request: HeadTrackingRequest): Boolean =
        !serviceResources.isClosed && !headTrackingCommands.isClosed && ServiceManager.getService() === this &&
            // Audio ownership notifications may revoke media restore without ending this sensor lease.
            headTrackingSession.isCurrent(request.ticket) &&
            request.preferredAlternate == sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true) &&
            request.ticket.peer != null && request.ticket.peer == me.kavishdevar.librepods.data.batteryHistoryIdentity(
                sharedPreferences.getString("mac_address", "") ?: "") &&
            aacpManager.isCurrentDeviceSession(request.deviceSession) && isCurrentControlSocket(request.socket) &&
            // Discovery can replace a pending START, but must not discard its captured STOP.
            (!request.ticket.enabled || request.motionService == aacpManager.headTrackingService)

    private fun writeHeadTrackingRequest(request: HeadTrackingRequest) {
        if (!headTrackingRequestCurrent(request)) return
        if (appliedHeadTrackingRequest == request) return
        if (request.retryOf != null && (appliedHeadTrackingRequest?.attempt != request.retryOf ||
                headTrackingStatus.value == HeadTrackingStatus.RECEIVING)) return
        val packet = request.motionService?.let {
            me.kavishdevar.librepods.bluetooth.RtBuddyHeadTracking.settingPacket(it, request.ticket.enabled)
        } ?: aacpManager.createFramedHeadTrackingPacket(request.ticket.enabled, request.alternate)
        val sent = aacpManager.sendPacket(packet, request.socket) { headTrackingRequestCurrent(request) }
        if (!sent) {
            if (headTrackingRequestCurrent(request)) {
                if (request.ticket.enabled) headTrackingStartup.failed() else headTrackingStartup.clear()
            }
            return
        }
        if (!headTrackingRequestCurrent(request)) return
        // This short publication lock never covers socket output. Joining a consumer
        // cannot clear a successful publication between its check and assignment.
        synchronized(headTrackingBindingLock) {
            if (!headTrackingRequestCurrent(request)) return
            if (request.ticket.enabled) HeadTracking.reset()
            appliedHeadTrackingRequest = request
            headTrackingStartupJob?.cancel()
            headTrackingStartupJob = null
            if (!request.ticket.enabled) headTrackingStartup.clear()
            else {
                headTrackingStartup.begin(request)
                headTrackingStartupJob = serviceScope.launch {
                    delay(2000)
                    synchronized(headTrackingBindingLock) {
                        if (appliedHeadTrackingRequest !== request || !headTrackingRequestCurrent(request)) return@launch
                        if (headTrackingStartup.timedOut(request, canRetry = request.retryOf == null)) {
                            Log.i(TAG, "No head tracking samples; trying the other start packet")
                            val retry = request.copy(attempt = headTrackingAttempts.incrementAndGet(),
                                alternate = !request.alternate, retryOf = request.attempt)
                            headTrackingCommands.offerIf(Unit, retry) { headTrackingRequestCurrent(retry) }
                        } else if (headTrackingStatus.value == HeadTrackingStatus.UNAVAILABLE) {
                            Log.w(TAG, "Neither head tracking start packet produced sensor samples")
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun reconnectFromSavedMac() {
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        device = bluetoothAdapter.bondedDevices.find {
            it.address == macAddress
        }
        val targetDevice = device ?: return
        val generation = manualConnectionGeneration.get()
        val current = {
            !serviceResources.isClosed && generation == manualConnectionGeneration.get() &&
                targetDevice.address.equals(macAddress, ignoreCase = true)
        }
        Log.d(TAG, "connecting to $macAddress")
        enqueueSocketConnection(bluetoothAdapter, targetDevice, manual = true, canConnect = current) {
            // Preserve manual audio reconnect after a control-channel failure, while a
            // disconnect or selection change revokes this delayed routing request.
            if (!current()) return@enqueueSocketConnection
            val ticket = audioProfileOwnership.beginExplicitConnectIfSelected(targetDevice.address, current)
                ?: return@enqueueSocketConnection
            connectAudioProfiles(this@AirPodsService, targetDevice, ticket, socket = null,
                playWhenConnected = false, canConnect = current)
        }
    }
}

private fun Int.dpToPx(): Int {
    val density = Resources.getSystem().displayMetrics.density
    return (this * density).toInt()
}

fun getNextMode(currentMode: Int, configByte: Int, offmodeEnabled: Boolean): Int {
    val enabledModes = buildList {
        if ((configByte and 0x01) != 0 && offmodeEnabled) add(1)
        if ((configByte and 0x04) != 0) add(3)
        if ((configByte and 0x08) != 0) add(4)
        if ((configByte and 0x02) != 0) add(2)
    }
    Log.d(TAG, "currentMode: $currentMode, config: ${configByte.toString(2)}")

    if (enabledModes.isEmpty()) return currentMode

    val currentIndex = enabledModes.indexOf(currentMode)
    val nextIndex = if (currentIndex == -1) 0 else (currentIndex + 1) % enabledModes.size

    return enabledModes[nextIndex]
}
