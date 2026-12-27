package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.DeviceListContent
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.screens.apple.RenameEditor
import me.kavishdevar.librepods.presentation.TestAppleSettings
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w1160dp-h820dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveDeviceUiTest : AccessoryScreenTest() {
    private val width = mutableStateOf(1160.dp)
    private val fold = mutableStateOf<FoldGap?>(null)
    private val stack = NavBackStack<Screen>(Screen.DeviceList)
    private val devices = mutableStateOf<Map<MacAddress, Device<*, *, *>>>(emptyMap())
    private lateinit var first: AppleDevice
    private lateinit var other: AppleDevice
    private var writes = 0

    private fun show(design: DesignSystem = DesignSystem.Material, scale: Float = 1f, edit: Boolean = false) {
        first = device("AirPods Pro 3", state = AppleState(
            battery = setOf(
                charge(BatteryComponent.LEFT, 87), charge(BatteryComponent.RIGHT, 83),
                charge(BatteryComponent.CASE, 56, BatteryStatus.CHARGING)
            ),
            controlStates = mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(2))
        ))
        other = device("AirPods Max", AirPodsModel.AIRPODS_MAX_USBC, state = AppleState(
            battery = setOf(charge(BatteryComponent.HEADSET, 74))
        ))
        val away = device("Travel", connection = ConnectionState.AVAILABLE)
        devices.value = listOf(first, other, away).associateBy { it.macAddress }
        stack.add(Screen.AppleScreen(first.macAddress))
        if (edit) stack.add(Screen.Rename(first.macAddress))
        render(design, scale) {
            val peers = connectedAccessories(devices.value)
            Box(Modifier.width(width.value).fillMaxHeight()) {
                AdaptiveDeviceLayout(stack, devices, peers, fold.value) { split ->
                    ScreenNavDisplay(stack, swipeEnabled = true) { screen, back ->
                        when (screen) {
                            Screen.DeviceList -> DeviceListContent(
                                devices.value.values.filterIsInstance<AppleDevice>(),
                                split, true, null, false, {},
                                { stack.add(Screen.AppSettings) }, { stack.add(Screen.AppleScreen(it)) },
                                { stack.add(Screen.HeartRate(it)) }, { _, _, _ -> writes++ },
                                { stack.add(Screen.FindNearby(it)) }
                            )
                            is Screen.AppleScreen -> {
                                val device = devices.value[screen.macAddress] as AppleDevice
                                TestAppleSettings(
                                    AppleUiState(
                                        state = device.state.collectAsState().value,
                                        metadata = device.metadata.collectAsState().value
                                    ),
                                    device, back, { stack.add(Screen.Rename(screen.macAddress)) }
                                ) { writes++ }
                            }
                            is Screen.Rename -> RenameEditor("AirPods Pro 3", true, back) { writes++; true }
                            else -> Text(screen.toString())
                        }
                    }
                }
            }
        }
    }

    private fun tab(label: String) = compose.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    )

    private fun tab(label: Int) = tab(host.get().getString(label))

    private fun update(action: () -> Unit) {
        compose.runOnIdle(action)
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w1160dp-h820dp-mdpi")
    fun switchingBetweenDevicesUsesOneDetailAndNeverChangesTheBluetoothSession() {
        show()
        tab("AirPods Pro 3").assertIsSelected()
        tab("Travel").assertDoesNotExist()
        snapshot("tablet-zh-material")
        tab("AirPods Max").performClick()
        tab("AirPods Max").assertIsSelected()
        assertEquals(listOf(Screen.DeviceList, Screen.AppleScreen(other.macAddress)), stack.toList())
        tab(R.string.settings).performClick()
        tab(R.string.settings).assertIsSelected()
        assertEquals(listOf(Screen.DeviceList, Screen.AppSettings), stack.toList())
        tab(R.string.devices).performClick()
        tab(R.string.devices).assertIsSelected()
        compose.onNodeWithText("Travel").assertIsDisplayed()
        snapshot("tablet-zh-all")
        assertEquals(Screen.DeviceList, stack.single())
        assertEquals(0, writes)
    }

    @Test fun foldingAndUnfoldingPreserveTheOpenAccessory() {
        fold.value = FoldGap(true, 480.dp, 506.dp)
        show(DesignSystem.Apple)
        tab("AirPods Pro 3").assertIsSelected()
        snapshot("fold-book-apple")
        update {
            width.value = 430.dp
            fold.value = null
        }
        tab("AirPods Pro 3").assertDoesNotExist()
        compose.onNodeWithContentDescription(host.get().getString(R.string.back)).assertIsDisplayed()
        update { width.value = 1160.dp }
        tab("AirPods Pro 3").assertIsSelected()
        assertEquals(Screen.AppleScreen(first.macAddress), stack.last())
        assertEquals(0, writes)
    }

    @Test fun horizontalFoldPlacesAllNavigationAboveTheGap() {
        fold.value = FoldGap(false, 356.dp, 384.dp)
        show()
        val box = tab("AirPods Pro 3").assertIsSelected().fetchSemanticsNode().boundsInRoot
        assertTrue(box.bottom <= 356f)
        val back = compose.onNodeWithContentDescription(host.get().getString(R.string.back))
        assertTrue(back.fetchSemanticsNode().boundsInRoot.top >= 384f)
        snapshot("fold-tabletop-material")
        tab("AirPods Max").performClick()
        tab("AirPods Max").assertIsSelected()
        assertEquals(Screen.AppleScreen(other.macAddress), stack.last())
    }

    @Test fun dirtyRenameSurvivesCancelAndStaleTargetConfirmation() {
        show(edit = true)
        compose.onNode(hasSetTextAction()).performTextReplacement("Quiet desk")
        tab("AirPods Max").performClick()
        row(R.string.navigation_discard_title).assertIsDisplayed()
        row(R.string.cancel).performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("Quiet desk")
        tab("AirPods Max").performClick()
        row(R.string.navigation_discard_title).assertIsDisplayed()
        val replacement = device("Replacement", slot = 1)
        update { devices.value = devices.value + (replacement.macAddress to replacement) }
        row(R.string.navigation_discard).performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("Quiet desk")
        assertEquals(Screen.Rename(first.macAddress), stack.last())
        tab("Replacement").performClick()
        row(R.string.navigation_discard).performClick()
        assertEquals(Screen.AppleScreen(replacement.macAddress), stack.last())
        assertEquals(0, writes)
    }

    @Test fun theSameDraftGuardAlsoCoversPhoneBackAndRetainsTextAcrossResize() {
        show(edit = true)
        compose.onNode(hasSetTextAction()).performTextReplacement("Kitchen")
        update { width.value = 410.dp }
        compose.onNode(hasSetTextAction()).assertTextContains("Kitchen")
        update { host.get().onBackPressedDispatcher.onBackPressed() }
        row(R.string.cancel).performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("Kitchen")
        compose.onNodeWithContentDescription(host.get().getString(R.string.back)).performClick()
        row(R.string.navigation_discard).performClick()
        compose.waitForIdle()
        assertEquals(Screen.AppleScreen(first.macAddress), stack.last())
        assertEquals(0, writes)
    }

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w1160dp-h820dp-night-mdpi")
    fun rtlNavigationMirrorsThePanelButKeepsTheFoldInPhysicalWindowCoordinates() {
        fold.value = FoldGap(true, 610.dp, 634.dp)
        show(DesignSystem.Apple)
        val peer = tab("AirPods Pro 3").assertIsSelected().fetchSemanticsNode().boundsInRoot
        assertTrue("Selected item should be in the right pane, was $peer", peer.left >= 634f)
        val back = compose.onNodeWithContentDescription(host.get().getString(R.string.back))
        assertTrue(back.fetchSemanticsNode().boundsInRoot.right <= 610f)
        snapshot("fold-rtl-dark")
        tab("AirPods Max").performClick()
        assertEquals(Screen.AppleScreen(other.macAddress), stack.last())
    }

    @Test
    @Config(qualifiers = "de-w942dp-h800dp-night-mdpi")
    fun doubledFontsRetainBothDevicesAndTheSettingsAction() {
        show(scale = 2f)
        tab(R.string.settings).assertIsDisplayed()
        tab("AirPods Max").assertIsDisplayed()
        tab("AirPods Pro 3").assertIsSelected()
        snapshot("tablet-large-dark")
        tab(R.string.settings).performClick()
        tab(R.string.settings).assertIsSelected()
    }

    @Test fun ordinaryActivityCanSubscribeToWindowManagerWithoutFoldingHardware() {
        render {
            AdaptiveDeviceLayout(stack, devices, emptyList()) { split ->
                Text(if (split) "wide content" else "compact content")
            }
        }
        compose.onNodeWithText("wide content").assertIsDisplayed()
        tab(R.string.settings).performClick()
        assertEquals(Screen.AppSettings, stack.last())
    }

    @Test fun anUneditedPageSwitchNeedsNoConfirmation() {
        show(edit = true)
        tab(R.string.settings).performClick()
        row(R.string.navigation_discard_title).assertDoesNotExist()
        assertEquals(Screen.AppSettings, stack.last())
        assertEquals(0, writes)
    }
}
