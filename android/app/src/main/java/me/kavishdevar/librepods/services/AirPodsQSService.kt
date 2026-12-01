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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AirPodsStatusUpdates
import me.kavishdevar.librepods.data.NoiseControlMode
import kotlin.io.encoding.ExperimentalEncodingApi
import me.kavishdevar.librepods.utils.OwnedCallbackLifecycle

class AirPodsQSService : TileService() {

    private lateinit var sharedPreferences: SharedPreferences
    private var currentAncMode: Int = NoiseControlMode.OFF.ordinal + 1
    private var isAirPodsConnected: Boolean = false
    private val listeningCallbacks = OwnedCallbackLifecycle()

    override fun onCreate() {
        super.onCreate()
        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
    }

    @SuppressLint("InlinedApi", "UnspecifiedRegisterReceiverFlag")
    override fun onStartListening() {
        super.onStartListening()
        Log.d("AirPodsQSService", "onStartListening")

        val service = ServiceManager.getService()
        isAirPodsConnected = AirPodsStatusUpdates.connected
        currentAncMode = service?.getANC() ?: (NoiseControlMode.OFF.ordinal + 1)

        if (currentAncMode == NoiseControlMode.OFF.ordinal + 1 && !isOffModeEnabled()) {
             currentAncMode = NoiseControlMode.TRANSPARENCY.ordinal + 1
        }

        try {
            listeningCallbacks.start(this) { session ->
                val registrations = CloseableResourceScope()
                try {
                    registrations.track(AirPodsStatusUpdates.observeMode(this, session::isActive) { intent ->
                        val mode = intent.getIntExtra("data", NoiseControlMode.OFF.wireValue)
                        Log.d("AirPodsQSService", "Received ANC update: $mode")
                        currentAncMode = mode
                        updateTile()
                    })
                    registrations.track(AirPodsStatusUpdates.observeConnection(this, session::isActive) { action ->
                        Log.d("AirPodsQSService", "Received ${action.substringAfterLast('.')}")
                        isAirPodsConnected = AirPodsStatusUpdates.connected
                        currentAncMode = ServiceManager.getService()?.getANC() ?: NoiseControlMode.OFF.wireValue
                        updateTile()
                    })
                    registrations.track(AirPodsStatusUpdates.observeModeOptions(sharedPreferences, session::isActive) { key ->
                        Log.d("AirPodsQSService", "Preference changed: $key")
                        updateTile()
                    })
                } catch (error: Throwable) {
                    registrations.close()
                    throw error
                }
                registrations::close
            }
            Log.d("AirPodsQSService", "Receivers registered")
        } catch (e: Exception) {
            Log.e("AirPodsQSService", "Error registering receivers: $e")
        }

        updateTile()
    }

    override fun onStopListening() {
        super.onStopListening()
        Log.d("AirPodsQSService", "onStopListening")
        listeningCallbacks.stop(this)
    }

    override fun onDestroy() {
        listeningCallbacks.stop(this)
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        Log.d("AirPodsQSService", "onClick - Current state: $isAirPodsConnected, Current mode: $currentAncMode")
        if (!isAirPodsConnected) {
            Log.d("AirPodsQSService", "Tile clicked but AirPods not connected.")
            return
        }

        cycleAncMode()
    }

    private fun cycleAncMode() {
        val service = ServiceManager.getService()
        if (service == null) {
            Log.d("AirPodsQSService", "Tile clicked (cycle mode) but service is null.")
            return
        }
        val nextMode = getNextAncMode() ?: return
        Log.d("AirPodsQSService", "Cycling ANC mode to: $nextMode")
        service.setListeningModeAsync(nextMode)
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        Log.d("AirPodsQSService", "updateTile - Connected: $isAirPodsConnected, Mode: $currentAncMode")

        val deviceName = sharedPreferences.getString("name", "AirPods") ?: "AirPods"

        if (isAirPodsConnected && getAvailableModes().isNotEmpty()) {
            tile.state = Tile.STATE_ACTIVE
            val (label, icon) = modeAppearance(currentAncMode)
            tile.label = label
            tile.subtitle = deviceName
            tile.icon = Icon.createWithResource(this, icon)
        } else {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.label = "AirPods"
            tile.subtitle = if (isAirPodsConnected) getString(R.string.noise_control_unavailable) else "Disconnected"
            tile.icon = Icon.createWithResource(this, R.drawable.airpods)
        }

        try {
            tile.updateTile()
            Log.d("AirPodsQSService", "Tile updated successfully")
        } catch (e: Exception) {
            Log.e("AirPodsQSService", "Error updating tile: $e")
        }
    }

    private fun isOffModeEnabled(): Boolean {
        return ServiceManager.getService()?.isOffListeningModeEnabled()
            ?: me.kavishdevar.librepods.data.cachedOffListeningMode(sharedPreferences.all)
    }

    private fun getAvailableModes(): List<Int> =
        ServiceManager.getService()?.supportedListeningModes()
            ?: me.kavishdevar.librepods.data.cachedListeningModes(this)

    private fun getNextAncMode(): Int? =
        me.kavishdevar.librepods.data.nextListeningMode(currentAncMode, getAvailableModes())

    private fun modeAppearance(mode: Int) = NoiseControlMode.fromWire(mode)?.let { it.englishLabel to it.iconRes }
        ?: ("Unknown" to R.drawable.airpods)

    override fun onTileAdded() {
        super.onTileAdded()
        Log.d("AirPodsQSService", "Tile added")
    }
}
