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

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleSettings

/** Owned by one running service. All audio actions run on the main looper. */
internal class MediaController(
    private val audio: AudioManager,
    private val isCurrent: (AudioOwner) -> Boolean,
    private val musicPlayed: () -> Unit
) : MediaOutput {
    private val handler = Handler(Looper.getMainLooper())
    private val playback = AccessoryPlayback(this, SystemClock::elapsedRealtime)
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var closed = false
    private var active = false
    private var ignoreUntil = 0L
    private val onStart = Runnable {
        if (canTakeOver()) musicPlayed()
    }

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (closed) return
            val playingMedia = hasMedia(configs)
            if (playingMedia == active) return
            active = playingMedia
            handler.removeCallbacks(onStart)
            if (active) {
                playback.playbackStarted()
                if (SystemClock.elapsedRealtime() >= ignoreUntil) handler.postDelayed(onStart, 250)
            }
        }
    }

    private fun hasMedia(configs: List<AudioPlaybackConfiguration>?) = configs.orEmpty().any {
        val attributes = it.audioAttributes
        attributes.usage == AudioAttributes.USAGE_MEDIA &&
            (attributes.contentType == AudioAttributes.CONTENT_TYPE_MUSIC ||
                attributes.contentType == AudioAttributes.CONTENT_TYPE_MOVIE)
    }

    fun start() {
        if (closed) return
        safely(Unit) { audio.registerAudioPlaybackCallback(callback, handler) }
        // A service restart mid-track is not a new request to take over another host's call.
        // If the initial query fails, wait for silence before treating playback as new.
        active = safely(true) { hasMedia(audio.activePlaybackConfigurations) }
    }

    fun close() {
        if (closed) return
        playback.release()
        closed = true
        safely(Unit) { audio.unregisterAudioPlaybackCallback(callback) }
        handler.removeCallbacksAndMessages(null)
    }

    private inline fun <T> safely(fallback: T, action: () -> T): T = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("MediaController", "Audio service unavailable", e)
        fallback
    }

    private fun output() = safely(null) { audio.getAudioDevicesForAttributes(music).singleOrNull() }

    override fun routedTo(owner: AudioOwner): Boolean {
        if (closed || !isCurrent(owner)) return false
        val output = output() ?: return false
        return (output.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            output.type == AudioDeviceInfo.TYPE_BLE_HEADSET) &&
            owner.address.value.equals(output.address, ignoreCase = true)
    }

    fun canTakeOver(): Boolean {
        if (closed || !active || SystemClock.elapsedRealtime() < ignoreUntil || !playing()) return false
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

    private fun key(code: Int) = safely(false) {
        handler.removeCallbacks(onStart)
        ignoreUntil = SystemClock.elapsedRealtime() + 800
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        true
    }

    override fun pause() = key(KeyEvent.KEYCODE_MEDIA_PAUSE)
    override fun play() { key(KeyEvent.KEYCODE_MEDIA_PLAY) }

    private val step = object : Runnable {
        override fun run() {
            if (closed) return
            playback.tick()
            if (playback.ramping) handler.postDelayed(this, 40)
        }
    }

    fun conversation(owner: AudioOwner, phase: Int, settings: AppleSettings) {
        playback.conversation(owner, phase, settings)
        if (playback.ramping && !handler.hasCallbacks(step)) handler.post(step)
    }

    fun removed(owner: AudioOwner) = playback.removed(owner)
    fun inserted(owner: AudioOwner) = playback.inserted(owner)
    fun routeReady(owner: AudioOwner) {
        playback.routeReady(owner)
        // On some phones A2DP announces connection before AudioManager exposes its new route.
        handler.postDelayed({ if (!closed) playback.routeReady(owner) }, 350)
    }
    fun release(address: MacAddress? = null) = playback.release(address)
}
