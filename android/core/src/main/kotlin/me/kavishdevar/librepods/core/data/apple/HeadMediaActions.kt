package me.kavishdevar.librepods.core.data.apple

import kotlinx.serialization.Serializable
import me.kavishdevar.librepods.core.data.StemAction

/** Only the per-device choices are persisted. Starting a session always requires a tap. */
@Serializable
data class HeadMediaActions(
    val nod: StemAction? = StemAction.PLAY_PAUSE,
    val shake: StemAction? = StemAction.NEXT_TRACK
) {
    companion object {
        val choices = listOf(
            StemAction.PLAY_PAUSE, StemAction.NEXT_TRACK, StemAction.PREVIOUS_TRACK,
            StemAction.VOLUME_DOWN, StemAction.VOLUME_UP
        )
    }

    fun action(vertical: Boolean): StemAction? =
        (if (vertical) nod else shake)?.takeIf { it in choices }

    val directions: HeadGestures get() = HeadGestures(action(true) != null, action(false) != null)
}
