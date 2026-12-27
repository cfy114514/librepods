package me.kavishdevar.librepods.presentation.components.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.ListeningChange
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "de-w320dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListeningModeFeedbackTest : ComposeScreenTest() {
    private val writes = mutableListOf<Int>()
    private var session by mutableStateOf(17L)
    private var change by mutableStateOf<ListeningChange?>(null)

    private fun label(id: Int) = host.get().getString(id)
    private fun button(id: Int) = compose.onNodeWithContentDescription(label(id))

    @Test fun appleFeedbackKeepsTheReportedSelectionAndWraps() = checkFeedback(DesignSystem.Apple)
    @Test fun materialFeedbackKeepsTheReportedSelectionAndWraps() = checkFeedback(DesignSystem.Material)

    private fun checkFeedback(system: DesignSystem) {
        render(system, 2f) {
            Surface {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    NoiseControlSettings(
                        modifier = Modifier.heightIn(min = 100.dp),
                        showOffListeningMode = true,
                        noiseControlModeValue = 2,
                        onNoiseControlModeChanged = { writes.add(it); change = ListeningChange(session, it, true) },
                        onAdaptiveStrengthChanged = { fail("Unrequested strength change") }
                    )
                    ListeningModeMessage(change, session)
                }
            }
        }
        val selected = button(R.string.noise_cancellation)
        button(R.string.transparency).performClick()
        val name = label(R.string.transparency)
        val waiting = compose.onNodeWithText(host.get().getString(R.string.listening_mode_waiting, name))
        waiting.assertIsDisplayed()
        val error = host.get().getString(R.string.listening_mode_unconfirmed, name)
        compose.runOnIdle { change = change?.copy(waiting = false) }
        waiting.assertDoesNotExist()
        compose.onNodeWithText(error).assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        if (system == DesignSystem.Apple) selected.assertIsSelected() else selected.assertIsOn()
        snapshot("mode-no-reply-$system")
        for (text in listOf(error, label(R.string.noise_cancellation), name, label(R.string.adaptive), label(R.string.off))) {
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertFalse("Clipped: $text", layout.single().hasVisualOverflow)
            if (text != error) assertTrue("Too many lines: $text", layout.single().lineCount <= 2)
        }
        compose.runOnIdle { session++ }
        compose.onNodeWithText(error).assertDoesNotExist()
        assertEquals(listOf(3), writes)
    }

    @Test fun adaptiveStillOffersOffWhenAllowedByTheHeadphones() {
        render(DesignSystem.Apple) {
            NoiseControlSettings(Modifier.height(100.dp), true, 4, { writes.add(it) },
                onAdaptiveStrengthChanged = { fail("Unexpected edit") })
        }
        button(R.string.off).assertIsDisplayed().performClick()
        assertEquals(listOf(1), writes)
    }

    @Test fun appleThumbTracksTheFingerFromEitherStartEdge() {
        var layout by mutableStateOf(LayoutDirection.Ltr)
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalLayoutDirection provides layout) {
                NoiseControlSettings(Modifier.height(64.dp), false, 2, { writes.add(it) },
                    onAdaptiveStrengthChanged = { fail("Unexpected edit") }, showLabels = false, supportsAdaptive = false)
            }
        }
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle { layout = direction; writes.clear() }
            advanceUiBy(100)
            val start = button(R.string.noise_cancellation)
            val destination = button(R.string.transparency).fetchSemanticsNode().boundsInRoot.center
            val delta = destination - start.fetchSemanticsNode().boundsInRoot.center
            start.performTouchInput { swipe(center, center + delta, 480) }
            compose.waitForIdle()
            assertEquals("$direction writes $writes", 3, writes.lastOrNull())
        }
    }

    private fun compact(mode: Int, onLevel: (Int) -> Unit = { fail("Unexpected level $it") }) {
        render(DesignSystem.Apple) {
            NoiseControlSettings(
                Modifier.height(64.dp), true, mode, { writes.add(it) },
                adaptiveStrength = 30, onAdaptiveStrengthChanged = onLevel, showLabels = false
            )
        }
    }

    @Test fun crossingTwoOptionsMakesOneChoiceOnlyAtRelease() {
        compact(2)
        val start = button(R.string.noise_cancellation)
        val origin = start.fetchSemanticsNode().boundsInRoot.center
        start.performTouchInput { down(center) }
        for (id in listOf(R.string.adaptive, R.string.transparency, R.string.off)) {
            val delta = button(id).fetchSemanticsNode().boundsInRoot.center - origin
            start.performTouchInput { moveTo(center + delta, 180) }
            advanceUiBy(100)
            assertEquals("Mode sent before release", emptyList<Int>(), writes)
        }
        start.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(1), writes)
        start.assertIsSelected()
        snapshot("mode-after-release")
    }

    @Test fun cancelledSwipeDoesNotSwitchOrAdjustAdaptive() {
        compact(4)
        val start = button(R.string.adaptive)
        val delta = button(R.string.noise_cancellation).fetchSemanticsNode().boundsInRoot.center -
            start.fetchSemanticsNode().boundsInRoot.center
        start.performTouchInput { down(center); moveTo(center + delta, 200) }
        advanceUiBy(220)
        start.performTouchInput { cancel() }
        compose.waitForIdle()
        start.assertIsSelected()
        snapshot("mode-after-cancel")
        assertTrue(writes.isEmpty())
    }

    @Test fun compactAdaptiveStrengthAcceptsAccessibleInputWhileSelected() {
        val levels = mutableListOf<Int>()
        compact(4) { levels.add(it) }
        val adjustable = button(R.string.adaptive).assertIsSelected()
        adjustable.performSemanticsAction(SemanticsActions.SetProgress) { set ->
            assertFalse(set(Float.NaN))
            assertFalse(set(30f))
            assertTrue(set(77f))
        }
        assertEquals(listOf(77), levels)
        assertTrue(writes.isEmpty())
    }

    @Test fun compactTapsUseBothEndsOfTheSameLogicalRange() {
        var layout by mutableStateOf(LayoutDirection.Ltr)
        val levels = mutableListOf<Int>()
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalLayoutDirection provides layout) {
                NoiseControlSettings(Modifier.height(64.dp), true, 4, { writes.add(it) },
                    adaptiveStrength = 40, onAdaptiveStrengthChanged = { levels.add(it) }, showLabels = false)
            }
        }
        for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle { layout = direction; levels.clear() }
            val adjustable = button(R.string.adaptive)
            adjustable.performTouchInput {
                click(Offset(left + 4, centerY))
                click(center)
                click(Offset(right - 4, centerY))
            }
            compose.waitForIdle()
            val expected = if (direction == LayoutDirection.Ltr) listOf(0, 50, 100) else listOf(100, 50, 0)
            assertEquals(expected, levels)
            assertTrue(writes.isEmpty())
        }
    }
}
