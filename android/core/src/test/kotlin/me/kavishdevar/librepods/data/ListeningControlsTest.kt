package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.BaseCapability
import org.junit.Assert.*
import org.junit.Test

class ListeningControlsTest {
    private val simple = setOf(BaseCapability.LISTENING_MODE)
    private val adaptive = simple + BaseCapability.ADAPTIVE_AUDIO
    private val first = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 1, "First", false, listOf(3, 4, 2), 3)
    private val other = first.copy(address = MacAddress("AA:BB:CC:DD:EE:02"), name = "Other")

    @Test fun onlyUseModesTheDeviceSupports() {
        assertEquals(emptyList<Int>(), availableListeningModes(emptySet(), true))
        assertEquals(listOf(3, 2), availableListeningModes(simple, false))
        assertEquals(listOf(1, 3, 2), availableListeningModes(simple, true))
        assertEquals(listOf(3, 4, 2), availableListeningModes(adaptive, false))
        assertEquals(listOf(1, 3, 4, 2), availableListeningModes(adaptive, true))
    }

    @Test fun cycleFollowsDisplayOrderAndWraps() {
        assertEquals(4, first.next())
        assertEquals(2, first.copy(current = 4).next())
        assertEquals(3, first.copy(current = 2).next())
        assertEquals(3, first.copy(current = null).next())
        assertEquals(3, first.copy(current = 1).next())
        assertNull(first.copy(modes = emptyList()).next())
    }

    @Test fun neverGuessWhenSeveralDevicesAreConnected() {
        assertNull(emptyList<ListeningTarget>().tileTarget())
        assertNull(listOf(first, other).tileTarget())
        assertNull(listOf(first.copy(inEar = true), other.copy(inEar = true)).tileTarget())
        assertEquals(first, listOf(first).tileTarget())
        val worn = other.copy(inEar = true)
        assertEquals(worn, listOf(first, worn).tileTarget())
        assertEquals(worn, listOf(worn, first).tileTarget())
    }

    @Test fun longPressMaskCountsOnlyAvailableModesAndKeepsOtherBits() {
        val modes = listOf(3, 4, 2)
        assertNull(toggledListeningMask(7, 4, modes))
        assertNull(toggledListeningMask(7, 1, modes))
        assertNull(toggledListeningMask(14, 6, modes))
        assertNull(toggledListeningMask(6, 8, listOf(3, 2)))
        assertEquals(0x86, toggledListeningMask(0x8e, 8, modes))
        assertEquals(14, toggledListeningMask(6, 8, modes))
    }

    @Test fun ignoreUnsupportedDevices() {
        val unsupported = first.copy(modes = emptyList(), inEar = true)
        assertNull(listOf(unsupported).tileTarget())
        assertEquals(other, listOf(unsupported, other).tileTarget())
    }
}
