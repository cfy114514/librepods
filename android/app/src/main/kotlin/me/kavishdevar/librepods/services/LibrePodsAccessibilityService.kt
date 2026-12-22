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

package me.kavishdevar.librepods.services

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.shortcuts.CameraWindow
import me.kavishdevar.librepods.shortcuts.isUnlockedAndInteractive
import me.kavishdevar.librepods.shortcuts.matchesCamera
import me.kavishdevar.librepods.shortcuts.supportsCameraRemote

@SuppressLint("AccessibilityPolicy")
class LibrePodsAccessibilityService: AccessibilityService() {
    companion object {
        val instance = MutableStateFlow(null as LibrePodsAccessibilityService?)

        internal val cameraWindow = MutableStateFlow<CameraWindow?>(null)
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = clearCamera()
    }
    private var registered = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance.value = this
        clearCamera()
        if (!registered) {
            registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
            registered = true
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (instance.value !== this || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.packageName?.toString()
        val devices = (application as? LibrePodsApplication)?.activeService?.value?.devices?.value
        val camera = name != null && isUnlockedAndInteractive() && devices?.values?.any {
            it is AppleDevice && it.metadata.value.model.supportsCameraRemote() && it.settings.value.matchesCamera(name)
        } == true
        if (!camera || name == null) clearCamera()
        else if (cameraWindow.value?.packageName != name) cameraWindow.value = CameraWindow(name, SystemClock.elapsedRealtime())
    }

    private fun clearCamera() {
        if (instance.value === this) cameraWindow.value = null
    }

    override fun onInterrupt() = clearCamera()

    private fun detach() {
        clearCamera()
        instance.compareAndSet(this, null)
        if (registered) {
            unregisterReceiver(screenOff)
            registered = false
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }
}
