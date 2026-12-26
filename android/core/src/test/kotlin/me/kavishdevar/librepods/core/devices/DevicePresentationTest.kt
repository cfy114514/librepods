package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.WidgetDevice
import me.kavishdevar.librepods.data.widgetTarget
import org.junit.Assert.*
import org.junit.Test

class DevicePresentationTest {
    @Test fun allMaxGenerationsHaveOnlyHeadsetArtworkWithoutTheEarbudVideo() {
        for (number in listOf("A2096", "A3184", "A3454")) {
            val spec = AirPodsSpecs.getSpec(AirPodsModel.fromModelNumber(number))
            assertEquals(DeviceComponent.HEADSET, spec.components.single().type)
            assertFalse(spec.hasSeparateEarbuds)
            assertNull(number, spec.caseImageRes)
            assertNull(number, spec.videoResId)
        }
        for (spec in AirPodsSpecs.specs.values.filter { it.hasSeparateEarbuds }) {
            assertNotNull(spec.displayName, spec.caseImageRes)
        }
    }

    private val open = LidReport(true, 7, true, true)
    private val left = Battery(BatteryComponent.LEFT, 55, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 123L)
    private val right = left.copy(component = BatteryComponent.RIGHT, level = 0)
    private val case = left.copy(component = BatteryComponent.CASE, level = 1)

    @Test fun scanGapAndRestartDoNotReplayOpening() {
        val history = LidHistory()
        assertTrue(history.observe(open, true))
        assertFalse(history.observe(null, true))
        assertFalse(history.observe(open, true))
        assertFalse(LidHistory(history.counter).observe(open, true))
    }

    @Test fun partialObservationCannotConsumeTheOpeningAcrossRestarts() {
        val history = LidHistory()
        assertFalse(history.observe(open.copy(leftInCase = false), true))
        assertNull(history.counter)
        assertTrue(LidHistory(history.counter).observe(open, true))
    }

    @Test fun interleavedOutOfCaseReportDoesNotRearmAnAlreadyShownOpening() {
        val history = LidHistory()
        assertTrue(history.observe(open, true))
        assertFalse(history.observe(open.copy(counter = 0, leftInCase = false, rightInCase = false), true))
        assertEquals(7, history.counter)
        assertFalse(history.observe(open, true))
        assertTrue(history.observe(open.copy(counter = 0), true))
    }

    @Test fun realCloseRearmsSameCounter() {
        val history = LidHistory(7)
        assertFalse(history.observe(open.copy(open = false), false))
        assertNull(history.counter)
        assertTrue(history.observe(open, false))
    }

    @Test fun counterWrapIsANewOpening() {
        val history = LidHistory(7)
        assertTrue(history.observe(open.copy(counter = 0), true))
        assertFalse(history.observe(open.copy(counter = 0), true))
    }

    @Test fun devicesAndDockingRequirementsAreIndependent() {
        val oneBud = open.copy(leftInCase = false)
        val first = LidHistory()
        assertFalse(first.observe(oneBud, true))
        assertTrue(LidHistory().observe(oneBud, false))
        assertTrue(first.observe(open, true))
        assertFalse(first.observe(oneBud, false))
        assertFalse(LidHistory().observe(oneBud.copy(rightInCase = false), false))
    }

    @Test fun partialReportReplacesOnlyItsComponent() {
        val current = setOf(left, right, case)
        val newLeft = left.copy(level = 53)
        assertEquals(setOf(newLeft, right, case), current.mergeReadings(setOf(newLeft)))
        assertEquals(current, current.mergeReadings(emptySet()))
    }

    @Test fun listeningLevelKeepsZeroAndExcludesCaseAndInvalidReadings() {
        assertEquals(0, setOf(left, right, case).listeningLevel())
        assertEquals(55, setOf(left, right.copy(status = BatteryStatus.UNKNOWN), case).listeningLevel())
        assertNull(setOf(case, left.copy(level = 101), right.copy(level = -1)).listeningLevel())
    }

    private val connected = WidgetDevice("A", true, listOf(DisplayBattery(1, 0)))
    private val nearby = WidgetDevice("B", false, listOf(DisplayBattery(1, 99)))
    private val old = WidgetDevice("C", false, listOf(DisplayBattery(1, 98, historical = true, observedAt = 10)))

    @Test fun pinnedWidgetNeverFallsBackToAnotherPair() {
        val devices = listOf(connected, nearby, old)
        assertNull(devices.widgetTarget("removed"))
        assertEquals(old, devices.widgetTarget("C"))
        assertEquals(nearby, devices.widgetTarget("B"))
    }

    @Test fun automaticWidgetPrefersLiveConnectedThenNearbyThenNewestHistory() {
        val newest = old.copy(address = "D", readings = listOf(DisplayBattery(1, 5, historical = true, observedAt = 12)))
        assertEquals(connected, listOf(old, nearby, connected, newest).widgetTarget(null))
        assertEquals(nearby, listOf(old.copy(connected = true), nearby, newest).widgetTarget(null))
        assertEquals(newest, listOf(old, newest).widgetTarget(null))
        assertNull(emptyList<WidgetDevice>().widgetTarget(null))
    }
}
