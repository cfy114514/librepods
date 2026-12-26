package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.CallAction
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.singleCallPress
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.components.apple.CallControlSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h670dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CallControlUiTest : ComposeScreenTest() {
    private fun summary(action: Int, press: Int) = compose.onNode(
        hasText(host.get().getString(action)) and hasText(host.get().getString(press))
    )

    @Test fun respondsToTheHeadphonesWithoutReopeningSettings() {
        var single by mutableStateOf(CallAction.MUTE)
        render(DesignSystem.Apple) { CallControlSettings(single) {} }
        summary(R.string.mute_unmute, R.string.press_once).assertIsDisplayed()
        summary(R.string.hang_up, R.string.press_twice).assertIsDisplayed()
        compose.runOnIdle { single = CallAction.HANG_UP }
        snapshot("call-buttons")
        summary(R.string.mute_unmute, R.string.press_twice).assertIsDisplayed()
        summary(R.string.hang_up, R.string.press_once).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h660dp-night-xxhdpi", fontScale = 2f)
    fun theRouteCarriesAStableIdentifierInsteadOfTheLocalizedTitle() {
        var selected: CallAction? = null
        render { CallControlSettings(CallAction.HANG_UP) { selected = it } }
        snapshot("call-buttons-large")
        row(R.string.mute_unmute).performClick()
        assertEquals(CallAction.MUTE, selected)
    }
    @Test fun onlyTheTwoKnownSinglePressMappingsAreDisplayed() {
        fun mapping(vararg bytes: Byte) = AppleState(
            controlStates = mapOf(ControlCommandIdentifier.CALL_MANAGEMENT_CONFIG to bytes)
        ).singleCallPress
        assertNull(AppleState().singleCallPress)
        assertNull(mapping())
        for (b in Byte.MIN_VALUE..Byte.MAX_VALUE) {
            assertNull(mapping(b.toByte()))
            val expected = when (b) {
                2 -> CallAction.HANG_UP
                3 -> CallAction.MUTE
                else -> null
            }
            assertEquals(expected, mapping(0, b.toByte()))
        }
        assertArrayEquals(byteArrayOf(0, 2), CallAction.HANG_UP.singlePressCommand())
        assertArrayEquals(byteArrayOf(0, 3), CallAction.MUTE.singlePressCommand())
    }

    @Test fun appleTracksBothCallActionsAndTheirLatestReport() = checkActions(DesignSystem.Apple)

    @Test @Config(qualifiers = "zh-rCN-w360dp-h720dp-night-xxhdpi")
    fun materialTracksBothCallActionsAndTheirLatestReport() = checkActions(DesignSystem.Material)

    private fun checkActions(system: DesignSystem) {
        var action by mutableStateOf(CallAction.MUTE)
        var single by mutableStateOf<CallAction?>(null)
        var connected by mutableStateOf(true)
        val writes = mutableListOf<CallAction>()
        render(system) {
            CallControlScreen(action, single, connected, {}) { writes.add(it) }
        }
        val once = row(R.string.press_once)
        val twice = row(R.string.press_twice)
        once.assertIsNotSelected()
        twice.assertIsNotSelected()
        assertTrue(writes.isEmpty())
        for (selected in CallAction.entries) {
            compose.runOnIdle { action = selected; single = selected }
            once.performScrollTo().assertIsSelected().performClick()
            twice.performScrollTo().assertIsNotSelected().performClick()
            assertEquals(listOf(selected.other), writes)
            compose.runOnIdle { writes.clear(); single = selected.other }
            snapshot("call-press-$system-$selected")
            twice.assertIsSelected().performClick()
            once.assertIsNotSelected().performClick()
            assertEquals(listOf(selected), writes)
            compose.runOnIdle { writes.clear() }
        }
        compose.runOnIdle { connected = false }
        once.assertIsNotEnabled()
        twice.assertIsNotEnabled()
        assertTrue(writes.isEmpty())
    }
}
