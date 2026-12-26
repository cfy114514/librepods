package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.Options
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BleSettingsUiTest : ComposeScreenTest() {
    private var stored by mutableStateOf(Options())
    private val writes = mutableListOf<Options>()
    private val slider get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
    private val pause get() = row(R.string.ble_pause_display_off)
    private val immediate get() = row(R.string.ble_immediate_reports)
    private val restore get() = row(R.string.ble_restore_defaults)

    private fun show(design: DesignSystem = DesignSystem.Material) {
        render(design) {
            BLESettingsScreen(options = stored) {
                writes.add(it)
                stored = it
            }
        }
    }

    @Test fun standbyAndBatchControlsAreIndependentAndResetInOneWrite() {
        assertEquals(AppSettingsEntity().bleOptions(), Options())
        show()
        pause.assertIsOff()
        immediate.assertIsOff()
        row(R.string.balanced).assertIsSelected()
        restore.performScrollTo().assertIsNotEnabled()
        assertTrue(writes.isEmpty())
        pause.performScrollTo().performClick().assertIsOn()
        immediate.performScrollTo().performClick().assertIsOn()
        slider.assertDoesNotExist()
        row(R.string.low_latency).performScrollTo().performClick().assertIsSelected()
        assertEquals(Options(2, 0, true), stored)
        restore.performScrollTo().performClick().assertIsNotEnabled()
        assertEquals(Options(), stored)
        assertEquals(4, writes.size)
        pause.performScrollTo().assertIsOff()
        immediate.assertIsOff()
        row(R.string.balanced).assertIsSelected()
        slider.performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-night-xhdpi")
    fun immediateDeliveryRestoresTheOldIntervalAndReflectsExternalChanges() {
        stored = Options(2, 1_500, true)
        show(DesignSystem.Apple)
        pause.assertIsOn()
        row(R.string.ble_pause_display_off_help).assertIsDisplayed()
        snapshot("ble-standby-zh")
        immediate.performClick()
        slider.assertDoesNotExist()
        assertEquals(Options(2, 0, true), stored)
        immediate.performClick()
        assertEquals(Options(2, 1_500, true), stored)
        val info = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(1_500f, info.current, 0f)
        compose.runOnIdle { stored = Options(0, 0, false) }
        pause.assertIsOff()
        immediate.assertIsOn()
        slider.assertDoesNotExist()
        row(R.string.low_power).assertIsSelected()
        assertEquals(2, writes.size)
    }

    @Test fun twoUpdatesBeforeTheNextFrameDoNotLoseTheSelectedDelay() {
        show()
        val progress = checkNotNull(slider.fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
        val toggle = checkNotNull(pause.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            assertTrue(progress(750f))
            assertTrue(toggle())
        }
        assertEquals(listOf(Options(1, 750, true)), writes)
        compose.mainClock.autoAdvance = false
        advanceUiBy(1_100)
        compose.mainClock.autoAdvance = true
        assertEquals(listOf(Options(1, 750, true)), writes)
    }

    @Test @Config(qualifiers = "de-w300dp-h560dp-xhdpi", fontScale = 2f)
    fun narrowLargeTextKeepsBothExplanationsAndAllSettingsReachable() {
        stored = Options(0, 0, false)
        show()
        pause.performScrollTo().assertIsDisplayed()
        row(R.string.ble_pause_display_off_help).assertIsDisplayed()
        snapshot("ble-large-before")
        immediate.performScrollTo().performClick().assertIsOff()
        assertEquals(250L, stored.reportDelay)
        for (id in listOf(R.string.low_power, R.string.balanced, R.string.low_latency)) {
            row(id).performScrollTo().assertIsDisplayed()
        }
        slider.performScrollTo().assertIsDisplayed()
        restore.performScrollTo().assertIsDisplayed()
        snapshot("ble-large-after")
    }

    @Test fun immediateDeliveryAtStartupNeverWritesTheMinimumDelay() {
        stored = Options(0, 0, false)
        show()
        slider.assertDoesNotExist()
        immediate.assertIsOn()
        snapshot("ble-now")
        pause.performClick()
        assertEquals(listOf(Options(0, 0, true)), writes)
        immediate.performClick()
        assertEquals(Options(0, 250, true), stored)
        slider.performScrollTo().assertIsDisplayed()
    }

    private fun checkText() {
        for (res in listOf(
            R.string.ble_pause_display_off_help, R.string.ble_immediate_reports_help,
            R.string.ble_scan_mode_balanced_description, R.string.ble_scan_mode_low_power_description,
            R.string.ble_scan_mode_low_latency_description
        )) {
            val label = host.get().getString(res)
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performScrollTo().assertIsDisplayed().assertReadableText(label)
        }
    }

    @Test fun selectedAndUnselectedChoicesAreLegibleInMaterial() {
        show()
        checkText()
    }

    @Test @Config(qualifiers = "w390dp-h800dp-night-xhdpi")
    fun selectedAndUnselectedChoicesAreLegibleInMaterialNight() {
        show()
        checkText()
    }

    @Test fun selectedAndUnselectedChoicesAreLegibleInApple() {
        show(DesignSystem.Apple)
        checkText()
    }
}
