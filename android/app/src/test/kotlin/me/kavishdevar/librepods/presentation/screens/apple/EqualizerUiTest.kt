package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h830dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EqualizerUiTest : ComposeScreenTest() {
    private var visible by mutableStateOf(true)
    private var session by mutableStateOf<Long?>(1L)
    private var eq by mutableStateOf(CustomEq(2, 18, 50, 85))
    private var hasReport by mutableStateOf(true)
    private var requested by mutableStateOf<CustomEq?>(null)
    private var settings by mutableStateOf(AppleSettings())
    private val modes = mutableListOf<Boolean>()
    private val writes = mutableListOf<CustomEq>()

    private fun show(system: DesignSystem = DesignSystem.Apple, direction: LayoutDirection = LayoutDirection.Ltr) {
        render(system) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                if (visible) EqualizerScreen(
                    AppleUiState(
                        state = AppleState(customEq = eq.takeIf { hasReport }, requestedEq = requested),
                        settings = settings
                    ),
                    {}, { modes.add(it) },
                    { low, mid, high -> writes.add(CustomEq(2, low, mid, high)) }, session,
                    saveCurve = { previous, next -> settings = settings.updateSavedEq(previous, next) }
                )
            }
        }
        assertTrue(modes.isEmpty())
        assertTrue(writes.isEmpty())
    }

    private fun band(label: Int) = compose.onNodeWithContentDescription(host.get().getString(label))

    private fun value(label: Int) =
        band(label).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun change(label: Int, to: Float) {
        band(label).performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(to)) }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun leave() {
        compose.runOnIdle { visible = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun savingIsLocalAndRecallCanBeUndoneWithoutLeavingTheScreen() {
        show()
        val saved = eq
        row(R.string.eq_save_curve).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(saved, settings.savedEq)
            eq = CustomEq(2, 82, 9, 55)
        }
        row(R.string.eq_use_curve).performScrollTo().assertIsDisplayed()
        assertTrue(writes.isEmpty())
        assertTrue(modes.isEmpty())
        snapshot("eq-saved-apple")
        compose.mainClock.autoAdvance = false
        row(R.string.eq_use_curve).performClick()
        advanceUiBy(150)
        assertEquals(listOf(saved), writes)
        compose.runOnIdle { requested = saved }
        advanceUiBy(70)
        row(R.string.undo).performScrollTo().performClick()
        advanceUiBy(180)
        assertEquals(listOf(saved, eq), writes)
        leave()
        assertEquals(saved, settings.savedEq)
        assertEquals(2, writes.size)
    }

    @Test fun changingAndRemovingTheLocalCopyHaveDistinctConfirmationAndNeverWrite() {
        val other = CustomEq(2, 85, 1, 22)
        settings = settings.copy(savedEq = other)
        show(DesignSystem.Material)
        row(R.string.eq_replace_curve).performScrollTo().performClick()
        row(R.string.eq_local_copy).assertIsDisplayed()
        row(R.string.cancel).performClick()
        assertEquals(other, settings.savedEq)
        row(R.string.eq_replace_curve).performScrollTo().performClick()
        row(android.R.string.ok).performClick()
        compose.waitForIdle()
        assertEquals(eq, settings.savedEq)
        row(R.string.eq_use_curve).assertIsNotEnabled()
        row(R.string.eq_remove_curve).performScrollTo().performClick()
        row(android.R.string.ok).performClick()
        compose.waitForIdle()
        row(R.string.eq_save_curve).performScrollTo().assertIsDisplayed()
        assertEquals(null, settings.savedEq)
        leave()
        assertTrue(writes.isEmpty())
        assertTrue(modes.isEmpty())
    }

    @Test fun aNewConnectionCannotAcceptTheOldReplacementDialog() {
        val other = CustomEq(2, 99, 85, 1)
        settings = settings.copy(savedEq = other)
        show(DesignSystem.Material)
        row(R.string.eq_replace_curve).performScrollTo().performClick()
        row(R.string.eq_local_copy).assertIsDisplayed()
        compose.runOnIdle { session = 2L }
        row(R.string.eq_local_copy).assertDoesNotExist()
        assertEquals(other, settings.savedEq)
        compose.runOnIdle { session = null }
        row(R.string.eq_use_curve).performScrollTo().assertIsNotEnabled()
        leave()
        assertTrue(writes.isEmpty())
    }

    @Test fun distinguishesMissingAndUnconfirmedCurvesFromFreshReports() {
        hasReport = false
        show()
        row(R.string.eq_no_report).assertIsDisplayed()
        band(R.string.eq_mid).assertDoesNotExist()
        row(R.string.custom).performClick()
        assertEquals(listOf(true), modes)
        compose.runOnIdle { requested = CustomEq(2, 50, 50, 50) }
        row(R.string.eq_no_report).assertDoesNotExist()
        row(R.string.eq_unconfirmed).assertIsDisplayed()
        assertEquals(50f, value(R.string.eq_high), 0f)
        snapshot("eq-not-confirmed")
        compose.runOnIdle { hasReport = true; requested = null }
        row(R.string.eq_unconfirmed).assertDoesNotExist()
        assertEquals(85f, value(R.string.eq_high), 0f)
        leave()
        assertEquals(listOf(true), modes)
        assertTrue(writes.isEmpty())
    }

    @Test fun anIncomingReportMergesUntouchedBandsAndDoesNotReplayOnTimeout() {
        show()
        compose.mainClock.autoAdvance = false
        change(R.string.eq_high, 75f)
        compose.runOnIdle { eq = eq.copy(low = 20) }
        advanceUiBy(48)
        assertEquals(75f, value(R.string.eq_high), 0f)
        assertEquals(20f, value(R.string.eq_low), 0f)
        advanceUiBy(150)
        assertEquals(listOf(eq.copy(high = 75)), writes)
        advanceUiBy(800)
        assertEquals(85f, value(R.string.eq_high), 0f)
        leave()
        assertEquals(1, writes.size)
    }

    @Test fun aReconnectOrDisabledModeDropsTheDraftAndLeavesNoInteractiveThumb() {
        show()
        compose.mainClock.autoAdvance = false
        change(R.string.eq_high, 75f)
        compose.runOnIdle { session = 2L }
        advanceUiBy(160)
        assertEquals(85f, value(R.string.eq_high), 0f)
        change(R.string.eq_low, 45f)
        compose.runOnIdle { session = null }
        advanceUiBy(160)
        band(R.string.eq_low).assertIsNotEnabled()
        row(R.string.reset).assertIsNotEnabled()
        compose.runOnIdle { session = 3L }
        advanceUiBy(16)
        change(R.string.eq_mid, 30f)
        compose.runOnIdle { eq = eq.copy(state = 1) }
        advanceUiBy(800)
        band(R.string.eq_mid).assertDoesNotExist()
        leave()
        assertTrue(writes.isEmpty())
    }

    @Test fun resetCanBeUndoneAndTappingTheCurrentModeNeverResendsIt() {
        show()
        row(R.string.custom).performClick()
        assertTrue(modes.isEmpty())
        compose.mainClock.autoAdvance = false
        row(R.string.reset).performClick()
        advanceUiBy(32)
        row(R.string.undo).performClick()
        advanceUiBy(240)
        assertTrue(writes.isEmpty())
        assertEquals(85f, value(R.string.eq_high), 0f)
        change(R.string.eq_high, 70f)
        row(R.string.recommended).performClick()
        leave()
        assertEquals(listOf(eq.copy(high = 70)), writes)
        assertEquals(listOf(false), modes)
    }

    @Test fun draggingFromTheEdgeOfTheThumbMovesOnlyThatBand() {
        show()
        band(R.string.eq_mid).performTouchInput {
            val start = center + Offset(20.dp.toPx(), 0f)
            swipe(start, start - Offset(0f, 140.dp.toPx()), 320)
        }
        compose.waitForIdle()
        assertEquals(100f, value(R.string.eq_mid), 0f)
        assertEquals(18f, value(R.string.eq_low), 0f)
        assertEquals(85f, value(R.string.eq_high), 0f)
        leave()
        assertEquals(eq.copy(mid = 100), writes.last())
    }

    @Test fun keyboardArrowsAndRangeKeysOperateTheFocusedBand() {
        show()
        band(R.string.eq_low).requestFocus()
        band(R.string.eq_low).performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(19f, value(R.string.eq_low), 0f)
        band(R.string.eq_low).performKeyInput {
            pressKey(Key.MoveEnd)
            pressKey(Key.DirectionDown)
        }
        assertEquals(99f, value(R.string.eq_low), 0f)
        band(R.string.eq_low).performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(0f, value(R.string.eq_low), 0f)
        leave()
        assertEquals(eq.copy(low = 0), writes.last())
    }

    @Test @Config(qualifiers = "ldrtl-w400dp-h800dp-xxhdpi")
    fun rightToLeftKeepsTheCurveAndLabelsOverTheRightBands() {
        show(direction = LayoutDirection.Rtl)
        val low = band(R.string.eq_low).fetchSemanticsNode().boundsInRoot
        val high = band(R.string.eq_high).fetchSemanticsNode().boundsInRoot
        assertTrue(low.center.x > high.center.x)
        assertTrue(low.center.y > high.center.y)
        val label = row(R.string.eq_low).fetchSemanticsNode().boundsInRoot
        assertEquals(low.center.x, label.center.x, 1f)
        snapshot("equalizer-rtl")
        val image = compose.onRoot().captureToImage().toPixelMap()
        val outer = (low.center.x - high.center.x) / 8
        val left = image[(high.center.x - outer).toInt(), high.center.y.toInt()]
        val right = image[(low.center.x + outer).toInt(), low.center.y.toInt()]
        assertTrue("High thumb should meet the warm end of the curve, found $left", left.red > left.blue + .15f)
        assertTrue("Low thumb should meet the cool end of the curve, found $right", right.blue > right.red + .15f)
    }

    @Test fun immediateExitAfterResetFlushesOneCompleteCurve() {
        show()
        snapshot("equalizer-apple")
        row(R.string.eq_low).assertReadableText()
        compose.mainClock.autoAdvance = false
        row(R.string.reset).performClick()
        leave()
        assertEquals(listOf(CustomEq(2, 50, 50, 50)), writes)
    }

    @Test @Config(qualifiers = "zh-rCN-w390dp-h830dp-night-xxhdpi")
    fun threeIndependentTouchTargetsAndOneAtomicAdjustment() {
        show(DesignSystem.Material)
        snapshot("equalizer-material")
        row(R.string.eq_low).assertReadableText()
        listOf(R.string.eq_low, R.string.eq_mid, R.string.eq_high).forEach {
            band(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        assertEquals(18f, value(R.string.eq_low), 0f)
        assertEquals(50f, value(R.string.eq_mid), 0f)
        assertEquals(85f, value(R.string.eq_high), 0f)
        compose.mainClock.autoAdvance = false
        change(R.string.eq_high, 16f)
        change(R.string.eq_mid, 100f)
        change(R.string.eq_low, 74f)
        leave()
        assertEquals(listOf(CustomEq(2, 74, 100, 16)), writes)
    }

    @Test @Config(qualifiers = "de-w320dp-h620dp-xxhdpi", fontScale = 2f)
    fun savedCurveActionsAndConfirmationFitAnEnlargedNarrowLayout() {
        val stored = CustomEq(2, 93, 37, 15)
        settings = settings.copy(savedEq = stored)
        show(DesignSystem.Material)
        for (id in listOf(R.string.eq_use_curve, R.string.eq_replace_curve, R.string.eq_remove_curve)) {
            row(id).performScrollTo().assertIsDisplayed().assertReadableText()
        }
        snapshot("eq-saved-material-large")
        row(R.string.eq_replace_curve).performScrollTo().performClick()
        row(R.string.eq_local_copy).performScrollTo().assertIsDisplayed()
        row(android.R.string.ok).performScrollTo().assertIsDisplayed()
        row(R.string.cancel).performScrollTo().performClick()
        assertEquals(stored, settings.savedEq)
        assertTrue(writes.isEmpty())
    }

    @Test @Config(qualifiers = "de-w320dp-h620dp-xxhdpi", fontScale = 2f)
    fun largeLabelsAndValuesStayReachable() {
        show()
        row(R.string.reset).performScrollTo().assertIsDisplayed()
        snapshot("equalizer-large")
        row(R.string.eq_low).assertIsDisplayed()
        row(R.string.eq_mid).assertIsDisplayed()
        row(R.string.eq_high).assertIsDisplayed()
    }
}
