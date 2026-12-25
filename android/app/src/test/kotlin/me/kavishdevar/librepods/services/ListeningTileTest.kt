package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ListeningTileTest {
    private val first = TilePeer(MacAddress("AA:BB:CC:DD:EE:01"), 1L, "Pro", ConnectionState.AVAILABLE, AccessoryState.Idle)
    private val other = first.copy(address = MacAddress("AA:BB:CC:DD:EE:02"), session = 2L)
    private val target = ListeningTarget(first.address, 3L, first.name, false, listOf(2, 3), 3)
    private val reconnect = TileAction.Reconnect(first.address, 1L, first.name)

    private fun tile(vararg peers: TilePeer) = listeningTile(true, emptyList(), peers.toList())

    @Test fun onlyOneNearbyPairCanBeReconnected() {
        assertEquals(reconnect, tile(first, other.copy(connection = ConnectionState.DISCONNECTED)))
        assertEquals(TileAction.Choose, tile(first, other))
        assertEquals(TileAction.Choose, tile(first, other.copy(connection = ConnectionState.CONNECTING)))
        assertEquals(TileAction.OpenApp, tile())
        assertEquals(TileAction.OpenApp, listeningTile(false, emptyList(), listOf(first)))
    }

    @Test fun explicitTapCanMoveMusicButNeverInterruptsACall() {
        for (state in AccessoryState.entries) {
            val expected = when (state) {
                AccessoryState.Music, AccessoryState.Idle, AccessoryState.Disconnected -> reconnect
                else -> TileAction.OpenApp
            }
            assertEquals(state.name, expected, tile(first.copy(activity = state)))
        }
    }

    @Test fun reconnectIsBoundToOneSessionAndDoesNotToggleAnExistingLink() {
        assertNotEquals(reconnect, tile(other))
        assertNotEquals(reconnect, tile(first.copy(session = 2L)))
        for (state in ConnectionState.entries - ConnectionState.AVAILABLE) {
            assertEquals(TileAction.OpenApp, tile(first.copy(connection = state)))
        }
    }

    @Test fun activeModeControlTakesPriorityAndAmbiguityOpensTheApp() {
        val second = target.copy(address = other.address, sessionId = 4L)
        assertEquals(TileAction.Cycle(target), listeningTile(true, listOf(target), listOf(other)))
        assertEquals(TileAction.Choose, listeningTile(true, listOf(target, second), emptyList()))
        val worn = second.copy(inEar = true)
        assertEquals(TileAction.Cycle(worn), listeningTile(true, listOf(target, worn), emptyList()))
        assertEquals(TileAction.OpenApp, listeningTile(false, listOf(worn), emptyList()))
    }
}
