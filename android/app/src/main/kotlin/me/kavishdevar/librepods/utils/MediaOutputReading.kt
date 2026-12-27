package me.kavishdevar.librepods.utils

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.annotation.WorkerThread

internal fun musicAttributes(): AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
    .build()

internal enum class MediaDestination { THIS_PAIR, PHONE, OTHER, UNKNOWN }

/** A media routing decision, not evidence of playback. No device identifiers leave this read. */
internal data class MediaOutputReading(
    val destination: MediaDestination = MediaDestination.UNKNOWN,
    val silenced: Boolean = false
)

private fun String.usableAddress(): Boolean =
    this != "02:00:00:00:00:00" && this != "00:00:00:00:00:00" && this != "FF:FF:FF:FF:FF:FF" &&
        BluetoothAdapter.checkBluetoothAddress(this)

internal fun AudioDeviceInfo.destination(peer: String): MediaDestination = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> MediaDestination.PHONE
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> {
        val target = address.uppercase()
        when {
            !target.usableAddress() -> MediaDestination.UNKNOWN
            target == peer -> MediaDestination.THIS_PAIR
            else -> MediaDestination.OTHER
        }
    }
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC,
    AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL ->
        MediaDestination.OTHER
    else -> MediaDestination.UNKNOWN
}

private inline fun <T> audioValue(read: () -> T): T? = try {
    read()
} catch (_: RuntimeException) {
    null
}

@WorkerThread
internal fun readMediaOutput(context: Context, selectedPeer: String): MediaOutputReading {
    fun allowed() = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    val peer = selectedPeer.uppercase()
    if (!peer.usableAddress() || !allowed()) return MediaOutputReading()
    val audio = context.getSystemService(AudioManager::class.java) ?: return MediaOutputReading()
    val destination = audioValue {
        audio.getAudioDevicesForAttributes(musicAttributes()).singleOrNull()?.destination(peer)
    }
    val silenced = audioValue { audio.isStreamMute(AudioManager.STREAM_MUSIC) } == true ||
        audioValue { audio.getStreamVolume(AudioManager.STREAM_MUSIC) } == 0
    return if (allowed()) MediaOutputReading(destination ?: MediaDestination.UNKNOWN, silenced)
    else MediaOutputReading()
}
