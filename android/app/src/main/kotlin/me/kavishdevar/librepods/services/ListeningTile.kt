package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.data.tileTarget
import me.kavishdevar.librepods.services.Reconnect as AudioReconnect

internal sealed interface TileAction {
    data object OpenApp : TileAction
    data object Choose : TileAction
    data class Cycle(val target: ListeningTarget) : TileAction
    data class Reconnect(
        val address: MacAddress,
        val session: Long,
        val name: String,
        val nearby: Boolean = true,
        val audio: AudioReconnect? = null,
    ) : TileAction {
        // Submission itself sets Pending. Keep checking the identity, source
        // and authorization without invalidating our own status transition.
        fun stillTargets(live: TileAction): Boolean = live is Reconnect &&
            (live.audio == null) == (audio == null) && live.copy(audio = audio) == this
    }
}

internal data class TilePeer(
    val address: MacAddress,
    val session: Long,
    val name: String,
    val connection: ConnectionState,
    val activity: AccessoryState?,
    val call: Boolean = false,
)

internal fun listeningTile(
    bluetooth: Boolean,
    targets: Collection<ListeningTarget>,
    peers: List<TilePeer>,
    audio: Map<MacAddress, AudioReconnect> = emptyMap(),
    phoneCall: Boolean = false
): TileAction {
    if (!bluetooth) return TileAction.OpenApp
    if (targets.any { it.modes.isNotEmpty() }) {
        val current = targets.tileTarget() ?: return TileAction.Choose
        return TileAction.Cycle(current)
    }
    if (phoneCall) return TileAction.OpenApp

    // A nearby pair must not silently take the place of a connected or connecting one.
    val visible = peers.filter { it.connection != ConnectionState.DISCONNECTED }
    val candidates = visible.ifEmpty { peers.filter { it.address in audio } }
    if (candidates.size > 1) return TileAction.Choose
    val pair = candidates.singleOrNull() ?: return TileAction.OpenApp
    val nearby = pair.connection == ConnectionState.AVAILABLE
    if (pair.call || (!nearby && pair.connection != ConnectionState.DISCONNECTED)) return TileAction.OpenApp
    val safe = when (pair.activity) {
        AccessoryState.Disconnected, AccessoryState.Idle, AccessoryState.Music -> true
        // No current report. An explicit, authorized Android connection
        // doesn't rely on BLE, but a nearby-only takeover needs a known state.
        null -> !nearby
        else -> false
    }
    if (!safe) return TileAction.OpenApp
    return TileAction.Reconnect(pair.address, pair.session, pair.name, nearby, audio[pair.address])
}

private fun AppleState.advertisedActivity(): AccessoryState? =
    state.takeUnless { it == AccessoryState.Unknown && lidReport == null }

internal fun AppleState.tilePeer(
    address: MacAddress, session: Long, name: String, connection: ConnectionState
) = TilePeer(address, session, name, connection, advertisedActivity(), hasActiveCall())

private fun AppleDevice.tilePeer(): TilePeer =
    state.value.tilePeer(macAddress, aacp.sessionId, metadata.value.name, connectionState.value)

internal fun LibrePodsService.tileAction() = listeningTile(
    bluetoothEnabled.value,
    listeningTargets.value.values,
    devices.value.values.filterIsInstance<AppleDevice>().map { it.tilePeer() },
    audioReconnects.value,
    tileCallActive.value
)

/** Refresh the tile when a nearby pair comes into range or starts a call on another host. */
internal fun AppleDevice.tileChanges() = combine(
    connectionState,
    metadata.map { it.name }.distinctUntilChanged(),
    state.distinctUntilChanged { old, new ->
        old.advertisedActivity() == new.advertisedActivity() && old.hasActiveCall() == new.hasActiveCall()
    },
    // A link can be retired without a visible change to the connection state.
    aacp.sessions
) { _, _, _, _ -> tilePeer() }.distinctUntilChanged()
