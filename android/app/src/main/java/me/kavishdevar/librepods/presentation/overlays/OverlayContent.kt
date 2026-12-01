package me.kavishdevar.librepods.presentation.overlays

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.widget.ImageView
import android.widget.VideoView
import androidx.core.view.isVisible
import me.kavishdevar.librepods.data.Battery

internal fun showOverlayArtwork(video: VideoView, image: ImageView, artwork: Int?, play: VideoView.() -> Unit) {
    if (artwork != null) {
        video.stopPlayback()
        video.isVisible = false
        image.setImageResource(artwork)
        image.isVisible = true
    } else {
        image.isVisible = false
        video.isVisible = true
        video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
        video.play()
    }
}

@Suppress("DEPRECATION")
internal fun Intent.overlayBatteries(): ArrayList<Battery>? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableArrayListExtra("data", Battery::class.java)
    else getParcelableArrayListExtra("data")

internal val overlayReceiverFlags: Int?
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Context.RECEIVER_EXPORTED else null

@SuppressLint("UnspecifiedRegisterReceiverFlag")
internal fun Context.registerOverlayReceiver(receiver: BroadcastReceiver?, filter: IntentFilter) {
    val flags = overlayReceiverFlags
    if (flags == null) registerReceiver(receiver, filter) else registerReceiver(receiver, filter, flags)
}

internal inline fun updateOverlay(action: () -> Unit) {
    try {
        action()
    } catch (error: Exception) {
        error.printStackTrace()
    }
}
