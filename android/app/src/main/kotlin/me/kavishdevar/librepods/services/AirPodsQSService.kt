package me.kavishdevar.librepods.services

import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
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
                    val bluetooth = service.bluetoothEnabled.onEach { enabled ->
                        if (enabled && watches.isNotEmpty()) service.refreshAudioControls()
                    }
                    combine(
                        bluetooth, service.listeningTargets, peers, service.audioReconnects, service.tileCallActive
                    ) { enabled, targets, pairs, audio, phoneCall ->
                        listeningTile(enabled, targets.values, pairs, audio, phoneCall)
                    }.distinctUntilChanged().collect(::render)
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
        tile.showListeningAction(this, action)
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
            is TileAction.Reconnect -> {
                if (service == null || action.audio == Reconnect.Pending) return
                val tappedAt = SystemClock.elapsedRealtime()
                unlockAndRun {
                    if (service === activeService.value) service.reconnectFromTile(action, tappedAt)
                }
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

internal fun Tile.showListeningAction(context: Context, action: TileAction) {
    val mode = (action as? TileAction.Cycle)?.target?.current
    state = if (mode == null || mode == 1) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
    val failed = action is TileAction.Reconnect && action.audio == Reconnect.Failed
    label = context.getString(when {
        action !is TileAction.Reconnect -> listeningLabel(mode)
        action.audio == Reconnect.Pending -> R.string.connecting
        failed -> R.string.storage_retry
        else -> R.string.tap_to_reconnect
    })
    subtitle = when (action) {
        is TileAction.Cycle -> action.target.name
        is TileAction.Reconnect -> action.name
        TileAction.Choose -> context.getString(R.string.select_listening_device)
        TileAction.OpenApp -> context.getString(R.string.app_name)
    }
    // Keep the visible action short. Include the reason for a retry for screen readers.
    val description = if (failed) context.getString(R.string.bluetooth_reconnect_failed) else label
    contentDescription = context.getString(R.string.listening_tile_description, subtitle, description)
    icon = Icon.createWithResource(context, listeningIcon(mode))
}
