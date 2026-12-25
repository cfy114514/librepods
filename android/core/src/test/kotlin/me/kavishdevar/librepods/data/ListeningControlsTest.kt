package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleState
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

    private fun reported(number: String, mode: Int, allowOff: Boolean = false) = listeningTarget(
        first.address, first.sessionId, AppleMetadata(model = AirPodsModel.fromModelNumber(number)),
        AppleState(controlStates = mapOf(
            ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(mode.toByte()),
            ControlCommandIdentifier.ALLOW_OFF_OPTION to byteArrayOf(if (allowOff) 1 else 0)
        ))
    )

    @Test fun bothOriginalProBudsExcludeAdaptiveAcrossControlsAndScenes() {
        for (number in listOf("A2083", "A2084")) {
            val model = AirPodsModel.fromModelNumber(number)
            assertEquals(AirPodsModel.AIRPODS_PRO_1, model)
            val transparent = reported(number, 3)
            assertEquals(listOf(3, 2), transparent.modes)
            assertEquals(2, listOf(transparent).tileTarget()?.next())
            assertEquals(2, transparent.next(mask = 0x0f))
            assertNull(transparent.next(mask = 0x09))
            assertEquals(3, reported(number, 2).next())
            assertEquals(1, reported(number, 2, allowOff = true).next(mask = 0x0f))
            val stale = reported(number, 4)
            assertNull(stale.current)
            assertEquals(3, stale.next())
            val plans = scenePresetPlans(AirPodsSpecs.getSpec(model).baseCapabilities, premium = true)
            assertTrue(plans.isNotEmpty())
            assertTrue(plans.all { plan ->
                plan.settings.single { it.setting == SceneSetting.LISTENING_MODE }.value in transparent.modes
            })
        }
    }

    @Test fun supportedAdaptiveAndExplicitOffRemainDistinct() {
        assertEquals(4, reported("A2698", 4).current)
        assertEquals(4, reported("A2698", 3).next(mask = 0x0f))
        assertEquals(2, reported("A2698", 3).next(mask = 0x06))
        assertEquals(1, reported("A2084", 1).current)
        assertNull(reported("A2084", 1).next(mask = 0x01))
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
