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


package me.kavishdevar.librepods.presentation.overlays

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnEnd
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BroadcastUpdates
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.databinding.PopupWindowBinding

@SuppressLint("InflateParams", "ClickableViewAccessibility")
class PopupWindow(
    private val context: Context,
    private val onCloseCallback: () -> Unit = {}
) {
    private val views = PopupWindowBinding.inflate(LayoutInflater.from(context))
    private val mView get() = views.root
    private var isClosing = false
    private val autoCloseHandler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { close() }
    private var batteryUpdateReceiver: BroadcastUpdates? = null

    @Suppress("DEPRECATION")
    private val mParams: WindowManager.LayoutParams = WindowManager.LayoutParams().apply {
        height = WindowManager.LayoutParams.WRAP_CONTENT
        val displayMetrics = context.resources.displayMetrics
        val screenWidthDp = displayMetrics.widthPixels / displayMetrics.density
        width = if (screenWidthDp >= 600) {
            (400 * displayMetrics.density).toInt()
        } else {
            WindowManager.LayoutParams.MATCH_PARENT
        }
        type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        format = PixelFormat.TRANSLUCENT
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        dimAmount = 0.3f
        flags = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
    }

    private val mWindowManager: WindowManager

    init {
        listOf(mView, views.closeButton, views.linearLayout).forEach { it.setOnClickListener { close() } }

        @Suppress("DEPRECATION")
        mView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        mView.setOnTouchListener { _, event ->
            val outside = event.action == MotionEvent.ACTION_DOWN && event.rawY < mView.top
            if (outside) close()
            outside
        }
        mWindowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    @SuppressLint("InlinedApi", "SetTextI18s")
    fun open(name: String = "AirPods Pro", batteryNotification: AirPodsNotifications.BatteryNotification, artworkRes: Int? = null) {
        try {
            if (mView.windowToken != null || mView.parent != null || isClosing) return
            views.name.text = name

            updateBatteryStatus(batteryNotification)

            showOverlayArtwork(views.video, views.connectionArtwork, artworkRes) {
                setVideoPath("android.resource://me.kavishdevar.librepods/" + R.raw.connected)
                start()
                setOnCompletionListener { start() }
            }

            updateOverlay { mWindowManager.addView(mView, mParams) }

            val screenHeight = mView.resources.displayMetrics.heightPixels.toFloat()

            mView.translationY = screenHeight
            mView.alpha = 1f

            ObjectAnimator.ofFloat(mView, View.TRANSLATION_Y, screenHeight, 0f).apply {
                duration = 500
                interpolator = DecelerateInterpolator()
                start()
            }

            registerBatteryUpdateReceiver()

            autoCloseHandler.postDelayed(autoClose, 12000)
        } catch (e: Exception) {
            Log.e("PopupWindow", "Error opening popup: ${e.message}")
            onCloseCallback()
        }
    }

    private fun registerBatteryUpdateReceiver() {
        batteryUpdateReceiver = BroadcastUpdates(context, listOf(AirPodsNotifications.BATTERY_DATA), overlayReceiverFlags) {
            it.overlayBatteries()?.let(::updateBatteryStatusFromList)
        }
        batteryUpdateReceiver?.register()
    }

    private fun unregisterBatteryUpdateReceiver() {
        batteryUpdateReceiver?.let {
            try {
                it.close()
                batteryUpdateReceiver = null
            } catch (e: Exception) {
                Log.e("PopupWindow", "Error unregistering battery receiver: ${e.message}")
            }
        }
    }

    private fun updateBatteryStatusFromList(batteryList: List<Battery>) {
        fun label(component: Int, symbol: String): String {
            val reading = batteryList.firstOrNull { it.component == component }
            return if (reading != null && reading.status != BatteryStatus.DISCONNECTED) "$symbol    ${reading.level}%" else ""
        }
        views.leftBattery.text = label(BatteryComponent.LEFT, "\uDBC3\uDC8E")
        views.rightBattery.text = label(BatteryComponent.RIGHT, "\uDBC3\uDC8D")
        views.caseBattery.text = label(BatteryComponent.CASE, "\uDBC3\uDE6C")
    }

    @SuppressLint("SetTextI18s")
    fun updateBatteryStatus(batteryNotification: AirPodsNotifications.BatteryNotification) {
        updateBatteryStatusFromList(batteryNotification.getBattery())
    }

    fun close() {
        try {
            if (isClosing) return
            isClosing = true

            autoCloseHandler.removeCallbacks(autoClose)
            unregisterBatteryUpdateReceiver()

            views.video.stopPlayback()

            ObjectAnimator.ofFloat(mView, "translationY", mView.height.toFloat()).apply {
                duration = 500
                interpolator = AccelerateInterpolator()
                doOnEnd {
                    try {
                        mView.visibility = View.GONE
                        if (mView.parent != null) mWindowManager.removeView(mView)
                    } catch (e: Exception) {
                        Log.e("PopupWindow", "Error removing view: ${e.message}")
                    } finally {
                        isClosing = false
                        onCloseCallback()
                    }
                }
                start()
            }
        } catch (e: Exception) {
            Log.e("PopupWindow", "Error closing popup: ${e.message}")
            isClosing = false
            onCloseCallback()
        }
    }
}
