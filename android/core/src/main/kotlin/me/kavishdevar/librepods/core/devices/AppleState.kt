package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneReport
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSource
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CapabilityEntry
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ConnectedDevice
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.data.recording.RecordingState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Never persisted. A saved model number alone cannot identify a fresh report. */
data class ModelReport(val session: Long, val number: String)

data class AppleState(
    val isLocallyConnected: Boolean = false,

    val ownership: AudioOwnership? = null,

    val state: AccessoryState = AccessoryState.Unknown, // from BLE
    val lidReport: LidReport? = null,
    val lastDisconnected: Long = -1L,

    val componentState: Set<DeviceComponentState> = emptySet(),

    val conversationAwarenessState: Int = 0,

    val capabilities: Set<CapabilityEntry> = emptySet(),

    val battery: Set<Battery> = emptySet(),
    val controlStates: Map<ControlCommandIdentifier, ByteArray> = emptyMap(),

    val magicKeys: Map<MagicKeyType, ByteArray> = emptyMap(),

    val headTrackingState: BuddyState = BuddyState.INACTIVE,

    val characteristics: Map<ATTHandle, AttReading> = emptyMap(),

    // Last report and last unconfirmed local request for this connection only.
    val customEq: CustomEq? = null,
    val requestedEq: CustomEq? = null,

    val microphoneReport: MicrophoneReport? = null,
    val recordingState: RecordingState = RecordingState(),

    val audioSource: AudioSource = AudioSource.NONE,
    val connectedDevices: List<ConnectedDevice> = emptyList(),

    val primaryComponent: DeviceComponent = DeviceComponent.LEFT,

    val headphoneAccommodation: FloatArray = FloatArray(8),
    val headphoneAccommodationEnabledForMedia: Boolean = false,
    val headphoneAccommodationEnabledForPhone: Boolean = false,

    val currentHeartRate: HeartRateSample? = null,
    val hrmState: BuddyState = BuddyState.INACTIVE,
    val heartRateInterval: Duration = 1.seconds,
    val modelReport: ModelReport? = null,

): DeviceState {
    val editableEq get() = requestedEq ?: customEq
    val owns get() = ownership?.local != false
    val loudSoundReductionEnabled: Boolean
        get() = characteristics[ATTHandle.LOUD_SOUND_REDUCTION]?.bytes()?.firstOrNull()?.toInt() == 1
    val caseLidOpen get() = lidReport?.open == true
}
