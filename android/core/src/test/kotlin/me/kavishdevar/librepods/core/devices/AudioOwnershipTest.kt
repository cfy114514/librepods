package me.kavishdevar.librepods.core.devices

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.utils.playbackReports
import org.junit.Assert.*
import org.junit.Test

class AudioOwnershipTest {
    private val command = ControlCommandIdentifier.OWNS_CONNECTION

    private fun AppleState.report(vararg bytes: Byte, session: Long = 5, now: Long = 10): AppleState {
        val control = ControlCommandPacket.parse(byteArrayOf(command.value, *bytes)).controlCommand
        return withControl(control, session, now)
    }

    @Test fun onlyAnExplicitLossInTheCurrentConnectionIsAHandoff() {
        val restored = AppleState(controlStates = mapOf(command to byteArrayOf(1)))
        assertNull(restored.ownership)
        val first = restored.report(0)
        assertFalse(first.owns)
        assertNull(first.ownership?.lostAt)
        val acquired = first.report(1, 0, 0, 0)
        assertTrue(acquired.owns)
        assertNull(acquired.ownership?.lostAt)
        assertNull(acquired.report(0, session = 6).ownership?.lostAt)
        val lost = acquired.report(0, 0, 0, 0, now = 15)
        assertFalse(lost.owns)
        assertEquals(15L, lost.ownership?.lostAt)
        assertSame(lost.ownership, lost.report(0, now = 85).ownership)
        assertNull(lost.report(1).ownership?.lostAt)
        assertEquals(92L, lost.report(1).report(0, now = 92).ownership?.lostAt)
    }

    @Test fun unrecognizedFlagsAndNonzeroPayloadTailsCannotCauseALossOrPrimeIt() {
        val unknown = AppleState()
        val owned = unknown.report(1)
        val lost = owned.report(0)
        for (state in listOf(unknown, owned, lost)) {
            for (value in 2..255) {
                assertSame(state.ownership, state.report(value.toByte()).ownership)
            }
            for (value in 1..255) {
                assertSame(state.ownership, state.report(0, value.toByte()).ownership)
                assertSame(state.ownership, state.report(1, 0, 0, value.toByte()).ownership)
            }
        }
    }

    @Test fun handoffReachesPlaybackWithoutAChangeToSpeechOrEarPresence() = runBlocking {
        val first = AppleState()
        val owns = first.report(1)
        val loss = owns.report(0)
        val reports = flowOf(first, owns, loss, loss.report(0, now = 40), loss.report(1))
            .playbackReports().toList()
        assertEquals(listOf(null, null, 10L, null), reports.map { it.ownership?.lostAt })
    }
}
