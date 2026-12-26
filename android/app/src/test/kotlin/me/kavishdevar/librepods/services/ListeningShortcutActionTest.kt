package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.ListeningShortcut
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test

class ListeningShortcutActionTest {
    private val target = ListeningTarget(MacAddress("02:00:00:00:00:01"), 3, "Pro", false, listOf(3, 4, 2), 2)
    private val first = ShortcutPeer(target, ListeningShortcut.CANCELLATION_TRANSPARENCY)
    private val second = ShortcutPeer(
        target.copy(address = MacAddress("02:00:00:00:00:02"), sessionId = 7, inEar = true),
        ListeningShortcut.CANCELLATION_ADAPTIVE
    )

    @Test fun noTargetIsChosenWhenDisconnectedOrAmbiguous() {
        assertEquals(ListeningShortcutAction.Disconnected, listeningShortcutAction(false, listOf(first)))
        assertEquals(ListeningShortcutAction.Disconnected, listeningShortcutAction(true, emptyList()))
        for (a in listOf(false, true)) for (b in listOf(false, true)) {
            val left = first.copy(target = first.target.copy(inEar = a))
            val right = second.copy(target = second.target.copy(inEar = b))
            val expected = when {
                a == b -> ListeningShortcutAction.Ambiguous
                a -> ListeningShortcutAction.Switch(left, 3)
                else -> ListeningShortcutAction.Switch(right, 4)
            }
            assertEquals(expected, listeningShortcutAction(true, listOf(left, right)))
            assertEquals(expected, listeningShortcutAction(true, listOf(right, left)))
        }
    }

    @Test fun cannotSilentlyRouteToAnotherPairOrUseAnUnreportedMode() {
        val missing = second.copy(target = second.target.copy(current = null))
        val unsupported = second.copy(target = second.target.copy(modes = emptyList()))
        val fixed = second.copy(target = second.target.copy(modes = listOf(2, 3)))
        for (peer in listOf(missing, unsupported, fixed)) {
            assertEquals(ListeningShortcutAction.Unavailable, listeningShortcutAction(true, listOf(peer)))
            assertEquals(ListeningShortcutAction.Unavailable, listeningShortcutAction(true, listOf(first, peer)))
        }
    }

    @Test fun recheckCatchesExpiredTapsNewConnectionsReportsAndEdits() {
        val pending = listeningShortcutAction(true, listOf(first)) as ListeningShortcutAction.Switch
        assertTrue(pending.validAt(0L, pending))
        assertTrue(pending.validAt(2000L, pending))
        assertFalse(pending.validAt(-1L, pending))
        assertFalse(pending.validAt(2001L, pending))
        for (changed in listOf(
            first.copy(target = target.copy(sessionId = 4)),
            first.copy(target = target.copy(current = 3)),
            first.copy(target = target.copy(inEar = true)),
            first.copy(modes = ListeningShortcut.CANCELLATION_ADAPTIVE),
            second
        )) assertFalse(pending.validAt(10, listeningShortcutAction(true, listOf(changed))))
        assertFalse(pending.validAt(10, listeningShortcutAction(true, listOf(first, second))))
        assertFalse(pending.validAt(10, ListeningShortcutAction.Disconnected))
    }
}
