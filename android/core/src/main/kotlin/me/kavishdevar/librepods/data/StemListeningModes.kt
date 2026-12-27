package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSourceType
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.BaseCapability

fun AirPodsModel.supportsMediaHold(): Boolean = this != AirPodsModel.UNKNOWN &&
    BaseCapability.STEM_CONFIG in AirPodsSpecs.getSpec(this).baseCapabilities

fun AirPodsModel.supportsSeparateListeningModes(): Boolean {
    if (this == AirPodsModel.UNKNOWN) return false
    val capabilities = AirPodsSpecs.getSpec(this).baseCapabilities
    return BaseCapability.STEM_CONFIG in capabilities && BaseCapability.LISTENING_MODE in capabilities
}

fun StemAction.isMediaControl(): Boolean =
    isVolume || this == StemAction.PLAY_PAUSE || this == StemAction.NEXT_TRACK ||
        this == StemAction.PREVIOUS_TRACK || this == StemAction.HEADSET_ASSISTANT

fun AppleSettings.mediaHold(side: StemShortcutSide): StemAction? {
    val hold = if (side == StemShortcutSide.LEFT) leftLongPressAction else rightLongPressAction
    return hold.takeIf { it.isMediaControl() }
}

/** The BLE state and lid report come from the same observation. Presence expiry
 * invalidates that report without changing the last accessory state. */
fun AppleState.hasActiveCall(): Boolean {
    if (audioSource.type == AudioSourceType.CALL) return true
    if (lidReport == null) return false
    return when (state) {
        AccessoryState.Call, AccessoryState.Ringing, AccessoryState.HangingUp -> true
        else -> false
    }
}

/** UNKNOWN has permissive fallback capabilities. Do not intercept native holds on the
 * strength of a saved override until identification succeeds. Never persist this copy. */
fun AppleSettings.effectiveStemSettings(model: AirPodsModel): AppleSettings {
    val canControl = model.supportsMediaHold()
    val canCycle = model.supportsSeparateListeningModes()
    fun StemAction.supported() = if (!canControl && isMediaControl()) StemAction.CYCLE_listening_mode_MODES else this
    val left = leftLongPressAction.supported()
    val right = rightLongPressAction.supported()
    val presses = repeatedPresses.supportedBy(model)
    if (left == leftLongPressAction && right == rightLongPressAction && presses == repeatedPresses &&
        (canCycle || leftListeningMask == null && rightListeningMask == null)) return this
    return copy(
        leftLongPressAction = left, rightLongPressAction = right,
        repeatedPresses = presses,
        leftListeningMask = leftListeningMask.takeIf { canCycle },
        rightListeningMask = rightListeningMask.takeIf { canCycle }
    )
}

/** A firmware change may remove Off or Adaptive. Never leave a one-mode cycle behind. */
private fun supportedMask(mask: Int?, modes: List<Int>): Int {
    val allowed = modes.fold(0) { bits, mode -> bits or (1 shl (mode - 1)) }
    val live = (mask ?: allowed) and allowed
    return if (live.countOneBits() >= 2) live else allowed
}

fun AppleSettings.sideMask(side: StemShortcutSide, modes: List<Int>): Int? {
    val mask = if (side == StemShortcutSide.LEFT) leftListeningMask else rightListeningMask
    return mask?.let { supportedMask(it, modes) }
}

/** Resolve a forwarded hold from this ear's local cycle or a usable shared list. */
fun AppleSettings.holdCycle(side: StemShortcutSide, modes: List<Int>, shared: ByteArray?): Int? {
    if (modes.size < 2) return null
    return sideMask(side, modes)
        ?: SharedListeningModes.read(shared, modes)?.takeUnless { it.needsRepair }?.selected
}

private fun AppleSettings.withMask(side: StemShortcutSide, mask: Int?) =
    if (side == StemShortcutSide.LEFT) copy(leftListeningMask = mask) else copy(rightListeningMask = mask)

fun AppleSettings.separateListeningModes(
    side: StemShortcutSide, separate: Boolean, sharedMask: Int?, modes: List<Int>
): AppleSettings {
    if (!separate) return withMask(side, null)
    if (modes.size < 2 || sideMask(side, modes) != null) return this
    return withMask(side, supportedMask(sharedMask, modes))
}

fun AppleSettings.toggleSideMode(side: StemShortcutSide, bit: Int, modes: List<Int>): AppleSettings {
    val mask = sideMask(side, modes) ?: return this
    return withMask(side, toggledListeningMask(mask, bit, modes) ?: return this)
}
