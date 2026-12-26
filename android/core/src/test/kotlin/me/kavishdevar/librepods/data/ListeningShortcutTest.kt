package me.kavishdevar.librepods.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleSettings
import org.junit.Assert.*
import org.junit.Test

class ListeningShortcutTest {
    private val target = ListeningTarget(MacAddress("02:00:00:00:00:01"), 12, "Pro", true, listOf(3, 2, 4), 3)

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun settingsRoundTripPerDeviceWithNoSchemaChange() {
        val format = Cbor { ignoreUnknownKeys = true }
        val old = format.decodeFromByteArray(AppleSettings.serializer(), byteArrayOf(0xbf.toByte(), 0xff.toByte()))
        assertEquals(ListeningShortcut.CANCELLATION_TRANSPARENCY, old.listeningShortcut)
        for (pair in ListeningShortcut.entries) {
            val settings = old.copy(listeningShortcut = pair, leftListeningMask = 0x0a, rightListeningMask = 0x06)
            val bytes = format.encodeToByteArray(AppleSettings.serializer(), settings)
            assertEquals(settings, format.decodeFromByteArray(AppleSettings.serializer(), bytes))
        }
    }

    @Test fun everyCapabilityMaskAndReportHonorsTheTwoSelectedModes() {
        for (pair in ListeningShortcut.entries) {
            assertNotEquals(pair.first, pair.second)
            assertTrue(pair.first in 2..4 && pair.second in 2..4)
            for (mask in 0..15) {
                val modes = (1..4).filter { mask and (1 shl (it - 1)) != 0 }
                for (current in (0..255).toList() + null) {
                    val next = pair.destination(target.copy(modes = modes, current = current))
                    if (current == null || (current != 1 && current !in modes) ||
                        pair.first !in modes || pair.second !in modes) {
                        assertNull(next)
                    } else {
                        assertNotEquals(current, next)
                        assertTrue(next in modes)
                        assertEquals(if (current == pair.first) pair.second else pair.first, next)
                    }
                }
            }
        }
    }

    @Test fun tileAndStemControlsKeepTheirOwnCycles() {
        assertEquals(2, ListeningShortcut.CANCELLATION_TRANSPARENCY.destination(target))
        assertEquals(4, ListeningShortcut.TRANSPARENCY_ADAPTIVE.destination(target))
        assertEquals(4, target.next(0x0C))
        assertEquals(2, target.next())
        assertNull(ListeningShortcut.CANCELLATION_ADAPTIVE.destination(target.copy(modes = listOf(3, 2))))
    }
}
