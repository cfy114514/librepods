package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.data.apple.AccessoryState

enum class ProximityTrigger { INCOMING_CALL, MEDIA_STARTED, MEDIA_ALREADY_PLAYING }

fun AppleSettings.allowsProximityConnection(trigger: ProximityTrigger, state: AccessoryState): Boolean {
    val phone = trigger == ProximityTrigger.INCOMING_CALL
    return when (state) {
        AccessoryState.Disconnected -> if (phone) connectOnPhoneWhenAccessoryDisconnected else connectOnMediaWhenAccessoryDisconnected
        AccessoryState.Idle -> if (phone) connectOnPhoneWhenAccessoryIdle else connectOnMediaWhenAccessoryIdle
        AccessoryState.Music -> if (phone) connectOnPhoneWhenAccessoryMusic else connectOnMediaWhenAccessoryMusic
        AccessoryState.Ringing, AccessoryState.Call, AccessoryState.HangingUp -> when (trigger) {
            ProximityTrigger.INCOMING_CALL -> connectOnPhoneWhenAccessoryCall
            ProximityTrigger.MEDIA_STARTED -> connectOnMediaWhenAccessoryCall
            // An incoming proximity report alone must never interrupt a call on the other device.
            ProximityTrigger.MEDIA_ALREADY_PLAYING -> false
        }
        AccessoryState.Unknown -> false
    }
}

/** If more than one worn pair qualifies, wait for an explicit device selection. */
fun <T> List<Pair<T, AccessoryState>>.singleProximityTarget(
    trigger: ProximityTrigger,
    settings: (T) -> AppleSettings
): T? = singleOrNull { (device, state) ->
    settings(device).allowsProximityConnection(trigger, state)
}?.first
