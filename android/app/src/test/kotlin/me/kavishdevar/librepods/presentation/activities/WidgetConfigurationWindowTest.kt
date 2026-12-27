package me.kavishdevar.librepods.presentation.activities

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.app.AccessibilitySettings
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h700dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetConfigurationWindowTest : AccessoryScreenTest() {
    private var settings by mutableStateOf(AppSettingsEntity(
        nightMode = NightTheme.Dark, colorStyle = ColorStyle.Custom, contrastLevel = 0.8, amoledMode = true,
        accessibilitySettings = AccessibilitySettings(
            differentiateWithoutColor = true, reduceTransparency = true, increaseContrast = true, showBorders = true
        )
    ))
    private var page by mutableStateOf(WidgetPage.Waiting)
    private var selected by mutableStateOf<MacAddress?>(null)
    private val actions = mutableListOf<WidgetPage>()
    private var cancels = 0
    private var saves = 0

    private fun show(fontScale: Float? = null, empty: Boolean = false) {
        val pair = device("Studio")
        renderRaw(fontScale) {
            WidgetConfigurationWindow(settings, page, { actions.add(it) }, { cancels++ }) {
                assertEquals(settings.accessibilitySettings, LocalAccessibilitySettings.current)
                assertFalse(LocalGlassEffects.current)
                assertTrue(LocalDesign.current.amoledMode)
                assertEquals(settings.contrastLevel, LocalDesign.current.contrastLevel, 0.0)
                assertTrue(MaterialTheme.colorScheme.surface.luminance() < 0.03f)
                WidgetDevicePickerContent(
                    battery = false, devices = if (empty) emptyMap() else mapOf(pair.macAddress to pair),
                    pickedDevice = selected, saving = false, onDevicePicked = { selected = it },
                    onDoneClicked = { saves++ }, onCancelClicked = { cancels++ },
                    retryMissingDevices = if (empty) null else { { actions.add(WidgetPage.DevicesError) } }
                )
            }
        }
    }

    private fun background() = compose.onRoot().captureToImage().toPixelMap()[6, 6].luminance()

    @Test fun missingDevicesDoNotConfuseAReadErrorWithAPairingPrompt() {
        for (battery in listOf(true, false)) {
            for (bluetooth in listOf(true, false)) {
                assertEquals(WidgetPage.Waiting, widgetDevicePage(battery, false, true, false, bluetooth))
                assertEquals(WidgetPage.DevicesError, widgetDevicePage(battery, false, false, true, bluetooth))
                assertEquals(WidgetPage.Picker, widgetDevicePage(battery, true, false, true, bluetooth))
                val expected = when {
                    battery -> WidgetPage.Picker
                    bluetooth -> WidgetPage.Pair
                    else -> WidgetPage.BluetoothOff
                }
                assertEquals(expected, widgetDevicePage(battery, false, false, false, bluetooth))
            }
        }
    }

    @Test fun everyLoadStateUsesTheSavedThemeAndOffersTheMatchingAction() {
        show()
        val window = host.get().window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        row(R.string.widget_waiting).assertIsDisplayed()
        assertTrue(background() < 0.03f)
        assertFalse(bars.isAppearanceLightStatusBars)
        assertFalse(bars.isAppearanceLightNavigationBars)
        compose.runOnIdle { settings = settings.copy(nightMode = NightTheme.Light) }
        compose.waitForIdle()
        assertTrue(background() > 0.8f)
        assertTrue(bars.isAppearanceLightStatusBars)
        assertTrue(bars.isAppearanceLightNavigationBars)
        compose.runOnIdle { settings = settings.copy(nightMode = NightTheme.Dark) }
        val actionable = WidgetPage.entries.filter { it.action != null }
        for (status in actionable) {
            compose.runOnIdle { page = status }
            status.message?.let { row(it).assertIsDisplayed() }
            compose.onNodeWithText("Studio").assertDoesNotExist()
            assertTrue(background() < 0.03f)
            row(requireNotNull(status.action)).performScrollTo().assertIsDisplayed().performClick()
            assertEquals(status, actions.last())
        }
        assertEquals(actionable, actions)
        row(R.string.cancel).performScrollTo().performClick()
        assertEquals(1, cancels)
        assertEquals(0, saves)
    }

    @Test @Config(qualifiers = "de-w320dp-h500dp-notnight-xhdpi")
    fun largeTextCanFinishSetupRetryAMissingPairAndSelectAnAvailableOne() {
        page = WidgetPage.Setup
        show(2f)
        row(R.string.widget).assertIsDisplayed()
        row(R.string.widget_setup_required).performScrollTo().assertIsDisplayed()
        snapshot("widget-setup-large")
        row(R.string.cancel).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { page = WidgetPage.Pair }
        row(R.string.devices_settings).performScrollTo().assertIsDisplayed()
        snapshot("widget-pair-large")
        compose.runOnIdle { page = WidgetPage.Picker }
        row(R.string.widget_no_devices).assertDoesNotExist()
        row(R.string.storage_retry).performScrollTo().performClick()
        assertEquals(listOf(WidgetPage.DevicesError), actions)
        row(R.string.widget_done).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Studio").performScrollTo().performClick()
        row(R.string.widget_done).performScrollTo().assertIsEnabled().performClick()
        snapshot("widget-picker-large")
        assertEquals(1, saves)
        assertEquals(0, cancels)
    }

    @Test fun emptyPickerIsNotAReadErrorAndCanBeCancelled() {
        page = WidgetPage.Picker
        show(empty = true)
        row(R.string.widget_no_devices).assertIsDisplayed()
        row(R.string.storage_retry).assertDoesNotExist()
        row(R.string.widget_done).assertDoesNotExist()
        row(R.string.cancel).performClick()
        assertEquals(1, cancels)
        assertEquals(0, saves)
    }
}
