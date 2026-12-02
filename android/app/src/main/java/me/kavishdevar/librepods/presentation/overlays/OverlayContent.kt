package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.ImageView
import android.widget.VideoView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BroadcastUpdates

internal fun overlayLayout(width: Int, edge: Int, flags: Int) =
    LayoutParams(width, LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags or LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = edge or Gravity.CENTER_HORIZONTAL
    }

internal fun showOverlayArtwork(video: VideoView, image: ImageView, artwork: Int?, movie: Int) {
    image.isVisible = artwork != null
    video.isVisible = artwork == null
    if (artwork != null) {
        video.stopPlayback()
        image.setImageResource(artwork)
    } else {
        video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
        video.setVideoURI("android.resource://me.kavishdevar.librepods/$movie".toUri())
        video.setOnPreparedListener { it.isLooping = true }
        video.start()
    }
}

private fun attempt(action: () -> Unit): Boolean = try {
    action()
    true
} catch (error: Exception) {
    Log.w("OverlayWindow", "Window update failed", error)
    false
}

@Suppress("DEPRECATION")
private fun Intent.batteries(): ArrayList<Battery>? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra("data", Battery::class.java)
    else getParcelableArrayListExtra("data")

internal class OverlayWindow(
    private val view: View,
    private val video: VideoView,
    private val timeoutMs: Long,
    onTimeout: () -> Unit,
    private val onClosing: () -> Unit = {},
    private val onRemoved: () -> Unit = {}
) {
    private val manager = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable(onTimeout)
    private var updates: BroadcastUpdates? = null
    private var layout: LayoutParams? = null
    private var closing = false
    private var opened = false

    val isVisible get() = view.parent != null && view.isVisible
    val isOpen get() = opened && !closing

    fun open(owner: Context, params: LayoutParams, watchDisconnect: Boolean = false,
             onBattery: (List<Battery>) -> Unit, onAttached: () -> Unit = {}, prepare: () -> Unit): Boolean {
        if (layout != null || view.parent != null) return false
        layout = params
        opened = attempt {
            view.isVisible = true
            prepare()
            manager.addView(view, params)
            val actions = buildList {
                add(AirPodsNotifications.BATTERY_DATA)
                if (watchDisconnect) add(AirPodsNotifications.DISCONNECT_RECEIVERS)
            }
            val flags = if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_EXPORTED else null
            updates = BroadcastUpdates(owner, actions, flags, active = { layout === params && !closing && updates != null }) { intent ->
                if (intent.action == AirPodsNotifications.DISCONNECT_RECEIVERS) stopUpdates()
                else intent.batteries()?.let(onBattery)
            }
            updates?.register()
            check(restartTimer()) { "Unable to schedule overlay timeout" }
            onAttached()
        }
        if (!opened) close(immediate = true) {}
        return opened
    }

    private fun stopUpdates() {
        updates?.let { attempt { it.close() } }
        updates = null
    }

    fun pauseTimer() = handler.removeCallbacks(timeout)

    fun restartTimer(): Boolean {
        pauseTimer()
        return handler.postDelayed(timeout, timeoutMs)
    }

    fun resize(height: Int) {
        val params = layout ?: return
        if (params.height == height) return
        val previous = params.height
        params.height = height
        if (!attempt { manager.updateViewLayout(view, params) }) params.height = previous
    }

    fun close(immediate: Boolean = false, exit: (onEnd: () -> Unit) -> Unit) {
        if (Looper.myLooper() != handler.looper) {
            handler.post { close(immediate, exit) }
            return
        }
        if (layout == null || (closing && !immediate)) return
        if (!closing) {
            closing = true
            pauseTimer()
            stopUpdates()
            attempt(onClosing)
            attempt { video.setOnPreparedListener(null) }
            attempt { video.stopPlayback() }
        }
        attempt { view.animate().cancel() }
        if (immediate || view.parent == null || !attempt { exit(::remove) }) remove()
    }

    private fun remove() {
        if (layout == null) return
        view.isVisible = false
        if (view.parent != null) attempt { manager.removeView(view) }
        layout = null
        closing = false
        val wasOpen = opened
        opened = false
        if (wasOpen) attempt(onRemoved)
    }
}
