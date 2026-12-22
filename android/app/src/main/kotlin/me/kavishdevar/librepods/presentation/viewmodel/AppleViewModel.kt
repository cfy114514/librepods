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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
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
import kotlin.time.Duration
import kotlin.time.Instant

data class AppleUiState(
    val state: AppleState = AppleState(),
    val settings: AppleSettings = AppleSettings(),
    val metadata: AppleMetadata = AppleMetadata(),

    val appState: AppStateEntity = AppStateEntity(),
    val appSettings: AppSettingsEntity = AppSettingsEntity(),

    val isPremium: Boolean = false,
    val vendorIdHook: Boolean = false,

    val heartRateSamples: List<HeartRateSample> = emptyList(),

    val heartRateRange: ClosedRange<Long>? = null,
)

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
    private fun vendorEnabled() = runCatching {
        XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false)
    }.getOrDefault(false)
    private fun canAccess(handle: ATTHandle) = vendorEnabled() &&
        (handle == ATTHandle.HEARING_AID || billingManager.provider.isPremium.value)

    private val _heartRateRange = MutableStateFlow<ClosedRange<Long>?>(null)

    private val heartRateSamples: Flow<List<HeartRateSample>> = _heartRateRange
        .transformLatest { range ->
            if (range == null) {
                emit(emptyList())
            } else {
                val startInstant = Instant.fromEpochMilliseconds(range.start)
                val endInstant = Instant.fromEpochMilliseconds(range.endInclusive)
                val samples = heartRateRepository.get(startInstant, endInstant)
                emit(samples)
            }
        }

    private val deviceDetails = combine(
        device.state,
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
        _heartRateRange,
        heartRateSamples
    ) { (state, settings, metadata), (appState, appSettings), isPremium, heartRateRange, heartRateSamples ->
        AppleUiState(
            state = state,
            settings = settings,
            metadata = metadata,
            isPremium = isPremium,
            vendorIdHook = vendorEnabled(),
            heartRateRange = heartRateRange,
            heartRateSamples = heartRateSamples,
            appState = appState,
            appSettings = appSettings
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppleUiState(
            state = device.state.value,
            settings = device.settings.value,
            metadata = device.metadata.value,
            isPremium = billingManager.provider.isPremium.value,
            vendorIdHook = vendorEnabled()
        )
    )

    fun disconnect() {
        val session = device.aacp.sessionId
        viewModelScope.launch(Dispatchers.IO) { device.disconnect(session) }
    }

    suspend fun recordings(): List<Recording> = withContext(Dispatchers.IO) { recordingRepository.recordings() }

    fun setControlCommand(identifier: ControlCommandIdentifier, value: ByteArray): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Byte): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Int): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Boolean): Boolean =
        device.setControlCommand(identifier, value)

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

    fun toggleListeningMode(modeBit: Int) = device.toggleListeningMode(modeBit)

    fun setLongPressAction(side: String, action: StemAction) = device.setLongPressAction(side, action)

    fun renameDevice(newName: String) = device.renameDevice(newName)


    fun startHeadTracking() = device.startHeadTracking()
    fun stopHeadTracking() = device.stopHeadTracking()

    fun setHeadGesturesEnabled(enabled: Boolean) = device.setHeadGesturesEnabled(enabled)

    fun setCustomEqEnabled(enabled: Boolean) = device.setCustomEqEnabled(enabled)
    fun setCustomEq(low: Int, mid: Int, high: Int) = device.setCustomEq(low, mid, high)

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

    fun setHrRange(range: ClosedRange<Long>) {
        _heartRateRange.value = range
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
