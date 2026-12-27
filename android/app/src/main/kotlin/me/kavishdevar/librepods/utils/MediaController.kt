/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.utils

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.ConversationLevel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.services.PhoneCallWindow

/** Owned by one running service. All audio actions run on the main looper. */
internal class MediaController(
    private val audio: AudioManager,
    private val isCurrent: (AudioOwner) -> Boolean,
    private val interactiveUnlocked: () -> Boolean = { false },
    private val mayResumeA2dp: (MacAddress) -> Boolean = { true },
    private val musicPlayed: () -> Unit
) : MediaOutput {
    private val handler = Handler(Looper.getMainLooper())
    private val playback = AccessoryPlayback(this, SystemClock::elapsedRealtime)
    private val unconfirmed = MutableStateFlow<AudioOwner?>(null)
    val unconfirmedVolume = unconfirmed.asStateFlow()
    val volumeRestore get() = playback.volumeRestore
    private val calls = PhoneCallWindow()
    val callActive get() = calls.busy
    // Read by the Bluetooth dispatcher as well as the main looper.
    fun callBlocked(receivedAt: Long) = calls.blocks(receivedAt)
    private val music = musicAttributes()
    private var closed = false
    private var started = false
    private var observingMode = false
    private var active = false
    private var confirmed = false
    private var ignoreUntil = 0L
    private var nextAssistantAt = 0L
    private var lastVolumeOwner: AudioOwner? = null
    private var nextVolumeAt = 0L
    private val onStart = Runnable {
        if (closed) return@Runnable
        // Playback callbacks are snapshots. A burst can start with an empty list or end
        // with stale media attributes. Confirm the settled stream before taking over.
        val wasPlaying = confirmed
        updateMedia(safely(false) { hasMedia(audio.activePlaybackConfigurations) })
        confirmed = active
        if (!wasPlaying && canTakeOver()) musicPlayed()
    }

    private fun updateMedia(media: Boolean) {
        if (media && !active) playback.playbackStarted()
        active = media
    }

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (closed) return
            val playingMedia = hasMedia(configs)
            if (playingMedia && active) return
            updateMedia(playingMedia)
            // A transient empty config while music keeps playing isn't a new play request.
            if (!active && !playing()) confirmed = false
            if (active && SystemClock.elapsedRealtime() < ignoreUntil) confirmed = true
            handler.removeCallbacks(onStart)
            handler.postDelayed(onStart, 250)
        }
    }

    private fun hasMedia(configs: List<AudioPlaybackConfiguration>?) = configs.orEmpty().any {
        val attributes = it.audioAttributes
        // OpenSL ES players can leave the content type unset. Keep the media usage gate
        // and exclude speech so Live Translation and Live Listen never request a takeover.
        attributes.usage == AudioAttributes.USAGE_MEDIA &&
            (attributes.contentType == AudioAttributes.CONTENT_TYPE_MUSIC ||
                attributes.contentType == AudioAttributes.CONTENT_TYPE_MOVIE ||
                attributes.contentType == AudioAttributes.CONTENT_TYPE_UNKNOWN)
    }

    private val modeListener = AudioManager.OnModeChangedListener { mode ->
        if (!closed && calls.audioMode(mode != AudioManager.MODE_NORMAL, SystemClock.elapsedRealtime())) {
            interruptPlayback()
        }
    }

    fun phoneCallChanged(busy: Boolean) {
        if (!closed && calls.update(busy, SystemClock.elapsedRealtime())) interruptPlayback()
    }

    private fun interruptPlayback() {
        handler.removeCallbacks(checkRoute)
        handler.removeCallbacks(onStart)
        handler.removeCallbacks(step)
        release()
    }

    private fun normalMode() = !callActive.value && safely(false) { audio.mode == AudioManager.MODE_NORMAL }

    fun start() {
        if (closed || started) return
        started = true
        observingMode = safely(false) {
            audio.addOnModeChangedListener({ command -> handler.post(command) }, modeListener)
            true
        }
        if (observingMode) safely(Unit) { modeListener.onModeChanged(audio.mode) }
        safely(Unit) { audio.registerAudioPlaybackCallback(callback, handler) }
        // A service restart mid-track is not a new request to take over another host's call.
        // If the initial query fails, wait for silence before treating playback as new.
        active = safely(true) { hasMedia(audio.activePlaybackConfigurations) }
        confirmed = active
    }

    fun close() {
        if (closed) return
        release()
        closed = true
        if (started) safely(Unit) { audio.unregisterAudioPlaybackCallback(callback) }
        if (observingMode) safely(Unit) { audio.removeOnModeChangedListener(modeListener) }
        handler.removeCallbacksAndMessages(null)
    }

    private inline fun <T> safely(fallback: T, action: () -> T): T = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("MediaController", "Audio service unavailable", e)
        fallback
    }

    private fun output() = safely(null) { audio.getAudioDevicesForAttributes(music).singleOrNull() }

    override fun routedTo(owner: AudioOwner) = matchesOutput(owner, resuming = false)
    override fun readyToResume(owner: AudioOwner) = matchesOutput(owner, resuming = true)

    private fun matchesOutput(owner: AudioOwner, resuming: Boolean): Boolean {
        if (closed || !isCurrent(owner)) return false
        val output = output() ?: return false
        val classic = output.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        if (!classic && output.type != AudioDeviceInfo.TYPE_BLE_HEADSET) return false
        return owner.address.value.equals(output.address, ignoreCase = true) &&
            (!resuming || !classic || mayResumeA2dp(owner.address))
    }

    fun canTakeOver(): Boolean {
        if (closed || !active || SystemClock.elapsedRealtime() < ignoreUntil || !playing() || !normalMode()) return false
        return when (output()?.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> true
            else -> false
        }
    }

    override fun playing() = safely(false) { audio.isMusicActive }
    override fun volume() = safely(-1) { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }
    override fun maximum() = safely(0) { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    override fun adjust(level: Int) = safely(false) {
        if (audio.isVolumeFixed) return@safely false
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
        true
    }

    override fun volumeReadback(owner: AudioOwner, confirmed: Boolean) {
        if (!confirmed) unconfirmed.value = owner
        else if (unconfirmed.value == owner) unconfirmed.value = null
    }

    private fun key(code: Int, ignoreFor: Long = 800L) = safely(false) {
        handler.removeCallbacks(onStart)
        ignoreUntil = maxOf(ignoreUntil, SystemClock.elapsedRealtime() + ignoreFor)
        dispatchMediaPress(code, audio::dispatchMediaKeyEvent)
        true
    }

    /** Revoke a pending resume even if Android has already changed outputs. Only pause
     * live media still routed to this pair, and never acquire a matching play request. */
    fun handoff(owner: AudioOwner, receivedAt: Long, current: () -> Boolean): Boolean {
        if (closed || !isCurrent(owner)) return false
        release(owner.address)
        if (!active || !playing() || !normalMode() ||
            !safely(false) { hasMedia(audio.activePlaybackConfigurations) } ||
            !routedTo(owner) || calls.blocks(receivedAt) || !current() ||
            SystemClock.elapsedRealtime() - receivedAt !in 0L..1_000L) return false
        return key(KeyEvent.KEYCODE_MEDIA_PAUSE, ignoreFor = 3_000L)
    }

    fun canStartHeadMedia(owner: AudioOwner) =
        safely(false, interactiveUnlocked) && normalMode() && routedTo(owner)

    fun headMedia(owner: AudioOwner, action: StemAction, receivedAt: Long, current: () -> Boolean) =
        action in HeadMediaActions.choices && stem(owner, action, receivedAt) {
            safely(false, interactiveUnlocked) && current()
        }

    /** Physical presses and foreground gestures use the phone's current media route. The route and mode
     * lookups can cross Binder. Recheck the originating session, binding and event age last. */
    fun stem(owner: AudioOwner, action: StemAction, receivedAt: Long, current: () -> Boolean): Boolean {
        val assistant = action == StemAction.HEADSET_ASSISTANT
        if (assistant && (SystemClock.elapsedRealtime() < nextAssistantAt ||
                !safely(false, interactiveUnlocked))) return false
        if (action.isVolume && (lastVolumeOwner == owner && SystemClock.elapsedRealtime() < nextVolumeAt ||
                !safely(false) { !audio.isVolumeFixed })) return false
        if (!routedTo(owner) || !normalMode() || calls.blocks(receivedAt) ||
            !current() || SystemClock.elapsedRealtime() - receivedAt !in 0L..1_000L) return false
        val code = when (action) {
            StemAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            StemAction.NEXT_TRACK -> KeyEvent.KEYCODE_MEDIA_NEXT
            StemAction.PREVIOUS_TRACK -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            StemAction.HEADSET_ASSISTANT -> KeyEvent.KEYCODE_HEADSETHOOK
            StemAction.VOLUME_UP, StemAction.VOLUME_DOWN -> return volumeStep(owner, action)
            else -> return false
        }
        if (assistant) nextAssistantAt = SystemClock.elapsedRealtime() + 1_000L
        if (!key(code)) return false
        // An explicit control supersedes an ear-insertion or conversation auto-resume.
        playback.playbackStarted()
        return true
    }

    private fun volumeStep(owner: AudioOwner, action: StemAction): Boolean = safely(false) {
        // A duplicate report must not accelerate into a sustained volume change.
        lastVolumeOwner = owner
        nextVolumeAt = SystemClock.elapsedRealtime() + 180L
        audio.adjustStemVolume(action)
        playback.volumeSelected(owner)
        true
    }

    override fun pause() = normalMode() && key(KeyEvent.KEYCODE_MEDIA_PAUSE)
    override fun play() { if (normalMode()) key(KeyEvent.KEYCODE_MEDIA_PLAY) }

    private val step = object : Runnable {
        override fun run() {
            if (closed) return
            playback.tick()
            if (playback.ramping) handler.postDelayed(this, 40)
        }
    }

    fun conversation(owner: AudioOwner, phase: Int, settings: AppleSettings) {
        if (closed || callActive.value || (ConversationLevel.speaking(phase) && !normalMode())) return
        playback.conversation(owner, phase, settings)
        if (playback.ramping && !handler.hasCallbacks(step)) handler.post(step)
        scheduleRouteCheck(owner)
    }

    fun restoreConversationVolume(request: ConversationRestore) {
        if (closed || !normalMode() || calls.blocks(SystemClock.elapsedRealtime())) return
        if (playback.restoreVolume(request) && !handler.hasCallbacks(step)) handler.post(step)
    }

    // A2DP may already be connected, or announce connection before AudioManager has
    // switched routes. Only poll during AccessoryPlayback's bounded re-insertion window.
    private val checkRoute = object : Runnable {
        override fun run() {
            val owner = playback.awaitingRoute ?: return
            if (closed || !isCurrent(owner)) return
            playback.routeReady(owner)
            if (playback.awaitingRoute == owner) handler.postDelayed(this, 350)
        }
    }

    fun removed(owner: AudioOwner) = playback.removed(owner)
    fun stopEarDetection(owner: AudioOwner) = playback.stopEarDetection(owner)
    fun inserted(owner: AudioOwner) {
        playback.inserted(owner)
        scheduleRouteCheck(owner)
    }

    private fun scheduleRouteCheck(owner: AudioOwner) {
        if (playback.awaitingRoute == owner && !handler.hasCallbacks(checkRoute)) handler.postDelayed(checkRoute, 350)
    }
    fun routeReady(owner: AudioOwner) = playback.routeReady(owner)
    fun release(address: MacAddress? = null) {
        if (address == null || unconfirmed.value?.address == address) unconfirmed.value = null
        playback.release(address)
    }
}

internal fun AudioManager.adjustStemVolume(action: StemAction) {
    val direction = when (action) {
        StemAction.VOLUME_UP -> AudioManager.ADJUST_RAISE
        StemAction.VOLUME_DOWN -> AudioManager.ADJUST_LOWER
        else -> return
    }
    adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
}

/**
 * Only the explicit headset-assistant binding requests a long press. Android owns
 * the resulting action. Never also launch an activity or try a second media key.
 */
internal fun dispatchMediaPress(code: Int, send: (KeyEvent) -> Unit) {
    val down = SystemClock.uptimeMillis()
    fun event(action: Int, repeat: Int = 0, flags: Int = 0) = KeyEvent(
        down, SystemClock.uptimeMillis(), action, code, repeat, 0,
        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD
    )
    send(event(KeyEvent.ACTION_DOWN))
    var completed = false
    try {
        if (code == KeyEvent.KEYCODE_HEADSETHOOK) {
            send(event(KeyEvent.ACTION_DOWN, repeat = 1, flags = KeyEvent.FLAG_LONG_PRESS))
        }
        completed = true
    } finally {
        send(event(KeyEvent.ACTION_UP, flags = if (completed) 0 else KeyEvent.FLAG_CANCELED))
    }
}
