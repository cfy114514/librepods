package me.kavishdevar.librepods.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.StemShortcutSide.LEFT
import me.kavishdevar.librepods.data.StemShortcutSide.RIGHT
import org.junit.Assert.*
import org.junit.Test

class StemListeningModesTest {
    private val modes = listOf(1, 3, 4, 2)
    private val defaults = AppleSettings()
    private val target = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 1, "Pro", true, modes, 2)

    @Test fun bothSidesStartOnFirmwareAndCanKeepIndependentCycles() {
        assertNull(defaults.sideMask(LEFT, modes))
        val custom = defaults.separateListeningModes(LEFT, true, 6, modes)
            .separateListeningModes(RIGHT, true, 10, modes)
        assertEquals(3, target.next(custom.sideMask(LEFT, modes)))
        assertEquals(4, target.next(custom.sideMask(RIGHT, modes)))
        assertEquals(2, target.copy(current = 3).next(custom.sideMask(LEFT, modes)))
        val restored = custom.separateListeningModes(LEFT, false, null, modes)
        assertNull(restored.sideMask(LEFT, modes))
        assertEquals(10, restored.sideMask(RIGHT, modes))
    }

    @Test fun aForwardedPressRequiresAUsableListForItsOwnEar() {
        val leftOnly = defaults.separateListeningModes(LEFT, true, 6, modes)
        for (bytes in listOf(null, byteArrayOf(), byteArrayOf(0), byteArrayOf(2), byteArrayOf(7, 1))) {
            assertEquals(6, leftOnly.holdCycle(LEFT, modes, bytes))
            assertNull(leftOnly.holdCycle(RIGHT, modes, bytes))
        }
        val both = byteArrayOf(0x89.toByte())
        assertEquals(9, leftOnly.holdCycle(RIGHT, modes, both))
        assertNull(leftOnly.holdCycle(RIGHT, modes - 1, both))
        assertNull(leftOnly.holdCycle(LEFT, listOf(2), both))
        assertEquals(6, leftOnly.holdCycle(LEFT, modes, both))
    }

    @Test fun aSideMustKeepTwoSupportedModesAndCannotToggleFirmwareBits() {
        val selected = defaults.separateListeningModes(RIGHT, true, 0xf6, modes)
        assertEquals(6, selected.sideMask(RIGHT, modes))
        assertEquals(selected, selected.toggleSideMode(RIGHT, 4, modes))
        assertEquals(selected, selected.toggleSideMode(RIGHT, 16, modes))
        assertEquals(selected, selected.toggleSideMode(LEFT, 8, modes))
        assertEquals(14, selected.toggleSideMode(RIGHT, 8, modes).sideMask(RIGHT, modes))
    }

    @Test fun aModelOrOffChangeNeverLeavesAOneModeCycle() {
        val selected = defaults.separateListeningModes(LEFT, true, 9, modes)
        assertEquals(6, selected.sideMask(LEFT, listOf(3, 2)))
        assertEquals(9, selected.sideMask(LEFT, modes))
        assertEquals(6, defaults.separateListeningModes(RIGHT, true, null, listOf(3, 2)).rightListeningMask)
        assertNull(defaults.separateListeningModes(LEFT, true, 9, emptyList()).leftListeningMask)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun oldSettingsAndIndependentMasksRoundTrip() {
        val old = Cbor.decodeFromByteArray(AppleSettings.serializer(), byteArrayOf(0xa0.toByte()))
        assertEquals(defaults, old)
        val custom = old.copy(leftListeningMask = 6, rightListeningMask = 10)
        val bytes = Cbor.encodeToByteArray(AppleSettings.serializer(), custom)
        assertEquals(custom, Cbor.decodeFromByteArray(AppleSettings.serializer(), bytes))
    }
}
