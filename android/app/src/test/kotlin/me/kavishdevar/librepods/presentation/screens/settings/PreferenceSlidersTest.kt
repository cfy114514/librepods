package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.materialkolor.PaletteStyle
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.screens.apple.HeartRateScreen
import me.kavishdevar.librepods.presentation.screens.settings.appearance.AppColorSettingsScreen
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreferenceSlidersTest : ComposeScreenTest() {
    private var shown by mutableStateOf(true)
    private var delay by mutableStateOf(250L)
    private val changes = mutableListOf<Long>()
    private val colors = mutableListOf<Color>()
    private val contrasts = mutableListOf<Float>()
    private val delayRange = 50f..2500f

    private fun slider(range: ClosedFloatingPointRange<Float>) = compose.onNode(
        SemanticsMatcher("Slider in $range") {
            it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.range == range
        }
    )

    private fun change(range: ClosedFloatingPointRange<Float>, vararg values: Float) {
        val node = slider(range).performScrollTo().assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        for (to in values) {
            node.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(to)) }
            compose.mainClock.advanceTimeByFrame()
        }
    }

    private fun exit() {
        compose.runOnIdle { shown = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun showDelay(system: DesignSystem = DesignSystem.Material) {
        render(system) {
            if (shown) BLESettingsScreen(
                options = BLEManager.Options(mode = 0, reportDelay = delay),
                onChange = {
                    assertEquals(0, it.mode)
                    assertFalse(it.pauseWhenScreenOff)
                    changes.add(it.reportDelay)
                }
            )
        }
    }

    @Test fun openingBluetoothSettingsDoesNotPersistAnything() {
        showDelay()
        compose.mainClock.autoAdvance = false
        advanceUiBy(1_100)
        compose.mainClock.autoAdvance = true
        assertTrue(changes.toString(), changes.isEmpty())
    }

    @Test fun returnedOrResetReportDelayIsReflectedWithoutWritingItBack() {
        showDelay()
        compose.runOnIdle { delay = 1_500 }
        val progress = slider(delayRange).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(1_500f, progress.current, 0f)
        assertTrue(changes.isEmpty())
    }

    @Test fun exitingQuicklySavesOnlyTheLastBluetoothReportDelay() {
        showDelay(DesignSystem.Apple)
        change(delayRange, 750f, 1_000f, 1_500f)
        assertTrue(changes.isEmpty())
        exit()
        assertEquals(listOf(1_500L), changes)
    }

    @Test fun pausingAndThenExitingDoesNotCommitAnEditTwice() {
        showDelay()
        change(delayRange, 750f, 1_000f)
        compose.runOnIdle { host.pause() }
        assertEquals(listOf(1_000L), changes)
        compose.runOnIdle { host.resume() }
        exit()
        assertEquals(listOf(1_000L), changes)
    }

    @Test fun repeatedEditsRestartTheDebounceAndSaveAfterIdle() {
        showDelay()
        change(delayRange, 750f)
        advanceUiBy(600)
        change(delayRange, 1_500f)
        advanceUiBy(600)
        assertTrue(changes.toString(), changes.isEmpty())
        advanceUiBy(600)
        assertEquals(listOf(1_500L), changes)
        exit()
        assertEquals(listOf(1_500L), changes)
    }

    @Test fun switchingAccessoriesDuringADragCannotOverwriteTheNewThreshold() {
        var device by mutableStateOf("first")
        val writes = mutableListOf<Pair<String, Int>>()
        render {
            val owner = device
            val settings = AppleSettings(hrmAlertThreshold = if (owner == "first") 150 else 140)
            if (shown) HeartRateScreen(
                AppleUiState(settings = settings), null, {}, {}, emptyList(), {},
                updateSettings = { writes.add(owner to it(settings).hrmAlertThreshold) },
                editOwner = owner
            )
        }
        change(120f..200f, 173f)
        compose.runOnIdle { device = "next" }
        advanceUiBy(500)
        assertTrue(writes.toString(), writes.isEmpty())
        val info = slider(120f..200f).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(140f, info.current, 0f)
        change(120f..200f, 160f)
        exit()
        assertEquals(listOf("next" to 160), writes)
    }

    @Test fun heartRateThresholdStoresTheDisplayedIntegerAfterImmediateExit() {
        val settings = AppleSettings(hrmAlertThreshold = 150)
        val writes = mutableListOf<Int>()
        render {
            if (shown) HeartRateScreen(
                AppleUiState(settings = settings), null, {}, {}, emptyList(), {},
                updateSettings = { writes += it(settings).hrmAlertThreshold }
            )
        }
        change(120f..200f, 133f, 176.8f)
        exit()
        assertEquals(listOf(177), writes)
    }

    private fun showColors(design: DesignSystem = DesignSystem.Material) {
        render(design) {
            if (shown) AppColorSettingsScreen(
                colorStyle = ColorStyle.Custom, onColorStyleChanged = {},
                selectedColor = Color.Red, onColorChanged = { colors.add(it) },
                paletteStyle = PaletteStyle.TonalSpot, onPaletteStyleChanged = {},
                contrastValue = 0f, onContrastValueChange = { contrasts.add(it) },
                amoledMode = false, onAmoledModeChanged = {}
            )
        }
    }

    @Test fun openingColorSettingsNeverOverwritesTheUsersPalette() {
        showColors()
        compose.mainClock.autoAdvance = false
        advanceUiBy(300)
        compose.mainClock.autoAdvance = true
        assertEquals(emptyList<Color>(), colors)
        assertEquals(emptyList<Float>(), contrasts)
    }

    @Test fun quickExitSavesContrastWithoutTouchingHue() {
        showColors()
        change(-1f..1f, .9f, .5f)
        exit()
        assertTrue(colors.isEmpty())
        assertEquals(listOf(.5f), contrasts)
    }

    @Test fun hueIsKeyboardAccessibleAndCommitsOnceOnExit() {
        showColors(DesignSystem.Apple)
        change(0f..360f, 240f, 120f)
        exit()
        assertEquals(listOf(Color.Green), colors)
        assertTrue(contrasts.isEmpty())
    }
}
