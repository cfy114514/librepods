package me.kavishdevar.librepods.audio

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock

internal val speechAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

internal fun pcm16Format(rate: Int, channelMask: Int): AudioFormat = AudioFormat.Builder()
    .setSampleRate(rate).setChannelMask(channelMask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()

internal fun AudioTrack.isRoutedOnlyTo(device: AudioDeviceInfo): Boolean =
    if (Build.VERSION.SDK_INT >= 36) routedDevices.let { it.isNotEmpty() && it.all { route -> route.id == device.id } }
    else routedDevice?.id == device.id

/** A streaming stop can play buffered speech after a route change. Discard it immediately. */
internal fun AudioTrack.discardAndRelease() {
    runCatching { pause() }
    runCatching { flush() }
    runCatching { release() }
}

/** Write only silence until Android confirms the requested route. Count it for playback draining. */
internal fun AudioTrack.startOn(
    device: AudioDeviceInfo, thresholdFrames: Int, silence: ShortArray, active: () -> Boolean,
    routeError: () -> Exception, writeError: () -> Exception
): Long {
    setStartThresholdInFrames(thresholdFrames)
    play()
    var queued = 0L
    val deadline = SystemClock.elapsedRealtime() + 1500
    while (active() && !isRoutedOnlyTo(device)) {
        if (SystemClock.elapsedRealtime() >= deadline) throw routeError()
        val written = write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING)
        if (written < 0) throw writeError()
        queued += written
        Thread.sleep(4)
    }
    return queued
}
