// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import androidx.annotation.WorkerThread
import me.kavishdevar.librepods.utils.MediaDestination
import me.kavishdevar.librepods.utils.destination

/** Only standard, positive audio effect announcements. Never inspect app
 * processes, capture audio, request focus or try session 0. */
internal fun MediaSessions.event(intent: Intent, sender: String?): Boolean = try {
    val id = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
    when (intent.action) {
        AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION ->
            close(id, intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME), sender)
        AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
            val kind = if (intent.hasExtra(AudioEffect.EXTRA_CONTENT_TYPE))
                intent.getIntExtra(AudioEffect.EXTRA_CONTENT_TYPE, -1) else AudioEffect.CONTENT_TYPE_MUSIC
            announce(id, intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME), sender,
                kind == AudioEffect.CONTENT_TYPE_MUSIC || kind == AudioEffect.CONTENT_TYPE_MOVIE)
        }
        else -> false
    }
} catch (_: RuntimeException) {
    // An unreadable broadcast cannot establish safe ownership.
    clear()
    true
}

@Suppress("DEPRECATION") // getAudioDeviceInfo is the public per-player route check on API 31–35.
@WorkerThread
internal fun Context.readPlayer(
    audio: AudioManager,
    music: AudioAttributes,
    address: String,
    removedPorts: Set<Int> = emptySet(),
    blocked: () -> Boolean
): MediaPlayback {
    fun allowed() = checkSelfPermission(BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    val paused = MediaPlayback(routed = false, interrupted = true, playing = false)
    val elsewhere = MediaPlayback(routed = false, interrupted = false, playing = false)
    if (!allowed()) return elsewhere
    if (blocked() || audio.mode != AudioManager.MODE_NORMAL) return paused
    val route = audio.getAudioDevicesForAttributes(music).singleOrNull() ?: return elsewhere
    if (!route.isSink || route.id in removedPorts || route.destination(address.uppercase()) != MediaDestination.THIS_PAIR)
        return elsewhere
    val players = audio.activePlaybackConfigurations
    if (players.size > 1) return paused.copy(multiple = true)
    val playing = players.singleOrNull()
    if (playing != null) {
        val attributes = playing.audioAttributes
        if (attributes.usage != AudioAttributes.USAGE_MEDIA ||
            (attributes.contentType != AudioAttributes.CONTENT_TYPE_MUSIC &&
                attributes.contentType != AudioAttributes.CONTENT_TYPE_MOVIE &&
                attributes.contentType != AudioAttributes.CONTENT_TYPE_UNKNOWN)
        ) return paused
        // Android may anonymize the playback configuration. If there is an
        // explicit, conflicting player route, the system default cannot win.
        val output = playing.audioDeviceInfo
        if (output != null && (output.id != route.id || output.type != route.type ||
                output.destination(address.uppercase()) != MediaDestination.THIS_PAIR)) return elsewhere
    }
    val active = playing != null && audio.isMusicActive
    if (blocked() || !allowed()) return paused
    return MediaPlayback(routed = true, interrupted = false, playing = active, starting = playing != null && !active)
}
