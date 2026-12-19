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

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.databinding.PopupWindowBinding

@SuppressLint("ClickableViewAccessibility")
class PopupWindow(private val context: Context, onCloseCallback: () -> Unit = {}) {
    private val views = PopupWindowBinding.inflate(LayoutInflater.from(context))
    private val window: OverlayWindow = OverlayWindow(views.root, views.video, 12000, ::close, onRemoved = onCloseCallback)

    init {
        views.root.setOnClickListener { close() }
        views.closeButton.setOnClickListener { close() }
        @Suppress("DEPRECATION")
        views.root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        views.root.setOnTouchListener { _, event ->
            val outside = event.action == MotionEvent.ACTION_OUTSIDE ||
                (event.action == MotionEvent.ACTION_DOWN && event.rawY < views.root.top)
            if (outside) close()
            outside
        }
    }

    @Suppress("DEPRECATION")
    fun open(name: String = "AirPods Pro", batteryNotification: AirPodsNotifications.BatteryNotification, artworkRes: Int? = null): Boolean {
        if (window.isOpen) return true
        val metrics = context.resources.displayMetrics
        val width = if (metrics.widthPixels / metrics.density >= 600) (400 * metrics.density).toInt() else LayoutParams.MATCH_PARENT
        val flags = LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_FULLSCREEN or
            LayoutParams.FLAG_DIM_BEHIND or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val params = overlayLayout(width, Gravity.BOTTOM, flags).apply { dimAmount = 0.3f }
        return window.open(context, params, onBattery = ::updateBatteryStatusFromList, onAttached = {
            views.root.animate().translationY(0f).setDuration(500).setInterpolator(DecelerateInterpolator()).start()
        }) {
            views.name.text = name
            updateBatteryStatus(batteryNotification)
            showOverlayArtwork(views.video, views.connectionArtwork, artworkRes, R.raw.connected)
            views.root.translationY = metrics.heightPixels.toFloat()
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

    fun updateBatteryStatus(batteryNotification: AirPodsNotifications.BatteryNotification) {
        updateBatteryStatusFromList(batteryNotification.getBattery())
    }

    fun close() = window.close { done ->
        views.root.animate().translationY(views.root.height.toFloat()).setDuration(500)
            .setInterpolator(AccelerateInterpolator()).withEndAction(done).start()
    }
}
