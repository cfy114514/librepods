package me.kavishdevar.librepods.data

import kotlinx.serialization.Serializable

/** The launcher has its own two-mode cycle. Off requires a separate device opt-in. */
@Serializable
enum class ListeningShortcut(val first: Int, val second: Int) {
    CANCELLATION_TRANSPARENCY(2, 3),
    CANCELLATION_ADAPTIVE(2, 4),
    TRANSPARENCY_ADAPTIVE(3, 4);

    fun available(modes: List<Int>) = first in modes && second in modes

    fun destination(target: ListeningTarget): Int? {
        val current = target.current ?: return null
        if (!available(target.modes) || (current != 1 && current !in target.modes)) return null
        return if (current == first) second else first
    }
}
