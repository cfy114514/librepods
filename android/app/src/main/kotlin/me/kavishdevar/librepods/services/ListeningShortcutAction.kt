package me.kavishdevar.librepods.services

import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ListeningShortcut
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.shortcuts.isUnlockedAndInteractive

internal data class ShortcutPeer(val target: ListeningTarget, val modes: ListeningShortcut)

internal sealed interface ListeningShortcutAction {
    data object Disconnected : ListeningShortcutAction
    data object Ambiguous : ListeningShortcutAction
    data object Unavailable : ListeningShortcutAction
    data class Switch(val peer: ShortcutPeer, val destination: Int) : ListeningShortcutAction {
        fun validAt(ageMs: Long, current: ListeningShortcutAction) = ageMs in 0L..2_000L && current == this
    }
}

internal fun listeningShortcutAction(bluetooth: Boolean, connected: List<ShortcutPeer>): ListeningShortcutAction {
    if (!bluetooth || connected.isEmpty()) return ListeningShortcutAction.Disconnected
    // Do not fall back to a different accessory when the worn one cannot switch.
    val peer = connected.singleOrNull() ?: connected.singleOrNull { it.target.inEar }
        ?: return ListeningShortcutAction.Ambiguous
    val destination = peer.modes.destination(peer.target) ?: return ListeningShortcutAction.Unavailable
    return ListeningShortcutAction.Switch(peer, destination)
}

private fun LibrePodsService.currentShortcutAction(): ListeningShortcutAction {
    val peers = devices.value.values.mapNotNull { device ->
        if (device !is AppleDevice || device.connectionState.value != ConnectionState.CONNECTED) return@mapNotNull null
        val target = listeningTarget(device.macAddress, device.aacp.sessionId, device.metadata.value, device.state.value)
        ShortcutPeer(target, device.settings.value.listeningShortcut)
    }
    return listeningShortcutAction(bluetoothEnabled.value, peers)
}

internal fun LibrePodsService.runListeningShortcut(scope: CoroutineScope) {
    val app = application as LibrePodsApplication
    val startedAt = SystemClock.elapsedRealtime()
    val action = currentShortcutAction()
    if (action !is ListeningShortcutAction.Switch) {
        val label = when (action) {
            ListeningShortcutAction.Disconnected -> R.string.airpods_not_connected
            ListeningShortcutAction.Ambiguous -> R.string.listening_shortcut_ambiguous
            else -> R.string.listening_shortcut_unavailable
        }
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
        return
    }
    val target = action.peer.target
    val owner = devices.value[target.address] as? AppleDevice ?: return
    scope.launch {
        val sent = owner.aacp.selectListeningMode(action.destination, target.sessionId, target.current) {
            // Repeat target selection under the writer lock. A new connection or a
            // change in who is wearing the earbuds may have invalidated this tap.
            app.activeService.value === this@runListeningShortcut &&
                devices.value[target.address] === owner && isUnlockedAndInteractive() &&
                action.validAt(SystemClock.elapsedRealtime() - startedAt, currentShortcutAction())
        }
        withContext(Dispatchers.Main.immediate) {
            if (app.activeService.value !== this@runListeningShortcut || !isUnlockedAndInteractive()) return@withContext
            val message = if (sent) getString(R.string.listening_shortcut_requested, getString(listeningLabel(action.destination)))
                else getString(R.string.listening_shortcut_unavailable)
            Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
        }
    }
}
