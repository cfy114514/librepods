package me.kavishdevar.librepods.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.ConversationLevel
import me.kavishdevar.librepods.core.devices.AppleSettings
import kotlin.math.abs

// At 40 ms per step, even a 150-level stream normally settles within half a second.
private const val MAX_FADE_STEPS = 12
private const val READBACK_WINDOW_MS = 240L

data class AudioOwner(val address: MacAddress, val session: Long)

/** A single opportunity to restore the volume of a specific confirmed adjustment. */
class ConversationRestore internal constructor(val owner: AudioOwner)

interface MediaOutput {
    fun routedTo(owner: AudioOwner): Boolean
    fun readyToResume(owner: AudioOwner): Boolean = routedTo(owner)
    fun playing(): Boolean
    fun pause(): Boolean
    fun play()
    fun volume(): Int
    fun maximum(): Int
    fun adjust(level: Int): Boolean
    fun volumeReadback(owner: AudioOwner, confirmed: Boolean) {}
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
        val scale: Int,
        var expected: Int,
        val target: Int,
        val restoring: Boolean = false,
        var pendingFrom: Int = -1,
        var sentAt: Long = 0L
    ) {
        // Both endpoints are non-negative. Round the stride up, then clamp the last
        // step instead of overshooting or extending the animation on fine scales.
        private val stride = 1 + (abs(target - expected) - 1) / MAX_FADE_STEPS
        val awaitingChange get() = pendingFrom >= 0
        fun next() = expected + (target - expected).coerceIn(-stride, stride)
    }

    private val offered = MutableStateFlow<ConversationRestore?>(null)
    val volumeRestore = offered.asStateFlow()
    private var pause: Pause? = null
    private var fade: Fade? = null
        set(value) {
            field = value
            updateRestore()
        }
    private var overridden: AudioOwner? = null
    val ramping: Boolean get() = fade?.run { target != expected || awaitingChange } == true
    val awaitingRoute: AudioOwner? get() = pause?.takeIf { !it.forSpeech && it.waiting != null }?.owner

    private fun updateRestore() {
        val active = fade
        offered.value = if (active != null && !active.restoring && !ramping && active.expected < active.base)
            ConversationRestore(active.owner) else null
    }

    /** Some headphones never report the end of speech. Only a user can end it early. */
    fun restoreVolume(request: ConversationRestore): Boolean {
        val current = fade ?: return false
        if (offered.value !== request) return false
        if (!output.readyToResume(current.owner) || output.maximum() != current.scale ||
            output.volume() != current.expected) {
            manualOverride(current.owner)
            return false
        }
        // Retire subsequent stages of the same phrase. No media key is involved.
        overridden = current.owner
        fade = current.copy(target = current.base, restoring = true)
        return true
    }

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
        if (old != null && (old.scale != maximum || !acceptsVolume(old, current))) return manualOverride(owner)
        val normal = settings.conversationAwarenessVolume.toInt().coerceIn(0, 100)
        val percent = if (phase == 2) settings.conversationAwarenessReducedVolume.toInt().coerceIn(0, normal)
            else normal
        val plan = VolumeRampPlan(NativeConversationVolume.lower(old?.expected ?: current, maximum, old?.base ?: -1,
            percent, settings.relativeConversationAwarenessVolumeEnabled, old?.restoring == true))
        // A second phase can change the goal while the first write is still in flight.
        fade = old?.copy(target = plan.target, restoring = false)
            ?: Fade(owner, plan.start, maximum, plan.start, plan.target)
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
        if (!output.routedTo(owner) || !acceptsVolume(current, output.volume())) {
            fade = null
            return
        }
        val maximum = output.maximum()
        if (maximum != current.scale) {
            fade = null
            return
        }
        val plan = VolumeRampPlan(NativeConversationVolume.restore(current.expected, maximum, current.base))
        fade = if (current.expected == plan.target && !current.awaitingChange) null
            else current.copy(target = plan.target, restoring = true)
    }

    // setStreamVolume has no success result and can be ignored in the background.
    // Only the previous value is a candidate for a delayed update. An unrelated
    // change belongs to the user. Never retry a write or infer why it failed.
    private fun acceptsVolume(current: Fade, level: Int): Boolean {
        if (!current.awaitingChange) return level == current.expected
        if (level == current.expected) {
            current.pendingFrom = -1
            output.volumeReadback(current.owner, true)
            return true
        }
        if (level == current.pendingFrom) {
            if (now() - current.sentAt in 0L until READBACK_WINDOW_MS) return true
            output.volumeReadback(current.owner, false)
        }
        return false
    }

    fun tick() {
        val current = fade ?: return
        if (!output.routedTo(current.owner)) {
            fade = null
            return
        }
        if (!acceptsVolume(current, output.volume())) return manualOverride(current.owner)
        if (current.awaitingChange) return
        if (current.expected == current.target) {
            if (current.restoring) fade = null else updateRestore()
            return
        }
        val next = current.next()
        if (!output.adjust(next)) {
            output.volumeReadback(current.owner, false)
            return manualOverride(current.owner)
        }
        current.pendingFrom = current.expected
        current.sentAt = now()
        current.expected = next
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
            if (maximum == active.scale) output.adjust(active.base)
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

internal object NativeConversationVolume {
    init { System.loadLibrary("librepods_core") }
    external fun lower(current: Int, maximum: Int, previousBase: Int, percent: Int,
        relative: Boolean, restoring: Boolean): Long
    external fun restore(current: Int, maximum: Int, base: Int): Long
}
