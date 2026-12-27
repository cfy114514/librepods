package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSource
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSourceType
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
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

    @Test fun aDisconnectedPairRequiresAnExplicitAndroidAudioAssociation() {
        val offline = first.copy(connection = ConnectionState.DISCONNECTED)
        val another = other.copy(connection = ConnectionState.DISCONNECTED)
        val allowed = mapOf(first.address to Reconnect.Ready)
        assertEquals(TileAction.OpenApp, tile(offline))
        assertEquals(TileAction.OpenApp, listeningTile(true, emptyList(), listOf(another), allowed))
        assertEquals(
            reconnect.copy(nearby = false, audio = Reconnect.Ready),
            listeningTile(true, emptyList(), listOf(offline, another), allowed)
        )
        assertEquals(TileAction.Choose, listeningTile(true, emptyList(), listOf(offline, another),
            allowed + (other.address to Reconnect.Ready)))
        // A visible pair always wins over an unrelated, authorized but absent pair.
        assertEquals(reconnect, listeningTile(true, emptyList(), listOf(first, another),
            mapOf(other.address to Reconnect.Ready)))
    }

    @Test fun tileShowsPendingAndFailureWithoutTakingOverAnActiveModeAction() {
        for (status in Reconnect.entries) {
            val allowed = mapOf(first.address to status)
            assertEquals(reconnect.copy(audio = status), listeningTile(true, emptyList(), listOf(first), allowed))
            assertEquals(TileAction.Cycle(target), listeningTile(true, listOf(target), listOf(first), allowed))
            assertEquals(TileAction.OpenApp, listeningTile(false, emptyList(), listOf(first), allowed))
        }
    }

    @Test fun phoneOrRemoteCallsBlockBothKindsOfReconnection() {
        for (controls in listOf(emptyMap(), mapOf(first.address to Reconnect.Ready))) {
            for (state in listOf(ConnectionState.AVAILABLE, ConnectionState.DISCONNECTED)) {
                val pair = first.copy(connection = state)
                assertEquals(TileAction.OpenApp, listeningTile(true, emptyList(), listOf(pair), controls, phoneCall = true))
                assertEquals(TileAction.OpenApp, listeningTile(true, emptyList(), listOf(pair.copy(call = true)), controls))
                for (busy in listOf(AccessoryState.Ringing, AccessoryState.Call, AccessoryState.HangingUp, AccessoryState.Unknown)) {
                    assertEquals(TileAction.OpenApp, listeningTile(true, emptyList(), listOf(pair.copy(activity = busy)), controls))
                }
            }
        }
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

    @Test fun aRestoredPairWithNoAdvertisementIsDistinctFromAnUnknownReport() {
        fun restored(state: AppleState, mode: ConnectionState = ConnectionState.DISCONNECTED): TileAction {
            val peer = state.tilePeer(first.address, first.session, first.name, mode)
            return listeningTile(true, emptyList(), listOf(peer), mapOf(first.address to Reconnect.Ready))
        }
        val snapshot = AppleState()
        assertEquals(reconnect.copy(nearby = false, audio = Reconnect.Ready), restored(snapshot))
        assertEquals(TileAction.OpenApp, restored(snapshot, ConnectionState.AVAILABLE))
        val report = LidReport(false, 1, false, false)
        assertEquals(TileAction.OpenApp, restored(snapshot.copy(lidReport = report)))
        assertEquals(TileAction.OpenApp, restored(snapshot.copy(state = AccessoryState.HangingUp)))
        val active = snapshot.copy(state = AccessoryState.Music, audioSource = AudioSource(other.address, AudioSourceType.CALL))
        assertEquals(TileAction.OpenApp, restored(active))
    }

    @Test fun onlyProgressMayChangeAfterAPairHasBeenSelected() {
        val request = reconnect.copy(audio = Reconnect.Ready)
        for (status in Reconnect.entries) {
            val live = request.copy(audio = status)
            assertTrue(request.stillTargets(live))
            assertFalse(request.stillTargets(live.copy(session = 2)))
            assertFalse(request.stillTargets(live.copy(address = other.address)))
            assertFalse(request.stillTargets(live.copy(name = "Another pair")))
            assertFalse(request.stillTargets(live.copy(nearby = false)))
            assertFalse(reconnect.stillTargets(live))
        }
        assertFalse(request.stillTargets(reconnect))
        assertFalse(request.stillTargets(TileAction.OpenApp))
        assertFalse(request.stillTargets(TileAction.Choose))
        assertFalse(request.stillTargets(TileAction.Cycle(target)))
    }
}
