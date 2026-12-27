package me.kavishdevar.librepods.presentation.viewmodel

import me.kavishdevar.librepods.data.StemAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoModeTest {
    // An unbound model has neither preferences nor a service. A demo edit must
    // be possible here without trying to persist it or contact a real accessory.
    private val model = AirPodsViewModel()
    private val state get() = model.uiState.value

    @Test fun onlyAnExplicitDemoContainsTheExampleBatteryReadings() {
        assertFalse(state.demo)
        assertTrue(state.battery.isEmpty())
        model.activateDemoMode()
        assertTrue(state.demo)
        assertNull(state.pairedModel)
        assertFalse(model.deviceInsightsEnabled)
        assertEquals(listOf(80, 18, 76), state.battery.map { it.level })
        model.disconnect()
        assertFalse(state.demo)
        assertFalse(state.isLocallyConnected)
        assertTrue(state.battery.isEmpty())
        assertTrue(state.controlStates.isEmpty())
        assertNull(state.device)
        assertFalse(state.isPremium)
        assertFalse(state.headTrackingActive)
        assertTrue(model.deviceInsightsEnabled)
    }

    @Test fun sampleTogglesRemainTransient() {
        model.activateDemoMode()
        model.setAutomaticEarDetectionEnabled(false)
        model.setAutomaticConnectionEnabled(false)
        model.setHeadGesturesEnabled(false)
        model.setDynamicEndOfCharge(false)
        model.setOffListeningMode(true)
        assertFalse(state.automaticEarDetectionEnabled)
        assertFalse(state.automaticConnectionEnabled)
        assertFalse(state.headGesturesEnabled)
        assertFalse(state.dynamicEndOfCharge)
        assertTrue(state.offListeningMode)
        model.disconnect()
        model.activateDemoMode()
        assertTrue(state.automaticEarDetectionEnabled)
        assertTrue(state.automaticConnectionEnabled)
        assertTrue(state.headGesturesEnabled)
        assertTrue(state.dynamicEndOfCharge)
        assertFalse(state.offListeningMode)
    }

    @Test fun repeatedExitIsHarmlessAndLeavesNoReconnectionWork() {
        model.exitDemoMode()
        model.activateDemoMode()
        model.reconnectFromSavedMac()
        model.exitDemoMode()
        val first = state
        model.exitDemoMode()
        assertFalse(state.demo)
        assertEquals(first, state)
        assertFalse(model.isReady)
    }

    @Test fun exampleStemChoicesAndModeMasksNeverNeedSavedSettings() {
        model.activateDemoMode()
        model.setLongPressAction("left", StemAction.DIGITAL_ASSISTANT)
        model.setLongPressAction("right", StemAction.CYCLE_NOISE_CONTROL_MODES)
        model.toggleListeningMode(2)
        assertEquals(StemAction.DIGITAL_ASSISTANT, state.leftAction)
        assertEquals(StemAction.CYCLE_NOISE_CONTROL_MODES, state.rightAction)
        model.disconnect()
        assertTrue(state.controlStates.isEmpty())
        assertEquals(StemAction.CYCLE_NOISE_CONTROL_MODES, state.leftAction)
    }
}
