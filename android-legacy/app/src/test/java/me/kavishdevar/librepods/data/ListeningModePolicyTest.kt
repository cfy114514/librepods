package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class ListeningModePolicyTest {
    @Test fun proOneDoesNotCycleIntoUnsupportedAdaptiveMode() {
        val modes = availableListeningModes(AirPodsPro1().capabilities, true)
        assertEquals(listOf(1, 3, 2), modes)
        assertEquals(2, nextListeningMode(3, modes))
        assertEquals(1, nextListeningMode(2, modes))
    }
    @Test fun bothAirPodsFiveCaseVariantsRetainAllTheirListedModes() {
        for (model in listOf(AirPods5(), AirPods5Wireless())) {
            assertEquals(listOf(1, 3, 4, 2), availableListeningModes(model.capabilities, true))
            assertEquals(listOf(3, 4, 2), availableListeningModes(model.capabilities, false))
        }
    }
    @Test fun standardModelsAndUnresolvedModelsDoNotAuthorizeNoiseControls() {
        assertTrue(availableListeningModes(AirPods3().capabilities, true).isEmpty())
        assertTrue(availableListeningModes(null, true).isEmpty())
        assertNull(nextListeningMode(3, emptyList()))
    }
    @Test fun cachedModelMustBelongToTheCurrentSelectedPeer() {
        val snapshot = mapOf(
            "airpods_model_number" to "A2084", "airpods_model_address" to "aa:bb:cc:dd:ee:ff",
            "mac_address" to "AA:BB:CC:DD:EE:FF",
        )
        assertEquals(listOf(1, 3, 2), cachedListeningModes(snapshot, allowOff = true))
        assertTrue(cachedListeningModes(snapshot + ("mac_address" to "11:22:33:44:55:66")).isEmpty())
        assertTrue(cachedListeningModes(snapshot + ("airpods_model_address" to "")).isEmpty())
        assertTrue(cachedListeningModes(snapshot + ("airpods_model_number" to "unknown")).isEmpty())
    }
    @Test fun cyclesStayWithinSupportedModesForEveryKnownModelAndOffPreference() {
        for (model in AirPodsModels.models) for (off in listOf(false, true)) {
            val modes = availableListeningModes(model.capabilities, off)
            for (start in -1..5) {
                var mode = start
                repeat(20) {
                    val next = nextListeningMode(mode, modes)
                    if (modes.isEmpty()) assertNull(next) else {
                        assertTrue(next in modes); mode = next!!
                    }
                }
            }
        }
    }

    @Test fun togglingRequiresTwoLowModeBitsOnlyWhenRemoving() {
        assertEquals(0xa3, toggleListeningModeMask(0xa7, 0x04))
        assertEquals(0xa3, toggleListeningModeMask(0xa3, 0x01))
        assertEquals(0xa8, toggleListeningModeMask(0xa0, 0x08))
        assertEquals(0xa3, toggleListeningModeMask(0xa3, 0))
    }

    @Test fun togglingPreservesTheFullSignedMaskAndRemovesOverlappingBitsTogether() {
        assertEquals(-13, toggleListeningModeMask(0xf7.toByte().toInt(), 0x04))
        assertEquals(Int.MIN_VALUE or 0x03, toggleListeningModeMask(0x03, Int.MIN_VALUE))
        assertEquals(0x03, toggleListeningModeMask(Int.MIN_VALUE or 0x03, Int.MIN_VALUE))
        assertEquals(0x43, toggleListeningModeMask(0x47, 0x0c))
        assertEquals(0x47, toggleListeningModeMask(0x47, 0x05))
    }

    @Test fun wireCycleUsesOffTransparencyAdaptiveThenNoiseCancellation() {
        val all = 0x0f
        assertEquals(3, nextListeningMode(1, all, true))
        assertEquals(4, nextListeningMode(3, all, true))
        assertEquals(2, nextListeningMode(4, all, true))
        assertEquals(1, nextListeningMode(2, all, true))
        assertEquals(1, nextListeningMode(99, all, true))
    }

    @Test fun wireCycleSkipsDisallowedOffAndStartsAtTheFirstEnabledMode() {
        val allWithFlags = 0xef.toByte().toInt()
        assertEquals(3, nextListeningMode(1, allWithFlags, false))
        assertEquals(4, nextListeningMode(3, allWithFlags, false))
        assertEquals(2, nextListeningMode(4, allWithFlags, false))
        assertEquals(3, nextListeningMode(2, allWithFlags, false))
        assertEquals(4, nextListeningMode(Int.MAX_VALUE, 0x0b, false))
        assertEquals(2, nextListeningMode(4, 0x0b, false))
    }

    @Test fun emptyWireCycleKeepsTheCurrentModeAndSingleModeAlwaysWins() {
        for (offEnabled in listOf(false, true)) {
            assertEquals(Int.MIN_VALUE, nextListeningMode(Int.MIN_VALUE, 0xf0, offEnabled))
            assertEquals(3, nextListeningMode(2, 0x84, offEnabled))
            assertEquals(3, nextListeningMode(3, 0x84, offEnabled))
        }
        assertEquals(4, nextListeningMode(4, 0x01, false))
        assertEquals(1, nextListeningMode(4, 0x01, true))
    }
}
