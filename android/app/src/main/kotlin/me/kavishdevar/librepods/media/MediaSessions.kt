// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

internal enum class MediaStatus {
    OFF, FLAT, WAITING, WRONG_ROUTE, SUSPENDED, NEED_PLAYER, ACTIVE, UNAVAILABLE
}

/** An audio session ID can be reused. Each new announcement has its own identity. */
internal class Player(val id: Int, val source: String)

internal class MediaSessions(private val ownPackage: String) {
    private val open = mutableMapOf<Int, Player>()
    private var overflow = false

    val player: Player? get() = if (overflow) null else open.values.singleOrNull()

    // Android 14+ can supply a verified sender when the broadcaster shares
    // its identity. Never accept conflicting names, ourselves or session zero.
    fun announce(id: Int, source: String?, sender: String?, media: Boolean): Boolean {
        if (id <= 0 || overflow) return false
        if (source.isNullOrBlank() || source.length > 255 || source == ownPackage ||
            (sender != null && sender != source)
        ) return false
        if (!media) return close(id, source, sender)
        if (open[id]?.source == source) return false
        if (id !in open && open.size >= 8) {
            // Don't mistake the last tracked session for the only one playing.
            open.clear()
            overflow = true
            return true
        }
        open[id] = Player(id, source)
        return true
    }

    fun close(id: Int, source: String? = null, sender: String? = null): Boolean {
        val current = open[id] ?: return false
        // An old player may send CLOSE after Android has reassigned the ID.
        if (source != null && current.source != source || sender != null && current.source != sender) return false
        open.remove(id)
        return true
    }

    fun clear() {
        open.clear()
        overflow = false
    }
}

internal data class MediaPlayback(
    val routed: Boolean,
    val interrupted: Boolean,
    val playing: Boolean,
    val multiple: Boolean = false,
    val starting: Boolean = false
) {
    fun standby(player: Player?): MediaStatus? = when {
        interrupted || multiple -> MediaStatus.SUSPENDED
        !routed -> MediaStatus.WRONG_ROUTE
        !playing -> MediaStatus.WAITING
        player == null -> MediaStatus.NEED_PLAYER
        else -> null
    }
}

internal interface MediaEffect {
    fun controlled(): Boolean
    fun update(curve: MediaCurve)
    fun release()
}

/** Confined to the effect worker. One player, one active effect, no global mix. */
internal class MediaEngine(private val create: (Int, MediaCurve) -> MediaEffect) {
    private var owner: Player? = null
    private var effect: MediaEffect? = null
    private var applied: MediaCurve? = null

    fun evaluate(playback: MediaPlayback, player: Player?, curve: MediaCurve): MediaStatus {
        val idle = playback.standby(player)
        if (idle != null || player == null || player.id <= 0 || curve.neutral) {
            stop()
            return if (curve.neutral) MediaStatus.FLAT else idle ?: MediaStatus.UNAVAILABLE
        }
        if (owner !== player) stop()
        try {
            val live = effect
            if (live == null) {
                // Unsupported sessions stay unavailable until the player or
                // routing state changes. Never recreate effects on every tick.
                if (owner === player) return MediaStatus.UNAVAILABLE
                owner = player
                effect = create(player.id, curve)
                check(effect?.controlled() == true)
            } else {
                check(live.controlled())
                if (applied != curve) {
                    live.update(curve)
                    check(live.controlled())
                }
            }
            applied = curve
            return MediaStatus.ACTIVE
        } catch (_: Exception) {
            release()
            return MediaStatus.UNAVAILABLE
        }
    }

    private fun release() {
        val old = effect
        effect = null
        applied = null
        if (old != null) runCatching { old.release() }
    }

    fun stop() {
        owner = null
        release()
    }
}
