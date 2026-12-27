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

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.xposed.XposedRemotePrefProvider
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.repository.HeartRateRepository
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.SavedRecording
import kotlin.time.Duration

data class AppleUiState(
    val state: AppleState = AppleState(),
    val settings: AppleSettings = AppleSettings(),
    val metadata: AppleMetadata = AppleMetadata(),

    val appState: AppStateEntity = AppStateEntity(),
    val appSettings: AppSettingsEntity = AppSettingsEntity(),

    val isPremium: Boolean = false,
    val vendorIdHook: Boolean = false,
)

private val idleMeter = MicrophoneState()

private fun AppleState.panelState() =
    if (microphoneState == idleMeter) this else copy(microphoneState = idleMeter)

// Keep recording transitions (including save failures) on the normal UI stream.
// Only a visible audio meter needs to see each level measurement.
internal fun Flow<AppleState>.panelStates() = map { it.panelState() }.distinctUntilChanged()
internal fun Flow<AppleState>.recordingLevels(take: Recording?) = map {
    if (it.recordingState.isRecording && it.recordingState.recording == take) it.microphoneState
    else idleMeter
}.distinctUntilChanged()

class AppleViewModel(
    private val device: AppleDevice,
    private val appDataRepository: AppDataRepository,
    private val recordingRepository: RecordingRepository,
    private val heartRateRepository: HeartRateRepository
) : ViewModel(), DeviceViewModel {
    val billingManager = BillingManager

    val headTracking get() = device.headTracking
    val controls get() = device.aacp
    val events = device.events

    val connection get() = device.connectionState
    val connectionNumber get() = device.connectionNumber
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val conversationVolume by lazy {
        (device.context.applicationContext as? LibrePodsApplication)?.activeService?.flatMapLatest {
            it?.conversationVolume(device) ?: flowOf(null)
        } ?: flowOf(null)
    }
    fun recordingLevels(take: Recording?) = device.state.recordingLevels(take)
    private val vendorSetting = XposedRemotePrefProvider.vendorSetting
    private fun canAccess(handle: ATTHandle) = vendorSetting.readCurrent() &&
        (handle == ATTHandle.HEARING_AID || billingManager.provider.isPremium.value)

    val heartRateHistory = heartRateRepository.recent(device.macAddress)

    suspend fun clearHeartRateHistory() = heartRateRepository.clear(device.macAddress)

    private val deviceDetails = combine(
        device.state.panelStates(),
        device.settings,
        device.metadata
    ) { state, settings, metadata ->
        Triple(state, settings, metadata)
    }

    private val appData = combine(
        appDataRepository.state,
        appDataRepository.settings
    ) { appState, appSettings ->
        Pair(appState, appSettings)
    }

    val uiState = combine(
        deviceDetails,
        appData,
        billingManager.provider.isPremium,
        vendorSetting.displayed
    ) { (state, settings, metadata), (appState, appSettings), isPremium, vendorIdHook ->
        AppleUiState(
            state = state,
            settings = settings,
            metadata = metadata,
            isPremium = isPremium,
            vendorIdHook = vendorIdHook,
            appState = appState,
            appSettings = appSettings
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppleUiState(
            state = device.state.value.panelState(),
            settings = device.settings.value,
            metadata = device.metadata.value,
            isPremium = billingManager.provider.isPremium.value,
            vendorIdHook = vendorSetting.displayed.value,
            appState = appDataRepository.state.value,
            appSettings = appDataRepository.settings.value
        )
    )

    fun disconnect() {
        val session = device.aacp.sessionId
        viewModelScope.launch(Dispatchers.IO) { device.disconnect(session) }
    }

    internal suspend fun recordings(): List<SavedRecording> =
        withContext(Dispatchers.IO) { recordingRepository.recordings() }

    fun setControlCommand(identifier: ControlCommandIdentifier, value: ByteArray) =
        controls.queueControl(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Byte) =
        setControlCommand(identifier, byteArrayOf(value))

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Int) =
        setControlCommand(identifier, value.toByte())

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Boolean) =
        setControlCommand(identifier, if (value) 1 else 2)

    private fun canAdjustHearingAid() = canAccess(ATTHandle.HEARING_AID) &&
        ATTHandle.HEARING_AID.supportedBy(device.metadata.value.model)

    suspend fun setHearingEnabled(enabled: Boolean, expected: Long) = withContext(Dispatchers.IO) {
        controls.setHearingEnabled(enabled, expected, ::canAdjustHearingAid)
    }

    fun setHearingSwipe(enabled: Boolean, expected: Long) = controls.queueControl(
        ControlCommandIdentifier.HPS_GAIN_SWIPE, byteArrayOf(if (enabled) 1 else 2), expected, ::canAdjustHearingAid
    )

    fun readCharacteristic(handle: ATTHandle) {
        val previous = device.state.value.characteristics[handle]
        if (previous?.busy == true) return
        viewModelScope.launch { device.att.request(handle, previous, null) { canAccess(handle) } }
    }

    fun saveCharacteristic(handle: ATTHandle, expected: AttReading, data: ByteArray) {
        viewModelScope.launch { device.att.request(handle, expected, data) { canAccess(handle) } }
    }

    fun startRecording() {
        val session = device.aacp.sessionId
        viewModelScope.launch(Dispatchers.IO) {
            device.aacp.startRecording(recordingRepository.createRecording(), session)
        }
    }

    fun stopRecording() {
        val session = device.aacp.sessionId
        val recording = device.state.value.recordingState.recording ?: return
        viewModelScope.launch(Dispatchers.IO) {
            device.aacp.stopRecording(recording.uuid.toString(), session)
        }
    }

    fun toggleListeningMode(modeBit: Int, expected: Long) = device.toggleListeningMode(modeBit, expected)

    fun setLongPressAction(side: String, action: StemAction) = device.setLongPressAction(side, action)

    suspend fun renameDevice(newName: String, expected: Long) = withContext(Dispatchers.IO) {
        controls.sendRename(newName, expected)
    }

    fun startHeadTracking() = device.startHeadTracking()
    fun stopHeadTracking() = device.stopHeadTracking()


    fun setCustomEqEnabled(enabled: Boolean, session: Long) = device.setCustomEqEnabled(enabled, session)
    fun setCustomEq(low: Int, mid: Int, high: Int, session: Long) = device.setCustomEq(low, mid, high, session)

    fun stopGesturePreview() = device.stopGesturePreview()
    internal fun recoverControls(retry: ControlRecovery) {
        (device.context.applicationContext as? LibrePodsApplication)?.activeService?.value
            ?.recoverControls(device, retry)
    }
    internal fun startHeadMedia(actions: HeadMediaActions) =
        (device.context.applicationContext as? LibrePodsApplication)?.activeService?.value
            ?.startHeadMedia(device, actions)
    fun detectHeadGestures(callback: (Boolean) -> Unit) = device.detectHeadGestures(callback)
    fun setHeadTrackingInterval(interval: Duration) = device.setHeadTrackingInterval(interval)

    fun setPostureAlertEnabled(enabled: Boolean) = device.setPostureAlertEnabled(enabled)
    fun setPostureAlertThreshold(threshold: Int) = device.setPostureAlertThreshold(threshold)

    fun startHr() = monitorHeartRate(true)
    fun stopHr() = monitorHeartRate(false)

    private fun monitorHeartRate(enabled: Boolean) {
        val session = device.aacp.sessionId
        viewModelScope.launch(Dispatchers.IO) { device.aacp.setHeartRateMonitoring(enabled, session) }
    }

    fun updateSettings( transform : (AppleSettings) -> AppleSettings) {
        device.updateSettings(transform)
    }

    suspend fun sendRawPacket(data: ByteArray): Boolean {
        val session = device.aacp.sessionId
        return withContext(Dispatchers.IO) {
            appDataRepository.settings.value.debugMode && device.aacp.sendRawPacket(data, session)
        }
    }
}
