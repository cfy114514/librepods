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

package me.kavishdevar.librepods.presentation.viewmodel

import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.widget.Toast
import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.billing.entitlementChanges
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.bluetooth.ATTCCCDHandles
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.bluetooth.ATTManagerv2
import me.kavishdevar.librepods.bluetooth.BluetoothConnectionManager
import me.kavishdevar.librepods.data.AirPodsInstance
import me.kavishdevar.librepods.data.AirPodsModels
import me.kavishdevar.librepods.data.AirPodsStatusUpdates
import me.kavishdevar.librepods.data.BroadcastUpdates
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.editSettings
import me.kavishdevar.librepods.data.temporaryPremiumMigration
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.CustomEq
import me.kavishdevar.librepods.data.StemAction
import me.kavishdevar.librepods.data.RemoteXposedPreferences
import me.kavishdevar.librepods.data.SceneApplyState
import me.kavishdevar.librepods.data.SceneCommand
import me.kavishdevar.librepods.data.SceneContext
import me.kavishdevar.librepods.data.ScenePresetController
import me.kavishdevar.librepods.data.ScenePresetId
import me.kavishdevar.librepods.data.SceneSetting
import me.kavishdevar.librepods.data.batteryHistoryIdentity
import me.kavishdevar.librepods.data.scenePresetPlans
import me.kavishdevar.librepods.data.sceneSettingSupported
import me.kavishdevar.librepods.services.AirPodsService
import me.kavishdevar.librepods.services.HeadTrackingStatus
import me.kavishdevar.librepods.services.ServiceManager
import me.kavishdevar.librepods.utils.KeyedWorkSession
import me.kavishdevar.librepods.utils.InteractiveCommandQueue
import java.io.Closeable

private val observedDeviceControls = listOf(
    ControlCommandIdentifiers.MIC_MODE,
    ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL,
    ControlCommandIdentifiers.CLICK_HOLD_INTERVAL,
    ControlCommandIdentifiers.LISTENING_MODE_CONFIGS,
    ControlCommandIdentifiers.ONE_BUD_ANC_MODE,
    ControlCommandIdentifiers.LISTENING_MODE,
    ControlCommandIdentifiers.AUTO_ANSWER_MODE,
    ControlCommandIdentifiers.CHIME_VOLUME,
    ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL,
    ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG,
    ControlCommandIdentifiers.VOLUME_SWIPE_MODE,
    ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG,
    ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG,
    ControlCommandIdentifiers.HEARING_AID,
    ControlCommandIdentifiers.AUTO_ANC_STRENGTH,
    ControlCommandIdentifiers.HPS_GAIN_SWIPE,
    ControlCommandIdentifiers.HEARING_ASSIST_CONFIG,
    ControlCommandIdentifiers.ALLOW_OFF_OPTION,
    ControlCommandIdentifiers.STEM_CONFIG,
    ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG,
    ControlCommandIdentifiers.ALLOW_AUTO_CONNECT,
    ControlCommandIdentifiers.EAR_DETECTION_CONFIG,
    ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG,
    ControlCommandIdentifiers.OWNS_CONNECTION,
    ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
    ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE
)

@Suppress("ArrayInDataClass")
data class AirPodsUiState(
    val deviceName: String = "AirPods",
    val selectedPeer: String? = null,
    val selectedPeerVersion: Long = 0,
    val serviceBindingId: Long = 0,

    val isLocallyConnected: Boolean = false,
    val canApplyScenePresets: Boolean = false,

    val device: AirPodsInstance? = null,
    val demo: Boolean = false,

    val controlStates: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
    val offListeningMode: Boolean = true,

    val battery: List<Battery> = emptyList(),

    val headTrackingActive: Boolean = false,
    val headTrackingPeer: String? = null,
    val headTrackingStatus: HeadTrackingStatus = HeadTrackingStatus.INACTIVE,
    val headGesturesEnabled: Boolean = true,

    val automaticEarDetectionEnabled: Boolean = true,
    val automaticConnectionEnabled: Boolean = true,

    val leftAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,
    val rightAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,

    val loudSoundReductionEnabled: Boolean = false,
    val transparencyData: ByteArray = byteArrayOf(),
    val hearingAidData: ByteArray = byteArrayOf(),

    val isPremium: Boolean = false,
    val billingReady: Boolean = false,
    val vendorIdHook: Boolean = false,

    val dynamicEndOfCharge: Boolean = false,

    val connectionSuccessful: Boolean = false,
    val timeUntilFOSSPremiumExpiry: Long = 0L,

    val customEq: CustomEq = CustomEq(1, 50, 50, 50) // disabled
) {
    val capabilities get() = device?.model?.capabilities.orEmpty()
    val pairedModel get() = if (demo) null else device?.model
}

private fun AirPodsUiState.withControlValue(id: ControlCommandIdentifiers, value: ByteArray, fromDevice: Boolean) = copy(
    controlStates = controlStates + (id to value),
    dynamicEndOfCharge = if (fromDevice && id == ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE)
        value[0] == 1.toByte() else dynamicEndOfCharge
)

private val demoInstance = AirPodsInstance(
    name = "[DEMO] AirPods Pro",
    model = AirPodsModels.getModelByModelNumber("A3064")!!,
    actualModelNumber = "A3064",
    serialNumber = "JXF9Q94A40",
    leftSerialNumber = "L-DEMO",
    rightSerialNumber = "R-DEMO",
    version1 = "90.3388000000000000.1786",
    version2 = "90.3388000000000000.1786",
    version3 = "9441861",
)

val demoState = AirPodsUiState(
    deviceName = demoInstance.name,
    device = demoInstance,
    demo = true,

    isLocallyConnected = true,

    battery = listOf(
        Battery(BatteryComponent.LEFT, 80, BatteryStatus.OPTIMIZED_CHARGING),
        Battery(BatteryComponent.RIGHT, 18, BatteryStatus.CHARGING),
        Battery(BatteryComponent.CASE, 76, BatteryStatus.NOT_CHARGING)
    ),

    offListeningMode = false,

    headTrackingActive = true,

    rightAction = StemAction.DIGITAL_ASSISTANT,

    loudSoundReductionEnabled = true,

    isPremium = true,
    vendorIdHook = true,

    dynamicEndOfCharge = true,

    customEq = CustomEq(state = 2, low = 65, mid = 50, high = 70),

    controlStates = mapOf(
        ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG to byteArrayOf(0x01),
        ControlCommandIdentifiers.STEM_CONFIG to byteArrayOf(0x00),
        ControlCommandIdentifiers.CLICK_HOLD_INTERVAL to byteArrayOf(0x00),
        ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL to byteArrayOf(0x00),
        ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL to byteArrayOf(0x00),
        ControlCommandIdentifiers.VOLUME_SWIPE_MODE to byteArrayOf(0x01),
        ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG to byteArrayOf(0x00, 0x03),
        ControlCommandIdentifiers.CHIME_VOLUME to byteArrayOf(0x46, 0x50),
        ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG to byteArrayOf(0x01),
        ControlCommandIdentifiers.HEARING_AID to byteArrayOf(0x01, 0x02),
        ControlCommandIdentifiers.HPS_GAIN_SWIPE to byteArrayOf(0x01),
        ControlCommandIdentifiers.HEARING_ASSIST_CONFIG to byteArrayOf(0x02),
        ControlCommandIdentifiers.HRM_STATE to byteArrayOf(0x01),
        ControlCommandIdentifiers.AUTO_ANC_STRENGTH to byteArrayOf(0x45),
        ControlCommandIdentifiers.ONE_BUD_ANC_MODE to byteArrayOf(0x01),
        ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG to byteArrayOf(0x01),
        ControlCommandIdentifiers.PPE_TOGGLE_CONFIG to byteArrayOf(0x01),
        ControlCommandIdentifiers.PPE_CAP_LEVEL_CONFIG to byteArrayOf(0x52),
        ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE to byteArrayOf(0x01),
        ControlCommandIdentifiers.LISTENING_MODE to byteArrayOf(0x04)
    )
)

class AirPodsViewModel : ViewModel() {
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var appContext: Context
    private lateinit var service: AirPodsService
    private var nextServiceBindingId = 0L
    private var renamePeerIdentity: String? = null
    @Volatile private var renamePeerVersion = 0L
    private data class SettingWrite(val socket: BluetoothSocket, val packet: ByteArray,
        val deviceSession: Long, val settingsVersion: Long)
    private val settingsVersion = AtomicLong()
    private var controlWrites: KeyedWorkSession<Int, SettingWrite>? = null
    private class AttSettingWrite(val handle: ATTHandles, val value: ByteArray, val binding: AttBinding,
        val uiVersion: Long, val confirmed: AtomicBoolean = AtomicBoolean())
    private var attWrites: InteractiveCommandQueue<ATTHandles, AttSettingWrite>? = null
    private val attUiVersions = AtomicLongArray(ATTHandles.entries.size)
    private val attPendingWrites = AtomicReferenceArray<AttSettingWrite?>(ATTHandles.entries.size)
    private enum class AttRefreshKind { LOAD, NOTIFICATIONS }
    private data class AttBinding(val owner: AirPodsService, val reader: ATTManagerv2.ReaderLease,
        val deviceSession: Long, val settingsVersion: Long, val bindingId: Long) {
        fun sameReader(other: AttBinding): Boolean = reader.identity === other.reader.identity &&
            deviceSession == other.deviceSession && settingsVersion == other.settingsVersion
        fun sameContext(other: AttBinding): Boolean = owner === other.owner && sameReader(other) && bindingId == other.bindingId
    }
    private class AttRefreshRequest(val kind: AttRefreshKind, val binding: AttBinding,
        val versions: LongArray = LongArray(0), val pending: BooleanArray = BooleanArray(0)) {
        val finished = AtomicBoolean()
        val publishing = AtomicBoolean()
        @Volatile var subscribed = false
    }
    private var attRefreshes: InteractiveCommandQueue<AttRefreshKind, AttRefreshRequest>? = null
    private val attLoadRequest = AtomicReference<AttRefreshRequest?>()
    private val attSubscription = AtomicReference<AttRefreshRequest?>()
    private var customEqObserver: Closeable? = null
    private var attObserver: Closeable? = null
    private var preview: HeadPreview? = null
    private var headPreviewLease: Closeable? = null
    private var headPreviewStatusJob: Job? = null
    private var headPreviewStatusToken: Any? = null
    private val customEqWriteKey = 256
    private val sceneController = ScenePresetController()
    val sceneApplyState: StateFlow<SceneApplyState> = sceneController.state
    private var sceneReportObserver: Closeable? = null
    private var sceneTimeoutJob: Job? = null

    var isReady by mutableStateOf(false)
        private set

    fun init(service: AirPodsService, sharedPreferences: SharedPreferences, appContext: Context) {
        // The Activity can reconnect or be recreated while this ViewModel survives.
        // Keep one set of observers for a service, and release the old set on replacement.
        if (isReady && this.service === service) {
            if (!isDemoMode) {
                loadCurrentStatus()
                refreshAttConnection()
            }
            return
        }
        clearObservers()
        this.service = service
        this.sharedPreferences = sharedPreferences
        this.appContext = appContext
        val bindingId = ++nextServiceBindingId
        _uiState.update { it.copy(serviceBindingId = bindingId) }

        val owner = service
        lateinit var writer: KeyedWorkSession<Int, SettingWrite>
        writer = KeyedWorkSession(ControlCommandIdentifiers.entries.map { it.value.toInt() and 0xFF }.toSet() + customEqWriteKey,
            Dispatchers.IO, onError = { Log.w("AirPodsViewModel", "Setting write failed", it) }) { request ->
            owner.aacpManager.sendPacket(request.packet, request.socket) {
                !writer.isClosed && !isDemoMode && settingsVersion.get() == request.settingsVersion &&
                    owner.aacpManager.isCurrentDeviceSession(request.deviceSession) &&
                    ServiceManager.getService() === owner && owner.isCurrentControlSocket(request.socket)
            }
        }
        controlWrites = writer
        lateinit var attWriter: InteractiveCommandQueue<ATTHandles, AttSettingWrite>
        attWriter = InteractiveCommandQueue(ATTHandles.entries.toSet(), Dispatchers.IO,
            onError = { Log.w("AirPodsViewModel", "ATT setting write failed", it) }) { request, current ->
            val binding = request.binding
            request.confirmed.set(owner.attManager.writeCharacteristicIfCurrent(binding.reader, request.handle, request.value, canSend = {
                current() && !isDemoMode && settingsVersion.get() == binding.settingsVersion &&
                    service === owner && ServiceManager.getService() === owner &&
                    owner.aacpManager.isCurrentDeviceSession(binding.deviceSession) && owner.isCurrentAttSocket(binding.reader.socket)
            }))
        }
        attWrites = attWriter
        attRefreshes = InteractiveCommandQueue(AttRefreshKind.entries.toSet(), Dispatchers.IO,
            onError = { Log.w("AirPodsViewModel", "ATT refresh failed", it) }, write = ::performAttRefresh)

        observeBroadcasts()
        loadName()
        loadSharedPreferences()
        observeAACP()
        observeSceneReports()
        loadCurrentStatus()
        loadATT()
        observeATT()
        observeSharedPreferences()
        observeBilling()
        observeRemoteXposedPreferences()
        if (isDemoMode) activateDemoMode()
        isReady = true
        synchronizeSceneContext()
        renewHeadPreviewLease()
    }

    private val _uiState = MutableStateFlow(AirPodsUiState())

    val uiState: StateFlow<AirPodsUiState> = _uiState

    internal val deviceInsightsEnabled: Boolean get() = !isDemoMode

    internal fun captureConnectionHealth(): ConnectionHealthSnapshot? {
        if (isDemoMode || !::service.isInitialized) return null
        val owner = service
        val bindingId = _uiState.value.serviceBindingId
        if (ServiceManager.getService() !== owner) return null
        return owner.captureConnectionHealth()?.takeIf {
            !isDemoMode && service === owner && ServiceManager.getService() === owner &&
                _uiState.value.serviceBindingId == bindingId
        }
    }

    @Volatile private var isDemoMode = false

    private val listeners =
        mutableMapOf<ControlCommandIdentifiers, AACPManager.ControlCommandListener>()

    private var remotePreferencesJob: Job? = null

    private var statusUpdates: BroadcastUpdates? = null
    private var preferenceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var billingJob: Job? = null

    fun setCustomEq(low: Int, mid: Int, high: Int) {
        require(low in 0..100)
        require(mid in 0..100)
        require(high in 0..100)
        val updatedEq = _uiState.value.customEq.copy(low = low, mid = mid, high = high)
        enqueueEq(updatedEq)
        _uiState.update { it.copy(customEq = updatedEq) }
    }

    fun setCustomEqEnabled(enabled: Boolean) {
        val state = if (enabled) 2 else 1
        enqueueEq(_uiState.value.customEq.copy(state = state))
        _uiState.update { it.copy(customEq = it.customEq.copy(state = state)) }
    }

    private fun enqueueEq(eq: CustomEq) =
        enqueueSetting(customEqWriteKey, eq.toFramedPacket())

    override fun onCleared() {
        synchronized(this) {
            val previousPreview = preview
            preview = null
            previousPreview?.close()
            headPreviewLease?.close()
            headPreviewLease = null
            headPreviewStatusToken = null
            headPreviewStatusJob?.cancel()
            headPreviewStatusJob = null
        }
        clearObservers()
        super.onCleared()
    }

    private fun clearObservers() {
        sceneTimeoutJob?.cancel()
        sceneTimeoutJob = null
        sceneReportObserver?.close()
        sceneReportObserver = null
        sceneController.setContext(null)
        _uiState.update { it.copy(canApplyScenePresets = false) }
        remotePreferencesJob?.cancel()
        remotePreferencesJob = null
        attRefreshes?.close()
        attRefreshes = null
        attWrites?.close()
        attWrites = null
        controlWrites?.close()
        controlWrites = null
        billingJob?.cancel()
        billingJob = null
        clearATTJobs()
        listeners.forEach { (id, listener) ->
            service.aacpManager.unregisterControlCommandListener(id, listener)
        }
        listeners.clear()
        customEqObserver?.close()
        customEqObserver = null
        attObserver?.close()
        attObserver = null
        preferenceListener?.let { sharedPreferences.unregisterOnSharedPreferenceChangeListener(it) }
        preferenceListener = null
        statusUpdates?.close()
        statusUpdates = null
        isReady = false
    }

    private fun loadName() {
        val name = sharedPreferences.getString("name", "AirPods Pro")!!
        _uiState.update { it.copy(deviceName = name) }
    }

    private fun observeBilling() {
        if (isDemoMode) return
        billingJob?.cancel()
        billingJob = viewModelScope.launch {
            var lastPremium: Boolean? = null
            BillingManager.provider.entitlementChanges().collect { entitlement ->
                _uiState.update { it.copy(billingReady = entitlement.ready) }
                if (!entitlement.ready || entitlement.premium == lastPremium) return@collect
                val premium = entitlement.premium
                lastPremium = premium
                if (premium) {
                    sharedPreferences.edit {
                        remove("premium_expiry_time")
                        if (BuildConfig.PLAY_BUILD) remove("foss_upgraded")
                    }
                    _uiState.update { it.copy(isPremium = true, timeUntilFOSSPremiumExpiry = 0L) }
                } else if (_uiState.value.timeUntilFOSSPremiumExpiry <= 0L) {
                    setControlCommandBoolean(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG, false)
                    setHeadGesturesEnabled(false)
                    _uiState.update { it.copy(isPremium = false) }
                }
            }
        }
    }

    private fun observeSharedPreferences() {
        preferenceListener?.let { sharedPreferences.unregisterOnSharedPreferenceChangeListener(it) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "name" -> loadName()
                "mac_address" -> if (!isDemoMode) { loadInstance(); loadSharedPreferences(); renewHeadPreviewLease() }
                "off_listening_mode", "off_listening_mode_address", "automatic_ear_detection", "automatic_connection_ctrl_cmd",
                "head_gestures", "left_long_press_action", "right_long_press_action",
                "dynamic_end_of_charge", "foss_upgraded", "premium_expiry_time" -> loadSharedPreferences()
            }
        }
        preferenceListener = listener
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun observeBroadcasts() {
        val actions = mapOf<String, (Intent) -> Unit>(
            AirPodsNotifications.AIRPODS_L2CAP_CONNECTED to {
                loadCurrentStatus()
                refreshAttConnection()
            },
            AirPodsNotifications.AIRPODS_ATT_CONNECTED to { refreshAttConnection() },
            AirPodsNotifications.AIRPODS_DISCONNECTED to {
                // Ignore a delayed disconnect if the replacement transport is already connected.
                if (!AirPodsStatusUpdates.connected) {
                    clearATTJobs()
                    _uiState.update {
                        it.copy(isLocallyConnected = false, canApplyScenePresets = false,
                            controlStates = emptyMap(), customEq = CustomEq(1, 50, 50, 50),
                            loudSoundReductionEnabled = false, hearingAidData = byteArrayOf(), transparencyData = byteArrayOf())
                    }
                    synchronizeSceneContext()
                }
            },
            AirPodsNotifications.BATTERY_DATA to { _uiState.update { it.copy(battery = service.getBattery()) } },
            AirPodsNotifications.AIRPODS_INFORMATION_UPDATED to { loadInstance() }
        )
        statusUpdates = BroadcastUpdates(appContext, actions.keys, active = { !isDemoMode }) { intent ->
            actions[intent.action]?.invoke(intent)
        }
        statusUpdates?.register()
    }

    fun setControlCommandValue(
        identifier: ControlCommandIdentifiers, value: ByteArray
    ) {
        val sceneSetting = sceneSetting(identifier)
        if (sceneSetting != null) {
            synchronizeSceneContext()
            sceneController.supersede(sceneSetting)
        }
        val ownedValue = value.copyOf()
        if (!isDemoMode) {
            if (sceneSetting != null) {
                val writer = controlWrites
                val version = settingsVersion.get()
                if (writer != null) service.enqueueInteractiveCommand(identifier.value, ownedValue,
                    valid = { !writer.isClosed && !isDemoMode && settingsVersion.get() == version })
            } else enqueueSetting(identifier.value.toInt() and 0xFF,
                service.aacpManager.createFramedControlCommandPacket(identifier.value, ownedValue))
        }
        _uiState.update { it.withControlValue(identifier, ownedValue, fromDevice = false) }
    }

    private fun enqueueSetting(key: Int, packet: ByteArray) {
        if (isDemoMode) return
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (!socket.isConnected) return
        controlWrites?.offer(key, SettingWrite(socket, packet.copyOf(),
            service.aacpManager.captureDeviceSession(), settingsVersion.get()))
    }

    fun setControlCommandBoolean(identifier: ControlCommandIdentifiers, enabled: Boolean) =
        setControlCommandByte(identifier, if (enabled) 1 else 2)

    fun setControlCommandInt(identifier: ControlCommandIdentifiers, value: Int) =
        setControlCommandByte(identifier, value.toByte())

    fun setControlCommandByte(identifier: ControlCommandIdentifiers, value: Byte) =
        setControlCommandValue(identifier, byteArrayOf(value))

    private fun sceneSetting(identifier: ControlCommandIdentifiers): SceneSetting? = when (identifier) {
        ControlCommandIdentifiers.LISTENING_MODE -> SceneSetting.LISTENING_MODE
        ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG -> SceneSetting.CONVERSATION_AWARENESS
        ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG -> SceneSetting.PERSONALIZED_VOLUME
        else -> null
    }

    private fun sceneIdentifier(setting: SceneSetting): ControlCommandIdentifiers = when (setting) {
        SceneSetting.LISTENING_MODE -> ControlCommandIdentifiers.LISTENING_MODE
        SceneSetting.CONVERSATION_AWARENESS -> ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG
        SceneSetting.PERSONALIZED_VOLUME -> ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG
    }

    private fun currentSceneContext(): SceneContext? {
        if (!isReady || isDemoMode || !::service.isInitialized || ServiceManager.getService() !== service) return null
        val state = _uiState.value
        val peer = state.selectedPeer ?: return null
        if (peer != batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")) return null
        val socket = BluetoothConnectionManager.aacpSocket ?: return null
        if (!service.isCurrentControlSocket(socket)) return null
        return SceneContext(peer, state.selectedPeerVersion, state.serviceBindingId, service.aacpManager.captureDeviceSession())
    }

    private fun synchronizeSceneContext() {
        val context = currentSceneContext()
        sceneController.setContext(context)
        _uiState.update { it.copy(canApplyScenePresets = context != null) }
    }

    private fun observeSceneReports() {
        val owner = service
        sceneReportObserver?.close()
        sceneReportObserver = owner.aacpManager.observeReceivedControlCommands { report ->
            if (service !== owner) return@observeReceivedControlCommands
            val context = currentSceneContext() ?: return@observeReceivedControlCommands
            if (context.deviceSession != report.deviceSession) return@observeReceivedControlCommands
            val setting = sceneSetting(report.identifier) ?: return@observeReceivedControlCommands
            // All preset controls are single-byte settings. Unknown payloads cannot confirm them.
            val value = report.value.singleOrNull()?.toInt() ?: return@observeReceivedControlCommands
            sceneController.received(context, setting, value, report.sequence)
        }
    }

    private fun isSceneCommandCurrent(owner: AirPodsService, command: SceneCommand): Boolean {
        val state = _uiState.value
        return service === owner && currentSceneContext() == command.context && sceneController.isCurrent(command) &&
            sceneSettingSupported(command.target, state.capabilities, state.isPremium)
    }

    fun applyScenePreset(id: ScenePresetId) {
        synchronizeSceneContext()
        val context = currentSceneContext() ?: return
        val state = _uiState.value
        val plan = scenePresetPlans(state.capabilities, state.isPremium).find { it.id == id } ?: return
        val owner = service
        val commands = sceneController.begin(context, plan)
        if (commands.isEmpty()) return
        sceneTimeoutJob?.cancel()
        commands.forEach { command ->
            val accepted = owner.enqueueInteractiveCommand(
                sceneIdentifier(command.target.setting).value, byteArrayOf(command.target.value.toByte()),
                valid = { isSceneCommandCurrent(owner, command) },
                onComplete = {
                    sceneController.dispatchCompleted(command)
                },
                onDispatch = {
                    // The hook runs after the final connection check, under the output lock.
                    // The sequence read is atomic and does not take the AACP manager monitor.
                    sceneController.writeStarted(command, owner.aacpManager.captureReceivedControlSequence())
                },
                onWritten = { written ->
                    sceneController.writeFinished(command, written)
                }
            )
            if (!accepted) sceneController.rejected(command)
        }
        val attempt = commands.first().attempt
        sceneTimeoutJob = viewModelScope.launch {
            // Bound the entire manual attempt, including queue time. Check ownership promptly
            // even if a transport disappears without an immediately delivered broadcast.
            repeat(80) {
                delay(100)
                synchronizeSceneContext()
                val latest = _uiState.value
                sceneController.retainSupported(commands.filter {
                    sceneSettingSupported(it.target, latest.capabilities, latest.isPremium)
                }.map { it.target.setting }.toSet())
                if (!sceneController.state.value.isApplying) return@launch
            }
            sceneController.expire(attempt)
        }
    }

    private fun observeAACP() {
        val owner = service
        val manager = owner.aacpManager
        val bindingId = _uiState.value.serviceBindingId
        for (identifier in observedDeviceControls) {
            val listener = AACPManager.ControlCommandListener { command ->
                _uiState.update { state ->
                    if (isDemoMode || service !== owner || state.serviceBindingId != bindingId ||
                        state.controlStates[identifier]?.contentEquals(command.value) == true) state
                    else state.withControlValue(identifier, command.value, fromDevice = true)
                }
            }
            manager.registerControlCommandListener(identifier, listener)
            listeners[identifier] = listener
        }
        customEqObserver = manager.registerCustomEqCallback { customEq ->
            if (service === owner && !isDemoMode) _uiState.update { it.copy(customEq = customEq) }
        }
    }

    private fun observeRemoteXposedPreferences() {
        val owner = service
        val bindingId = _uiState.value.serviceBindingId
        remotePreferencesJob?.cancel()
        remotePreferencesJob = viewModelScope.launch {
            RemoteXposedPreferences.state.collect {
                val current = RemoteXposedPreferences.currentState()
                _uiState.update { state ->
                    if (isDemoMode || service !== owner || ServiceManager.getService() !== owner || state.serviceBindingId != bindingId) state
                    else state.copy(vendorIdHook = current.vendorIdHook)
                }
            }
        }
        RemoteXposedPreferences.requestRefresh()
    }

    fun loadCurrentStatus() {
        if (isDemoMode) return
        loadInstance()
        val owner = service
        _uiState.update { it.copy(
            isLocallyConnected = AirPodsStatusUpdates.connected,
            battery = owner.getBattery(),
            controlStates = owner.aacpManager.getControlCommandStatusSnapshot().associate { it.identifier to it.value },
            customEq = owner.aacpManager.customEq,
            vendorIdHook = RemoteXposedPreferences.currentState().vendorIdHook
        ) }
        synchronizeSceneContext()
    }

    private fun loadSharedPreferences() {
        val offListeningModeEnabled = me.kavishdevar.librepods.data.cachedOffListeningMode(sharedPreferences.all)
        val automaticEarDetectionEnabled =
            sharedPreferences.getBoolean("automatic_ear_detection", true)
        val automaticConnectionEnabled =
            sharedPreferences.getBoolean("automatic_connection_ctrl_cmd", true)
        val headGesturesEnabled = sharedPreferences.getBoolean("head_gestures", true)
        fun longPressAction(side: String): StemAction {
            val default = StemAction.CYCLE_NOISE_CONTROL_MODES
            val saved = sharedPreferences.getString("${side}_long_press_action", default.name)
            return saved?.let(StemAction::fromString) ?: default
        }
        val leftAction = longPressAction("left")
        val rightAction = longPressAction("right")
        val vendorIdHook = RemoteXposedPreferences.currentState().vendorIdHook
        val dynamicEndOfCharge = sharedPreferences.getBoolean("dynamic_end_of_charge", false)

        val connectionSuccessful = sharedPreferences.getBoolean("connection_successful", false)

        _uiState.update {
            it.copy(
                offListeningMode = offListeningModeEnabled,
                automaticEarDetectionEnabled = automaticEarDetectionEnabled,
                automaticConnectionEnabled = automaticConnectionEnabled,
                headGesturesEnabled = headGesturesEnabled,
                leftAction = leftAction,
                rightAction = rightAction,
                vendorIdHook = vendorIdHook,
                dynamicEndOfCharge = dynamicEndOfCharge,
                connectionSuccessful = connectionSuccessful,
            )
        }

        if (!BuildConfig.PLAY_BUILD) return
        // Preserve the temporary entitlement for users migrating from an earlier FOSS build.
        val upgraded = sharedPreferences.getBoolean("foss_upgraded", false)
        val expiry = sharedPreferences.getLong("premium_expiry_time", 0L)
        val plan = temporaryPremiumMigration(expiry, upgraded && !_uiState.value.isPremium, System.currentTimeMillis()) ?: return
        if (plan.changes.isNotEmpty()) sharedPreferences.editSettings(plan.changes).apply()
        _uiState.update { it.copy(timeUntilFOSSPremiumExpiry = plan.remainingMillis, isPremium = plan.remainingMillis > 0) }
    }

    fun setOffListeningMode(enabled: Boolean) {
        if (!isDemoMode) {
            val selected = sharedPreferences.getString("mac_address", "") ?: ""
            if (!me.kavishdevar.librepods.data.saveOffListeningMode(sharedPreferences, selected, enabled)) return
            setControlCommandBoolean(ControlCommandIdentifiers.ALLOW_OFF_OPTION, enabled)
        }
        _uiState.update {
            it.copy(offListeningMode = enabled)
        }
    }

    fun setHeadGesturesEnabled(enabled: Boolean) {
        saveFlag("head_gestures", enabled) { copy(headGesturesEnabled = enabled) }
    }

    fun setDynamicEndOfCharge(enabled: Boolean) {
        setControlCommandBoolean(ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE, enabled)
        saveFlag("dynamic_end_of_charge", enabled) { copy(dynamicEndOfCharge = enabled) }
    }

    private fun loadInstance() {
        val selected = batteryHistoryIdentity(sharedPreferences.getString("mac_address", "") ?: "")
        val instance = service.airpodsInstanceFor(selected)
        if (renamePeerIdentity != selected) { renamePeerIdentity = selected; renamePeerVersion++ }

        _uiState.update { it.copy(device = instance, demo = false, selectedPeer = selected, selectedPeerVersion = renamePeerVersion) }
        synchronizeSceneContext()
    }

    fun reconnectFromSavedMac() {
        service.reconnectFromSavedMac()
    }

    fun createRenameEditor(): (String) -> Boolean {
        if (!isReady) return { false }
        val owner = service
        val peer = _uiState.value.selectedPeer
        val bindingId = _uiState.value.serviceBindingId
        val peerVersion = renamePeerVersion
        val demo = isDemoMode
        return { name ->
            if (!isReady || this.service !== owner || isDemoMode != demo ||
                _uiState.value.selectedPeer != peer || renamePeerVersion != peerVersion || _uiState.value.serviceBindingId != bindingId ||
                me.kavishdevar.librepods.data.airPodsNameProblem(name) != null) false
            else if (demo) { _uiState.update { it.copy(deviceName = name) }; true }
            else owner.requestRename(name, peer)
        }
    }

    /** The page owns both its lifecycle observer and its play/pause choice. */
    private inner class HeadPreview(val lifecycle: Lifecycle) : DefaultLifecycleObserver, Closeable {
        var requested = true
        private var started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        val active get() = requested && started

        private fun setVisible(visible: Boolean) = synchronized(this@AirPodsViewModel) {
            if (preview === this && started != visible) {
                started = visible
                renewHeadPreviewLease()
            }
        }

        override fun onStart(owner: LifecycleOwner) = setVisible(true)
        override fun onStop(owner: LifecycleOwner) = setVisible(false)
        override fun onDestroy(owner: LifecycleOwner) = close()

        override fun close() = synchronized(this@AirPodsViewModel) {
            lifecycle.removeObserver(this)
            if (preview === this) {
                preview = null
                renewHeadPreviewLease()
            }
        }
    }

    @Synchronized
    fun beginHeadTrackingPreview(lifecycle: Lifecycle): Closeable {
        val next = HeadPreview(lifecycle)
        val previous = preview
        preview = next
        previous?.close()
        lifecycle.addObserver(next)
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) next.close() else renewHeadPreviewLease()
        return next
    }

    @Synchronized
    fun startHeadTracking() {
        preview?.requested = true
        renewHeadPreviewLease()
    }

    @Synchronized
    fun stopHeadTracking() {
        preview?.requested = false
        renewHeadPreviewLease()
    }

    @Synchronized
    private fun renewHeadPreviewLease() {
        val previewActive = preview?.active == true
        val previous = headPreviewLease
        // Acquire the replacement before closing the old handle. A stale close must not
        // interrupt a replacement preview or another consumer's calibration.
        headPreviewLease = if (previewActive && ::service.isInitialized && !isDemoMode)
            service.acquireHeadTracking(me.kavishdevar.librepods.services.HeadTrackingSession.Consumer.PREVIEW) else null
        previous?.close()
        val peer = if (::sharedPreferences.isInitialized) me.kavishdevar.librepods.data.batteryHistoryIdentity(
            sharedPreferences.getString("mac_address", "") ?: "") else null
        val owner = if (::service.isInitialized && !isDemoMode && previewActive) service else null
        headPreviewStatusJob?.cancel()
        val statusToken = Any()
        headPreviewStatusToken = statusToken
        _uiState.update { it.copy(headTrackingActive = previewActive, headTrackingPeer = peer,
            headTrackingStatus = owner?.headTrackingStatus?.value ?: HeadTrackingStatus.INACTIVE) }
        headPreviewStatusJob = owner?.let {
            viewModelScope.launch {
                it.headTrackingStatus.collect { status ->
                    synchronized(this@AirPodsViewModel) {
                        if (headPreviewStatusToken === statusToken && service === owner && preview?.active == true)
                            _uiState.update { state -> state.copy(headTrackingStatus = status) }
                    }
                }
            }
        }
    }

    private inline fun AirPodsUiState.withAttValues(value: (ATTHandles) -> ByteArray?) = copy(
        loudSoundReductionEnabled = value(ATTHandles.LOUD_SOUND_REDUCTION)?.let { it.firstOrNull() == 1.toByte() }
            ?: loudSoundReductionEnabled,
        hearingAidData = value(ATTHandles.HEARING_AID) ?: hearingAidData,
        transparencyData = value(ATTHandles.TRANSPARENCY) ?: transparencyData
    )

    private fun AirPodsUiState.withAttValue(handle: ATTHandles, value: ByteArray) =
        withAttValues { if (it == handle) value else null }

    fun setATTCharacteristicValue(handle: ATTHandles, value: ByteArray) {
        val ownedValue = value.copyOf()
        val binding = captureAttBinding()
        val version = attUiVersions.incrementAndGet(handle.ordinal)
        val request = binding?.let { AttSettingWrite(handle, ownedValue.copyOf(), it, version) }
        if (request != null) attPendingWrites.set(handle.ordinal, request)
        _uiState.update { state ->
            if (attUiVersions.get(handle.ordinal) != version) state else state.withAttValue(handle, ownedValue)
        }
        if (binding == null || request == null) return
        val writer = attWrites
        if (writer == null) {
            attPendingWrites.compareAndSet(handle.ordinal, request, null)
            return
        }
        writer.offer(handle, request, onComplete = {
            if (attPendingWrites.compareAndSet(handle.ordinal, request, null) && !request.confirmed.get()) {
                viewModelScope.launch(Dispatchers.Main.immediate) {
                    if (validAttBinding(binding) && attUiVersions.get(handle.ordinal) == version) loadATT()
                }
            }
        })
    }

    private fun refreshAttConnection() {
        loadATT()
        enableATTNotifications()
    }

    fun loadATT() {
        val binding = captureAttBinding() ?: return
        val versions = LongArray(ATTHandles.entries.size) { attUiVersions.get(it) }
        val old = attLoadRequest.get()
        if (old != null && !old.finished.get() && old.binding.sameContext(binding) && old.versions.contentEquals(versions)) return
        val pending = BooleanArray(versions.size) { index ->
            attPendingWrites.get(index)?.let {
                it.uiVersion == versions[index] && it.binding.sameReader(binding)
            } == true
        }
        val request = AttRefreshRequest(AttRefreshKind.LOAD, binding, versions, pending)
        attLoadRequest.set(request)
        offerAttRefresh(request)
    }

    private fun clearATTJobs() {
        attLoadRequest.set(null)
        attSubscription.set(null)
        for (handle in ATTHandles.entries) {
            attUiVersions.incrementAndGet(handle.ordinal)
            attPendingWrites.set(handle.ordinal, null)
        }
    }

    private fun enableATTNotifications() {
        val binding = captureAttBinding() ?: return
        val old = attSubscription.get()
        if (old != null && old.binding.sameContext(binding) && (!old.finished.get() || old.subscribed)) return
        val request = AttRefreshRequest(AttRefreshKind.NOTIFICATIONS, binding)
        attSubscription.set(request)
        offerAttRefresh(request)
    }

    private fun captureAttBinding(): AttBinding? {
        if (isDemoMode || !::service.isInitialized || attRefreshes == null || attWrites == null) return null
        val owner = service
        val socket = BluetoothConnectionManager.attSocket ?: return null
        if (ServiceManager.getService() !== owner || !owner.isCurrentAttSocket(socket)) return null
        val reader = owner.attManager.captureReader(socket) ?: return null
        return AttBinding(owner, reader, owner.aacpManager.captureDeviceSession(), settingsVersion.get(), _uiState.value.serviceBindingId)
    }

    private fun validAttTransport(binding: AttBinding): Boolean = !isDemoMode && service === binding.owner &&
        ServiceManager.getService() === binding.owner && _uiState.value.serviceBindingId == binding.bindingId &&
        binding.owner.isCurrentAttSocket(binding.reader.socket) && binding.owner.attManager.isCurrentReader(binding.reader)

    private fun validAttBinding(binding: AttBinding): Boolean = validAttTransport(binding) &&
        settingsVersion.get() == binding.settingsVersion && binding.owner.aacpManager.isCurrentDeviceSession(binding.deviceSession)

    private fun offerAttRefresh(request: AttRefreshRequest) {
        val worker = attRefreshes ?: run {
            request.finished.set(true)
            attLoadRequest.compareAndSet(request, null)
            attSubscription.compareAndSet(request, null)
            return
        }
        worker.offer(request.kind, request, onComplete = {
            if (!request.publishing.get()) request.finished.set(true)
            if (request.kind == AttRefreshKind.NOTIFICATIONS && !request.subscribed) attSubscription.compareAndSet(request, null)
        })
    }

    private fun performAttRefresh(request: AttRefreshRequest, current: () -> Boolean) {
        val reference = if (request.kind == AttRefreshKind.LOAD) attLoadRequest else attSubscription
        val valid = { current() && reference.get() === request && validAttBinding(request.binding) }
        if (!valid()) return
        val manager = request.binding.owner.attManager
        if (request.kind == AttRefreshKind.NOTIFICATIONS) {
            request.subscribed = ATTCCCDHandles.entries.all { valid() &&
                manager.enableNotificationIfCurrent(request.binding.reader, it, valid) } && valid()
            return
        }
        val values = ATTHandles.entries.associateWith { if (valid()) manager.getCharacteristicIfCurrent(request.binding.reader, it, valid) else null }
        if (!valid()) return
        request.publishing.set(true)
        viewModelScope.launch(Dispatchers.Main.immediate) {
            if (!valid()) return@launch
            _uiState.update { state ->
                if (!valid()) return@update state
                state.withAttValues { handle ->
                    values[handle]?.takeIf { it.isNotEmpty() && !request.pending[handle.ordinal] &&
                        attUiVersions.get(handle.ordinal) == request.versions[handle.ordinal] }
                }
            }
        }.invokeOnCompletion { request.finished.set(true) }
    }

    fun observeATT() {
        val currentService = service
        val attManager = currentService.attManager
        attObserver?.close()
        attObserver = attManager.registerReaderNotifications { source, handle, value ->
            val request = attSubscription.get() ?: return@registerReaderNotifications
            if (service !== currentService || !validAttTransport(request.binding) ||
                source.identity !== request.binding.reader.identity || (request.finished.get() && !request.subscribed)) return@registerReaderNotifications
            val attribute = ATTHandles.entries.find { it.value == (handle.toInt() and 0xFF) } ?: return@registerReaderNotifications
            val version = attUiVersions.incrementAndGet(attribute.ordinal)
            val ownedValue = value.copyOf()
            _uiState.update { state ->
                if (attSubscription.get() !== request || !validAttTransport(request.binding) ||
                    attUiVersions.get(attribute.ordinal) != version) state else state.withAttValue(attribute, ownedValue)
            }
        }
        enableATTNotifications()
    }

    private fun saveFlag(
        key: String, enabled: Boolean, command: ControlCommandIdentifiers? = null,
        update: AirPodsUiState.() -> AirPodsUiState
    ) {
        sharedPreferences.edit { putBoolean(key, enabled) }
        if (command != null) setControlCommandBoolean(command, enabled)
        _uiState.update(update)
    }

    fun setAutomaticEarDetectionEnabled(enabled: Boolean) =
        saveFlag("automatic_ear_detection", enabled, ControlCommandIdentifiers.EAR_DETECTION_CONFIG) {
            copy(automaticEarDetectionEnabled = enabled)
        }

    fun setAutomaticConnectionEnabled(enabled: Boolean) =
        saveFlag("automatic_connection_ctrl_cmd", enabled, ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG) {
            copy(automaticConnectionEnabled = enabled)
        }

    fun activateDemoMode() {
        settingsVersion.incrementAndGet()
        isDemoMode = true
        _uiState.update { demoState.copy(serviceBindingId = it.serviceBindingId) }
        synchronizeSceneContext()
    }

    fun setLongPressAction(side: String, action: StemAction) {
        val left = side.lowercase() == "left"
        sharedPreferences.edit { putString(if (left) "left_long_press_action" else "right_long_press_action", action.name) }
        _uiState.update { if (left) it.copy(leftAction = action) else it.copy(rightAction = action) }
    }

    fun toggleListeningMode(modeBit: Int) {
        val currentByte = uiState.value.controlStates[ControlCommandIdentifiers.LISTENING_MODE_CONFIGS]?.get(0)?.toInt() ?: 0
        val newValue = if ((currentByte and modeBit) != 0) {
            val temp = currentByte and modeBit.inv()
            if ((temp and 0x0F).countOneBits() >= 2) temp else currentByte
        } else {
            currentByte or modeBit
        }
        setControlCommandByte(ControlCommandIdentifiers.LISTENING_MODE_CONFIGS, newValue.toByte())
        sharedPreferences.edit { putInt("long_press_byte", newValue) }
    }

    fun disconnect() {
        sceneTimeoutJob?.cancel()
        sceneController.setContext(null)
        _uiState.update { it.copy(canApplyScenePresets = false) }
        if (isDemoMode) {
            settingsVersion.incrementAndGet()
            isDemoMode = false
            _uiState.update {
                it.copy(isLocallyConnected = false)
            }
            refreshAttConnection()
            _uiState.update { it.copy(vendorIdHook = RemoteXposedPreferences.currentState().vendorIdHook) }
            RemoteXposedPreferences.requestRefresh()
        } else {
            service.disconnectAirPods()
            if (appContext.checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(
                    appContext, "App has disconnected, disconnect from Android Settings.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
