package me.kavishdevar.librepods.utils

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.ConversationLevel
import me.kavishdevar.librepods.core.devices.AppleSettings
import kotlin.math.abs

// At 40 ms per step, keep even 150-level Android streams within half a second.
private const val MAX_FADE_STEPS = 12

data class AudioOwner(val address: MacAddress, val session: Long)

interface MediaOutput {
    fun routedTo(owner: AudioOwner): Boolean
    fun readyToResume(owner: AudioOwner): Boolean = routedTo(owner)
    fun playing(): Boolean
    fun pause(): Boolean
    fun play()
    fun volume(): Int
    fun maximum(): Int
    fun adjust(level: Int): Boolean
}

/**
 * The music stream and media keys are shared by the entire phone. All events, including tick(),
 * run on one thread. Only the current route may acquire or restore them.
 */
class AccessoryPlayback(private val output: MediaOutput, private val now: () -> Long) {
    private class Pause(
        val owner: AudioOwner,
        val at: Long,
        var forSpeech: Boolean,
        var removed: Boolean,
        var waiting: Long? = null
    )
    private data class Fade(
        val owner: AudioOwner,
        val base: Int,
        var expected: Int,
        val target: Int,
        val restoring: Boolean = false
    ) {
        // Both endpoints are non-negative. Round the stride up, then clamp the last
        // step instead of overshooting or extending the animation on fine scales.
        private val stride = 1 + (abs(target - expected) - 1) / MAX_FADE_STEPS
        fun next() = expected + (target - expected).coerceIn(-stride, stride)
    }

    private var pause: Pause? = null
    private var fade: Fade? = null
    private var overridden: AudioOwner? = null
    val ramping: Boolean get() = fade?.run { target != expected } == true
    val awaitingRoute: AudioOwner? get() = pause?.takeIf { !it.forSpeech && it.waiting != null }?.owner

    fun playbackStarted() {
        // The user or another app has taken control. Never issue a later matching play.
        pause?.let { if (it.forSpeech) overridden = it.owner }
        pause = null
    }

    fun volumeSelected(owner: AudioOwner) {
        // Android can apply a Bluetooth volume command asynchronously or clamp it
        // at a limit. An explicit press still takes priority over the next fade tick.
        if (fade?.owner == owner) manualOverride(owner)
    }

    fun removed(owner: AudioOwner) {
        if (fade?.owner == owner) releaseVolume()
        val previous = pause
        if (previous?.owner == owner) {
            previous.removed = true
            previous.waiting = null
        } else if (output.routedTo(owner) && output.playing() && output.pause()) {
            pause = Pause(owner, now(), forSpeech = false, removed = true)
        }
    }

    fun inserted(owner: AudioOwner) {
        val previous = pause?.takeIf { it.removed && it.owner == owner } ?: return
        previous.removed = false
        previous.waiting = now()
        routeReady(owner)
    }

    fun stopEarDetection(owner: AudioOwner) {
        // Cancelling a pending insertion must leave an independent speech fade or pause alone.
        val held = pause ?: return
        if (held.owner == owner && (held.removed || held.waiting != null)) pause = null
    }

    fun routeReady(owner: AudioOwner) {
        val previous = pause?.takeIf { it.owner == owner && !it.forSpeech } ?: return
        val waiting = previous.waiting ?: return
        if (now() - waiting !in 0L..8_000L || now() - previous.at !in 0L..120_000L) {
            pause = null
            return
        }
        if (!output.readyToResume(owner)) return
        pause = null
        if (!output.playing()) output.play()
    }

    fun conversation(owner: AudioOwner, phase: Int, settings: AppleSettings) {
        when {
            ConversationLevel.speaking(phase) -> lower(owner, phase, settings)
            ConversationLevel.finished(phase) -> finish(owner)
        }
    }

    private fun lower(owner: AudioOwner, phase: Int, settings: AppleSettings) {
        if (overridden == owner) return
        // Speech and removal overlap. Remember both reasons on the original pause,
        // even if ear detection has temporarily disconnected the audio profile.
        pause?.takeIf { it.owner == owner }?.let { previous ->
            if (settings.conversationAwarenessPauseMusicEnabled) {
                previous.forSpeech = true
            }
            return
        }
        if (!output.routedTo(owner)) return
        if (fade?.owner != owner) {
            fade = null
            if (!output.playing()) return
            if (settings.conversationAwarenessPauseMusicEnabled) {
                if (output.pause()) pause = Pause(owner, now(), forSpeech = true, removed = false)
                return
            }
        }
        val current = output.volume()
        val maximum = output.maximum()
        if (maximum <= 0 || current !in 0..maximum) return
        val old = fade
        if (old != null && current != old.expected) return manualOverride(owner)
        val normal = settings.conversationAwarenessVolume.toInt().coerceIn(0, 100)
        val percent = if (phase == 2) settings.conversationAwarenessReducedVolume.toInt().coerceIn(0, normal)
            else normal
        val plan = VolumeRampPlan(NativeConversationVolume.lower(current, maximum, old?.base ?: -1,
            percent, settings.relativeConversationAwarenessVolumeEnabled, old?.restoring == true))
        fade = Fade(owner, old?.base ?: plan.start, plan.start, plan.target)
    }

    fun finish(owner: AudioOwner) {
        if (overridden == owner) overridden = null
        val paused = pause
        if (paused?.owner == owner && paused.forSpeech) {
            paused.forSpeech = false
            if (paused.waiting != null) {
                // Speech may overlap a reconnect. Keep the insertion time as the
                // deadline's origin, even when several speech reports arrive.
                routeReady(owner)
            } else if (!paused.removed) {
                pause = null
                if (now() - paused.at in 0L..120_000L && output.readyToResume(owner) && !output.playing()) output.play()
            }
        }
        val current = fade?.takeIf { it.owner == owner && !it.restoring } ?: return
        if (!output.routedTo(owner) || output.volume() != current.expected) {
            fade = null
            return
        }
        val maximum = output.maximum()
        if (maximum <= 0 || current.expected > maximum) {
            fade = null
            return
        }
        val plan = VolumeRampPlan(NativeConversationVolume.restore(current.expected, maximum, current.base))
        fade = if (current.expected == plan.target) null else current.copy(target = plan.target, restoring = true)
    }

    fun tick() {
        val current = fade ?: return
        if (!output.routedTo(current.owner)) {
            fade = null
            return
        }
        if (current.expected != output.volume()) return manualOverride(current.owner)
        if (!ramping) return
        val next = current.next()
        if (!output.adjust(next)) return manualOverride(current.owner)
        current.expected = next
        if (current.restoring && !ramping) fade = null
    }

    private fun manualOverride(owner: AudioOwner) {
        if (fade?.restoring != true) overridden = owner
        fade = null
    }

    private fun releaseVolume() {
        val active = fade ?: return
        fade = null
        if (output.routedTo(active.owner) && output.volume() == active.expected && active.expected != active.base) {
            val maximum = output.maximum()
            if (maximum > 0) output.adjust(active.base.coerceAtMost(maximum))
        }
    }

    /** Disconnect and service shutdown may restore volume on the same route, never start playback. */
    fun release(address: MacAddress? = null) {
        if (address == null || pause?.owner?.address == address) pause = null
        if (address == null || overridden?.address == address) overridden = null
        if (address == null || fade?.owner?.address == address) releaseVolume()
    }
}

@JvmInline
private value class VolumeRampPlan(private val packed: Long) {
    val start: Int get() = packed.toInt() and Int.MAX_VALUE
    val target: Int get() = (packed ushr 32).toInt() and Int.MAX_VALUE
}

private object NativeConversationVolume {
    init { System.loadLibrary("librepods_core") }
    external fun lower(current: Int, maximum: Int, previousBase: Int, percent: Int,
        relative: Boolean, restoring: Boolean): Long
    external fun restore(current: Int, maximum: Int, base: Int): Long
}
