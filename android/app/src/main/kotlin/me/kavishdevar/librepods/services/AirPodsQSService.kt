package me.kavishdevar.librepods.services

import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel

/** Observe the running service only while System UI is displaying the tile. */
class AirPodsQSService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeService get() = (application as LibrePodsApplication).activeService
    private var listener: Job? = null
    private var displayed: TileAction? = null

    override fun onStartListening() {
        super.onStartListening()
        listener?.cancel()
        listener = scope.launch {
            activeService.collectLatest { service ->
                if (service == null) render(TileAction.OpenApp)
                else service.devices.collectLatest { devices ->
                    val watches = devices.values.filterIsInstance<AppleDevice>().map { it.tileChanges() }
                    val peers = if (watches.isEmpty()) flowOf(emptyList())
                        else combine(watches) { it.toList() }
                    combine(service.bluetoothEnabled, service.listeningTargets, peers) { enabled, targets, pairs ->
                        listeningTile(enabled, targets.values, pairs)
                    }.collect(::render)
                }
            }
        }
    }

    override fun onStopListening() {
        listener?.cancel()
        listener = null
        displayed = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render(action: TileAction) {
        val tile = qsTile ?: return
        displayed = action
        val mode = (action as? TileAction.Cycle)?.target?.current
        tile.state = if (mode == null || mode == 1) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(if (action is TileAction.Reconnect) R.string.tap_to_reconnect else listeningLabel(mode))
        tile.subtitle = when (action) {
            is TileAction.Cycle -> action.target.name
            is TileAction.Reconnect -> action.name
            TileAction.Choose -> getString(R.string.select_listening_device)
            TileAction.OpenApp -> getString(R.string.app_name)
        }
        tile.contentDescription = getString(R.string.listening_tile_description, tile.subtitle, tile.label)
        tile.icon = Icon.createWithResource(this, listeningIcon(mode))
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val action = displayed ?: return
        val service = activeService.value
        val current = service?.tileAction() ?: TileAction.OpenApp
        if (current != action) {
            // Never direct a stale tap at a replacement pair, or turn a reconnect into a mode change.
            render(current)
            return
        }
        when (action) {
            is TileAction.Cycle -> service?.cycleListeningMode(action.target)
            is TileAction.Reconnect -> unlockAndRun {
                if (service != null && service === activeService.value) service.reconnectFromTile(action)
            }
            TileAction.OpenApp, TileAction.Choose -> {
                val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                TileServiceCompat.startActivityAndCollapse(
                    this, PendingIntentActivityWrapper(this, 0, intent, 0, false)
                )
            }
        }
    }
}
