package me.kavishdevar.librepods.data

import kotlinx.serialization.Serializable
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel

private val choices = listOf(
    StemAction.NEXT_TRACK, StemAction.PREVIOUS_TRACK, StemAction.PLAY_PAUSE,
    StemAction.VOLUME_DOWN, StemAction.VOLUME_UP, StemAction.CYCLE_listening_mode_MODES,
    StemAction.DIGITAL_ASSISTANT
)

fun AirPodsModel.repeatedPressChoices(): List<StemAction> = when {
    !supportsMediaHold() -> emptyList()
    supportsSeparateListeningModes() -> choices
    else -> choices - StemAction.CYCLE_listening_mode_MODES
}

/** Raw gesture reporting is per press type, never per ear. If one ear is
 * remapped, LibrePods must also handle the other ear's original action. */
@Serializable
data class RepeatedPresses(
    val leftDouble: StemAction = StemAction.NEXT_TRACK,
    val rightDouble: StemAction = StemAction.NEXT_TRACK,
    val leftTriple: StemAction = StemAction.PREVIOUS_TRACK,
    val rightTriple: StemAction = StemAction.PREVIOUS_TRACK
) {
    val customDouble get() = leftDouble != StemAction.NEXT_TRACK || rightDouble != StemAction.NEXT_TRACK
    val customTriple get() = leftTriple != StemAction.PREVIOUS_TRACK || rightTriple != StemAction.PREVIOUS_TRACK

    fun action(side: StemShortcutSide, press: StemPressType): StemAction? = when (press) {
        StemPressType.DOUBLE_PRESS -> if (side == StemShortcutSide.LEFT) leftDouble else rightDouble
        StemPressType.TRIPLE_PRESS -> if (side == StemShortcutSide.LEFT) leftTriple else rightTriple
        else -> null
    }

    fun forwardedAction(side: StemShortcutSide, press: StemPressType): StemAction? = when (press) {
        StemPressType.DOUBLE_PRESS -> if (customDouble) action(side, press) else null
        StemPressType.TRIPLE_PRESS -> if (customTriple) action(side, press) else null
        else -> null
    }

    fun assigned(side: StemShortcutSide, press: StemPressType, action: StemAction): RepeatedPresses {
        if (action !in choices) return this
        val left = side == StemShortcutSide.LEFT
        return when (press) {
            StemPressType.DOUBLE_PRESS -> if (left) copy(leftDouble = action) else copy(rightDouble = action)
            StemPressType.TRIPLE_PRESS -> if (left) copy(leftTriple = action) else copy(rightTriple = action)
            else -> this
        }
    }

    fun supportedBy(model: AirPodsModel): RepeatedPresses {
        if (!customDouble && !customTriple) return this
        val supported = model.repeatedPressChoices()
        if (supported.isEmpty()) return RepeatedPresses()
        if (leftDouble in supported && rightDouble in supported && leftTriple in supported && rightTriple in supported) {
            return this
        }
        return RepeatedPresses(
            leftDouble.takeIf { it in supported } ?: StemAction.NEXT_TRACK,
            rightDouble.takeIf { it in supported } ?: StemAction.NEXT_TRACK,
            leftTriple.takeIf { it in supported } ?: StemAction.PREVIOUS_TRACK,
            rightTriple.takeIf { it in supported } ?: StemAction.PREVIOUS_TRACK
        )
    }
}
