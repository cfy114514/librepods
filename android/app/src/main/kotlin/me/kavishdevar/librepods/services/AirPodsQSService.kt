package me.kavishdevar.librepods.services

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.tileTarget
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel

/** Observe the running service only while System UI is displaying the tile. */
class AirPodsQSService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeService get() = (application as LibrePodsApplication).activeService
    private var listener: Job? = null
    private var displayed: ListeningTarget? = null

    override fun onStartListening() {
        super.onStartListening()
        listener?.cancel()
        listener = scope.launch {
            activeService.collectLatest { service ->
                if (service == null) render(emptyList())
                else service.listeningTargets.collect { render(it.values) }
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

    private fun render(devices: Collection<ListeningTarget>) {
        val tile = qsTile ?: return
        val target = devices.tileTarget()
        displayed = target
        val mode = target?.current
        tile.state = when {
            target == null && devices.none { it.modes.isNotEmpty() } -> Tile.STATE_UNAVAILABLE
            mode == null || mode == 1 -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.label = getString(listeningLabel(mode))
        tile.subtitle = target?.name ?: getString(
            if (tile.state == Tile.STATE_UNAVAILABLE) R.string.not_connected else R.string.select_listening_device
        )
        tile.contentDescription = getString(R.string.listening_tile_description, tile.subtitle, tile.label)
        tile.icon = Icon.createWithResource(this, listeningIcon(mode))
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        val service = activeService.value ?: return
        val target = displayed
        val devices = service.listeningTargets.value.values
        if (target == null) {
            if (devices.none { it.modes.isNotEmpty() }) return
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else startActivityAndCollapse(intent)
        } else if (target == devices.tileTarget()) {
            service.cycleListeningMode(target)
        } else {
            // A late click must never control a replacement device.
            render(devices)
        }
    }
}
