package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.tileTarget

internal sealed interface TileAction {
    data object OpenApp : TileAction
    data object Choose : TileAction
    data class Cycle(val target: ListeningTarget) : TileAction
    data class Reconnect(val address: MacAddress, val session: Long, val name: String) : TileAction
}

internal data class TilePeer(
    val address: MacAddress,
    val session: Long,
    val name: String,
    val connection: ConnectionState,
    val activity: AccessoryState,
)

internal fun listeningTile(
    bluetooth: Boolean,
    targets: Collection<ListeningTarget>,
    peers: List<TilePeer>
): TileAction {
    if (!bluetooth) return TileAction.OpenApp
    if (targets.any { it.modes.isNotEmpty() }) {
        val current = targets.tileTarget() ?: return TileAction.Choose
        return TileAction.Cycle(current)
    }

    // A nearby pair must not silently take the place of a connected or connecting one.
    val visible = peers.filter { it.connection != ConnectionState.DISCONNECTED }
    if (visible.size > 1) return TileAction.Choose
    val pair = visible.singleOrNull() ?: return TileAction.OpenApp
    if (pair.connection != ConnectionState.AVAILABLE) return TileAction.OpenApp
    return when (pair.activity) {
        AccessoryState.Disconnected, AccessoryState.Idle, AccessoryState.Music ->
            TileAction.Reconnect(pair.address, pair.session, pair.name)
        else -> TileAction.OpenApp
    }
}

private fun AppleDevice.tilePeer() = TilePeer(
    macAddress, aacp.sessionId, metadata.value.name, connectionState.value, state.value.state
)

internal fun LibrePodsService.tileAction() = listeningTile(
    bluetoothEnabled.value,
    listeningTargets.value.values,
    devices.value.values.filterIsInstance<AppleDevice>().map { it.tilePeer() }
)

/** Refresh the tile when a nearby pair comes into range or starts a call on another host. */
internal fun AppleDevice.tileChanges() = combine(
    connectionState,
    metadata.map { it.name }.distinctUntilChanged(),
    state.map { it.state }.distinctUntilChanged()
) { _, _, _ -> tilePeer() }.distinctUntilChanged()
