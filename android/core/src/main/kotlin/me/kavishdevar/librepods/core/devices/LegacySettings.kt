package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import me.kavishdevar.librepods.data.StemShortcutCodec
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.batteryHistoryIdentity

/** Import user choices only for the previous selected device. Never replay keys or device reports. */
fun legacySettings(peer: String, values: Map<String, *>): AppleSettings? {
    val owner = batteryHistoryIdentity(values["mac_address"] as? String) ?: return null
    if (owner != batteryHistoryIdentity(peer)) return null
    val defaults = AppleSettings()
    fun flag(name: String, fallback: Boolean) = values[name] as? Boolean ?: fallback
    fun shortcut(side: StemShortcutSide) = (values[side.targetKey] as? String)
        ?.takeIf { StemShortcutCodec.decode(it) != null }
    fun action(side: StemShortcutSide): StemAction = when (values[side.actionKey]) {
        "DIGITAL_ASSISTANT" -> StemAction.DIGITAL_ASSISTANT
        "CUSTOM_SHORTCUT" if shortcut(side) != null -> StemAction.CUSTOM_SHORTCUT
        else -> StemAction.CYCLE_listening_mode_MODES
    }
    val disconnected = flag("takeover_when_disconnected", false)
    val idle = flag("takeover_when_idle", false)
    val music = flag("takeover_when_music", false)
    val call = flag("takeover_when_call", false)
    val phoneTrigger = flag("takeover_when_ringing_call", false)
    val mediaTrigger = flag("takeover_when_media_start", false)
    val volume = (values["conversational_awareness_volume"] as? Int)?.coerceIn(0, 100)?.toFloat()
        ?: defaults.conversationAwarenessVolume
    return defaults.copy(
        showBatteryHistory = flag("show_battery_history", true),
        batteryHistoryDays = (values["battery_history_days"] as? Int)?.coerceIn(1, 30) ?: 7,
        showIslandPopup = flag("show_island_popup", defaults.showIslandPopup),
        showBottomSheetPopup = flag("show_bottom_sheet_popup", defaults.showBottomSheetPopup),
        earDetectionEnabled = flag("automatic_ear_detection", defaults.earDetectionEnabled),
        disconnectWhenNotWearing = flag("disconnect_when_not_wearing", false),
        headGesturesEnabled = flag("head_gestures", defaults.headGesturesEnabled) &&
            flag("head_gestures_enabled", true),
        incomingCallGestures = if (flag("head_gestures_answer_call", true)) HeadGestures.Both else HeadGestures.None,
        alwaysConnectWhenAccessoryDisconnected = disconnected,
        connectOnPhoneWhenAccessoryDisconnected = phoneTrigger && disconnected,
        connectOnPhoneWhenAccessoryIdle = phoneTrigger && idle,
        connectOnPhoneWhenAccessoryMusic = phoneTrigger && music,
        connectOnPhoneWhenAccessoryCall = phoneTrigger && call,
        connectOnMediaWhenAccessoryDisconnected = mediaTrigger && disconnected,
        connectOnMediaWhenAccessoryIdle = mediaTrigger && idle,
        connectOnMediaWhenAccessoryMusic = mediaTrigger && music,
        connectOnMediaWhenAccessoryCall = mediaTrigger && call,
        conversationAwarenessVolume = volume,
        conversationAwarenessReducedVolume = minOf(volume, defaults.conversationAwarenessReducedVolume),
        conversationAwarenessPauseMusicEnabled = flag("conversational_awareness_pause_music", false),
        conversationAwarenessBothBudsOnly = flag("conversational_awareness_both_pods_only", false),
        relativeConversationAwarenessVolumeEnabled = flag("relative_conversational_awareness_volume", true),
        // A stored package is a suggestion only. Sending camera keys needs a new explicit opt-in.
        cameraPackage = (values["custom_camera_package"] as? String)?.trim()?.takeIf {
            it.length in 3..255 && it.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+"))
        },
        leftLongPressAction = action(StemShortcutSide.LEFT),
        rightLongPressAction = action(StemShortcutSide.RIGHT),
        leftShortcut = shortcut(StemShortcutSide.LEFT),
        rightShortcut = shortcut(StemShortcutSide.RIGHT)
    )
}
