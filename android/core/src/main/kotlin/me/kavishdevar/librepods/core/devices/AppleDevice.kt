package me.kavishdevar.librepods.core.devices

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlAttempts
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.bluetooth.aacp.MotionConsumer
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTManager
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignals
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import me.kavishdevar.librepods.core.utils.GestureDetector
import me.kavishdevar.librepods.core.utils.GestureFeedback
import me.kavishdevar.librepods.core.utils.HeadTracking
import kotlin.time.Duration

private const val TAG = "AppleDevice"

@SuppressLint("MissingPermission")
class AppleDevice(
    override val context: Context,
    override val bluetoothAdapter: BluetoothAdapter,
    override val bluetoothDevice: BluetoothDevice,
    currentState: ConnectionState,
    startupDispatcher: CoroutineDispatcher = Dispatchers.IO
) : Device<AppleState, AppleSettings, AppleMetadata> {
    override val macAddress = MacAddress(bluetoothDevice.address)
    private val _state = MutableStateFlow(AppleState())
    override val state = _state.asStateFlow()

    private val _settings = MutableStateFlow(AppleSettings())
    override val settings = _settings.asStateFlow()

    private val _metadata = MutableStateFlow(AppleMetadata())
    override val metadata = _metadata.asStateFlow()

    private val _connectionState = MutableStateFlow(currentState)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AppleEvent>()
    val events = _events.asSharedFlow()

    private val signals = lazy { NearbySignals() }
    val nearbyReadings get() = signals.value.readings

    internal fun recordSignal(dbm: Int, timeNanos: Long, observedAt: Long, chargingCase: Boolean) {
        if (!signals.isInitialized()) return
        if (chargingCase) signals.value.case(dbm, timeNanos, observedAt)
        else signals.value.earbuds(dbm, timeNanos, observedAt)
    }

    private val _connectionNumber = MutableStateFlow(0)
    override val audioProfiles = AudioProfiles(this)
    override val connectionNumber = _connectionNumber.asStateFlow()

    fun loadInitialState(state: AppleState, settings: AppleSettings, metadata: AppleMetadata) {
        _state.value = state
        _settings.value = settings
        _metadata.value = metadata
    }

    // should use applestate.state which gives the actual state from proximity instead of creating our own ConnectionSTate.AVAILABLE... well
    internal fun expireAvailability() =
        _connectionState.compareAndSet(ConnectionState.AVAILABLE, ConnectionState.DISCONNECTED)

    internal fun markAvailable() =
        _connectionState.compareAndSet(ConnectionState.DISCONNECTED, ConnectionState.AVAILABLE)

    internal fun updateConnectionState(
        connectionState: ConnectionState
    ) = _connectionState.update { connectionState }

    internal inline fun updateState(
        transform: (AppleState) -> AppleState
    ) {
        _state.update(transform)
    }

    internal inline fun updateMetadata(
        transform: (AppleMetadata) -> AppleMetadata
    ) {
        _metadata.update(transform)
    }

    fun updateSettings(
        transform: (AppleSettings) -> AppleSettings
    ) {
        _settings.update(transform)
    }

    internal suspend fun emitEvent(event: AppleEvent) {
        _events.emit(event)
    }

    val aacp = AACPManager(this, startupDispatcher)
    val att = ATTManager(this)


    val headTracking = HeadTracking()
    private val previewDetector = GestureDetector()
    private val callDetector = GestureDetector()

    init {
        updateMetadata {
            it.copy(
                name = runCatching { bluetoothDevice.alias }.getOrNull()
                    ?: runCatching { bluetoothDevice.name }.getOrNull() ?: "AirPods"
            )
        }

    }

    private val connectionAttempt = ControlAttempts()

    override suspend fun connect(expected: Long): Boolean = connectionAttempt.open(expected) {
        if (aacp.sessionId != expected) return@open false
        val before = connectionState.value
        if (before == ConnectionState.CONNECTED) return@open true
        if (before == ConnectionState.CONNECTING || before == ConnectionState.DISCONNECTING ||
            !_connectionState.compareAndSet(before, ConnectionState.CONNECTING)) return@open false

        openControl(expected)
    }

    /** One explicit AACP retry. Never ask Android to disconnect or reconnect audio. */
    suspend fun recoverControls(retry: ControlRecovery, allowed: () -> Boolean): Long? {
        var opened: Long? = null
        connectionAttempt.open(retry.session) {
            val generation = aacp.prepareRecovery(retry, allowed) ?: return@open false
            openControl(generation, allowed).also { if (it) opened = generation }
        }
        return opened
    }

    private suspend fun openControl(expected: Long, allowed: () -> Boolean = { true }): Boolean = try {
        allowed() && aacp.connect(expected)
    } finally {
        // Includes creation failure, cancellation and expiry before socket registration.
        _connectionState.compareAndSet(ConnectionState.CONNECTING, ConnectionState.DISCONNECTED)
    }

    internal fun connected() {
        _connectionNumber.update { it + 1 }
        _connectionState.value = ConnectionState.CONNECTED
    }

    fun adapterOff() {
        aacp.adapterOff()
        _state.update { it.copy(lidReport = null, battery = emptySet(), componentState = emptySet()) }
    }

    fun linkLost(expectedLink: Long? = null): Boolean {
        if (!aacp.disconnect(expectedLink = expectedLink)) return false
        _state.update { it.copy(lastDisconnected = System.currentTimeMillis(), componentState = emptySet(), lidReport = null) }
        return true
    }

    override fun disconnect(expected: Long) {
        if (!aacp.disconnect(expected)) return
        _state.update { it.copy(lastDisconnected = System.currentTimeMillis()) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            try {
                bluetoothDevice.disconnect()
            } catch (e: Exception) {
                Log.e(TAG, "couldn't disconnect bluetooth device", e)
            }
        }

        _connectionState.compareAndSet(ConnectionState.DISCONNECTING, ConnectionState.DISCONNECTED)
    }

    fun setControlCommand(identifier: ControlCommandIdentifier, value: ByteArray): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Byte): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Int): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Boolean): Boolean = aacp.sendControlCommand(identifier.value, value)

    fun toggleListeningMode(modeBit: Int, expected: Long) = aacp.toggleListeningMode(modeBit, expected)

    fun setLongPressAction(side: String, action: StemAction) {
        _settings.update {
            if (side.lowercase() == "left") it.copy(leftLongPressAction = action) else it.copy(rightLongPressAction = action)
        }
    }

    fun startHeadTracking() {
        aacp.motionRequested(MotionConsumer.PREVIEW, true)
    }

    fun stopHeadTracking() {
        previewDetector.stopDetection()
        aacp.motionRequested(MotionConsumer.PREVIEW, false)
    }

    internal fun resetMotion() {
        previewDetector.stopDetection()
        callDetector.stopDetection()
        headTracking.reset()
    }

    fun detectHeadGestures(callback: (Boolean) -> Unit) =
        aacp.startGesture(MotionConsumer.PREVIEW, aacp.sessionId) {
            previewDetector.stopDetection()
            previewDetector.startDetection(headTracking.motionReport, { answer ->
                callback(answer)
                true
            })
        }.also { started -> if (started) GestureFeedback.prepare(context) }

    fun stopGesturePreview() = previewDetector.stopDetection()

    fun beginCallGesture(session: Long, gestures: HeadGestures, callback: (Boolean) -> Boolean) {
        if (!gestures.enabled || gestures != settings.value.activeCallGestures) return
        aacp.startGesture(MotionConsumer.CALL, session) {
            callDetector.startDetection(headTracking.motionReport, callback, gestures)
        }.also { started -> if (started) GestureFeedback.prepare(context) }
    }

    fun endCallGesture() {
        callDetector.stopDetection()
        aacp.motionRequested(MotionConsumer.CALL, false)
    }

    fun setHeadTrackingInterval(interval: Duration) {
        _settings.update {
            it.copy(headTrackingInterval = interval)
        }
        aacp.updatePreviewInterval(interval)
    }

    fun setPostureAlertEnabled(enabled: Boolean) {
        _settings.update {
            it.copy(postureAlertEnabled = enabled)
        }
        if (!enabled) headTracking.posture.reset()
    }

    fun setPostureAlertThreshold(threshold: Int) {
        _settings.update {
            it.copy(postureAlertThreshold = threshold)
        }
    }

    fun setCustomEqEnabled(enabled: Boolean, session: Long) {
        aacp.updateCustomEq(session, slider = false) { it.copy(state = if (enabled) 2 else 1) }
    }

    fun setCustomEq(low: Int, mid: Int, high: Int, session: Long) {
        require(low in 0..100)
        require(mid in 0..100)
        require(high in 0..100)
        aacp.updateCustomEq(session, slider = true) { it.copy(low = low, mid = mid, high = high) }
    }

}
