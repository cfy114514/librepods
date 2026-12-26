package me.kavishdevar.librepods.shortcuts

import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.data.StemShortcutBinding
import me.kavishdevar.librepods.data.StemShortcutCodec
import me.kavishdevar.librepods.data.StemShortcutPress
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.effectiveStemSettings

private val AppleSettings.customHold: Boolean get() =
    leftLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
        rightLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
        leftListeningMask != null || rightListeningMask != null

internal fun AppleSettings.reporting(paid: Boolean, camera: StemPressType?): RawGestures =
    RawGestures(
        single = camera == StemPressType.SINGLE_PRESS,
        long = paid && customHold || camera == StemPressType.LONG_PRESS,
        double = paid && repeatedPresses.customDouble,
        triple = paid && repeatedPresses.customTriple
    )

internal fun AppleSettings.requestedGestures(
    model: AirPodsModel, paid: Boolean, camera: CameraWindow?, inCall: Boolean
): RawGestures? {
    if (BaseCapability.STEM_CONFIG !in AirPodsSpecs.getSpec(model).baseCapabilities) return null
    // Disable capture while the normal answer, mute and end-call gestures are needed.
    if (inCall) return RawGestures()
    val shutter = if (model.supportsCameraRemote()) cameraPress(camera) else null
    return effectiveStemSettings(model).reporting(paid, shutter)
}

/** Call on effective settings after checking camera priority, ownership and entitlement. */
internal fun AppleSettings.forwardedAction(side: StemShortcutSide, press: StemPressType): StemAction? {
    if (press != StemPressType.LONG_PRESS) return repeatedPresses.forwardedAction(side, press)
    if (!customHold) return null
    return if (side == StemShortcutSide.LEFT) leftLongPressAction else rightLongPressAction
}

internal fun AppleSettings.shortcutBinding(side: StemShortcutSide, press: StemPressType): StemShortcutBinding? {
    val action = forwardedAction(side, press) ?: return null
    val type = StemShortcutPress.fromString(press.name) ?: return null
    return when (action) {
        StemAction.CUSTOM_SHORTCUT -> {
            if (press != StemPressType.LONG_PRESS) return null
            val target = if (side == StemShortcutSide.LEFT) leftShortcut else rightShortcut
            StemShortcutBinding(side, action, StemShortcutCodec.decode(target))
        }
        StemAction.DIGITAL_ASSISTANT -> StemShortcutBinding(side, action, null, type)
        else -> null
    }
}
