package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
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
    private val idle get() = row(R.string.ble_slow_idle_checks)
    private val restore get() = row(R.string.ble_restore_defaults)

    private fun show(design: DesignSystem = DesignSystem.Material) {
        render(design) {
            BLESettingsScreen(options = stored) {
                writes.add(it)
                stored = it
            }
        }
    }

    @Test fun idleChecksAreOptionalAndSurviveSwitchingToImmediateDelivery() {
        show()
        idle.performScrollTo().assertIsOff().performClick().assertIsOn()
        snapshot("ble-idle")
        assertEquals(listOf(Options(slowIdleChecks = true)), writes)
        immediate.performScrollTo().performClick()
        idle.assertDoesNotExist()
        assertEquals(Options(reportDelay = 0L, slowIdleChecks = true), stored)
        immediate.performScrollTo().performClick()
        idle.performScrollTo().assertIsOn()
        restore.performScrollTo().performClick()
        assertEquals(4, writes.size)
        assertEquals(Options(), stored)
        idle.performScrollTo().assertIsOff()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-night-xhdpi")
    fun idleSwitchFollowsTheEffectiveSliderDelayAndCommitsPendingEdits() {
        stored = Options(reportDelay = 1_000L)
        show(DesignSystem.Apple)
        idle.assertDoesNotExist()
        val progress = checkNotNull(slider.fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
        compose.runOnIdle { assertTrue(progress(500f)) }
        idle.performScrollTo().performClick()
        assertEquals(listOf(Options(reportDelay = 500L, slowIdleChecks = true)), writes)
        restore.performScrollTo().assertIsDisplayed()
        row(R.string.ble_slow_idle_checks_help).assertIsDisplayed()
        snapshot("ble-idle-zh")
        pause.performScrollTo().performClick().assertIsOn()
        assertEquals(Options(reportDelay = 500L, pauseWhenScreenOff = true, slowIdleChecks = true), stored)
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

    private fun checkNarrowLabel() {
        val text = host.get().getString(R.string.ble_pause_display_off)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        for (line in 0 until layout.lineCount) {
            val end = layout.getLineEnd(line, visibleEnd = true)
            assertFalse(layout.isLineEllipsized(line))
            if (end in 1 until text.length) {
                assertFalse("Word split at ${text.take(end)}|${text.drop(end)}",
                    text[end - 1].isLetter() && text[end].isLetter())
            }
        }
    }

    @Test @Config(qualifiers = "de-w300dp-h560dp-xhdpi", fontScale = 2f)
    fun applePauseLabelKeepsWholeWordsAndAnAccessibleSwitch() {
        show(DesignSystem.Apple)
        pause.performScrollTo().assertIsDisplayed()
        snapshot("ble-large-apple")
        checkNarrowLabel()
        pause.performClick().assertIsOn()
        assertEquals(1, writes.size)
    }

    @Test @Config(qualifiers = "de-w300dp-h560dp-xhdpi", fontScale = 2f)
    fun narrowLargeTextKeepsBothExplanationsAndAllSettingsReachable() {
        stored = Options(0, 0, false)
        show()
        pause.performScrollTo().assertIsDisplayed()
        row(R.string.ble_pause_display_off_help).assertIsDisplayed()
        snapshot("ble-large-before")
        checkNarrowLabel()
        immediate.performScrollTo().performClick().assertIsOff()
        assertEquals(250L, stored.reportDelay)
        for (id in listOf(R.string.low_power, R.string.balanced, R.string.low_latency)) {
            row(id).performScrollTo().assertIsDisplayed()
        }
        slider.performScrollTo().assertIsDisplayed()
        idle.performScrollTo().assertIsDisplayed()
        row(R.string.ble_slow_idle_checks_help).performScrollTo().assertIsDisplayed()
        restore.performScrollTo().assertIsDisplayed()
        snapshot("ble-large-after")
        pause.performScrollTo().performClick().assertIsOn()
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

    private fun delayTicks(design: DesignSystem) {
        stored = Options(1, 254L)
        show(design)
        compose.mainClock.autoAdvance = false
        advanceUiBy(1_100)
        assertTrue(writes.isEmpty())
        fun value() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertEquals(254f, value(), 0f)
        val set = checkNotNull(slider.fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
        fun select(raw: Float, expected: Float) {
            compose.runOnIdle { set(raw) }
            advanceUiBy(32)
            assertEquals("raw=$raw", expected, value(), 0f)
        }
        for (tick in listOf(50f, 100f, 250f, 500f, 750f, 1_000f, 1_500f, 2_000f, 2_500f)) {
            if (tick != 50f) select(tick - 20f, tick)
            if (tick != 2_500f) select(tick + 20f, tick)
        }
        select(2_386.4f, 2_386f)
        select(1_002.7057f, 1_000f)
        select(1_021.4f, 1_021f)
        select(254f, 250f)
        assertTrue(writes.isEmpty())
        advanceUiBy(1_100)
        assertEquals(listOf(Options(1, 250L)), writes)
    }

    @Test fun materialSnapsOnlyNewEditsToTheNineDelayTicks() = delayTicks(DesignSystem.Material)
    @Test fun appleSnapsOnlyNewEditsToTheNineDelayTicks() = delayTicks(DesignSystem.Apple)

    private fun dragOffTick(design: DesignSystem, rtl: Boolean) {
        stored = Options(1, 1_000L)
        show(design)
        slider.performScrollTo().assertIsDisplayed()
        slider.performTouchInput {
            val start = (1_000f - 50f) / (2_500f - 50f)
            down(Offset(width * (if (rtl) 1f - start else start), centerY))
            repeat(72) { moveBy(Offset(if (rtl) -1f else 1f, 0f), 5L) }
            up()
        }
        compose.waitForIdle()
        val value = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertTrue("stuck at $value", value in 1_040f..1_480f)
        compose.mainClock.autoAdvance = false
        advanceUiBy(1_100)
        assertEquals(listOf(stored.copy(reportDelay = value.toLong())), writes)
    }

    @Test @Config(qualifiers = "w390dp-h920dp-xxhdpi")
    fun finePointerDeltasCanEscapeAMaterialTick() = dragOffTick(DesignSystem.Material, rtl = false)

    @Test @Config(qualifiers = "he-rIL-ldrtl-w390dp-h920dp-xxhdpi")
    fun finePointerDeltasCanEscapeAnAppleTickInRtl() = dragOffTick(DesignSystem.Apple, rtl = true)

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
