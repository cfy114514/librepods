package me.kavishdevar.librepods.core.devices

import androidx.annotation.IntRange
import kotlinx.serialization.Serializable
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.data.ListeningShortcut
import me.kavishdevar.librepods.data.RepeatedPresses
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@Serializable
enum class CameraGesture { OFF, SINGLE_PRESS, LONG_PRESS }

@Serializable
data class AppleSettings(
    val disconnectWhenNotWearing: Boolean = true, // disconnect_when_not_wearing

    val earDetectionEnabled: Boolean = true,

    val showBatteryHistory: Boolean = true,
    val batteryHistoryDays: Int = 7,
    val cacheDisconnectedComponentBattery: Boolean = true,

    val postureAlertEnabled: Boolean = true,
    val postureAlertThreshold: Int = 20,

    val headGesturesEnabled: Boolean = true, // head_gestures_enabled
    val incomingCallGestures: HeadGestures = HeadGestures.Both,
    val headMediaActions: HeadMediaActions = HeadMediaActions(),
    val headTrackingInterval: Duration = 40.milliseconds,

    val cameraGesture: CameraGesture = CameraGesture.OFF,
    val cameraPackage: String? = null,

    val leftShortcut: String? = null,
    val rightShortcut: String? = null,
    val leftLongPressAction: StemAction = StemAction.CYCLE_listening_mode_MODES, // left_long_press_action
    val rightLongPressAction: StemAction = StemAction.CYCLE_listening_mode_MODES, // right_long_press_action
    val repeatedPresses: RepeatedPresses = RepeatedPresses(),

    // Null delegates to the shared on-device mask. Local overrides require a stem event.
    val leftListeningMask: Int? = null,
    val rightListeningMask: Int? = null,

    val listeningShortcut: ListeningShortcut = ListeningShortcut.CANCELLATION_TRANSPARENCY,

    val showIslandPopup: Boolean = true, // show_island_popup
    val showBottomSheetPopup: Boolean = true, // show_bottom_sheet_popup

    val alwaysConnectWhenAccessoryDisconnected: Boolean = true,

    val connectOnPhoneWhenAccessoryDisconnected: Boolean = true,
    val connectOnPhoneWhenAccessoryIdle: Boolean = true,
    val connectOnPhoneWhenAccessoryMusic: Boolean = true,
    val connectOnPhoneWhenAccessoryCall: Boolean = false,

    val connectOnMediaWhenAccessoryDisconnected: Boolean = true,
    val connectOnMediaWhenAccessoryIdle: Boolean = true,
    val connectOnMediaWhenAccessoryMusic: Boolean = false,
    val connectOnMediaWhenAccessoryCall: Boolean = false,

    val conversationAwarenessPauseMusicEnabled: Boolean = false, // conversation_awareness_pause_music
    val conversationAwarenessBothBudsOnly: Boolean = false,
    val relativeConversationAwarenessVolumeEnabled: Boolean = true, // relative_conversation_awareness_volume

    val conversationAwarenessVolume: Float = 43f,
    val conversationAwarenessReducedVolume: Float = 20f,

    val keepHeartRateHistory: Boolean = false,
    val hrmAlertEnabled: Boolean = false,
    @IntRange(from = 120, to = 200) val hrmAlertThreshold: Int = 150,
    val savedEq: CustomEq? = null,
) : DeviceSettings {
    val activeCallGestures get() = if (headGesturesEnabled) incomingCallGestures else HeadGestures.None

    // Local only. A dialog from an older settings snapshot must not overwrite
    // the curve saved from a different window.
    fun updateSavedEq(previous: CustomEq?, next: CustomEq?): AppleSettings =
        if (savedEq != previous || next?.isEnabled() == false || savedEq == next) this
        else copy(savedEq = next)
}
