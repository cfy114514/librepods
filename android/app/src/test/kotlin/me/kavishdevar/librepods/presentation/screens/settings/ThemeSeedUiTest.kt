package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.saveSnapshot
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.screens.settings.appearance.ThemeSeed
import me.kavishdevar.librepods.presentation.screens.settings.appearance.ThemeSeedControls
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSeedUiTest : ComposeScreenTest() {
    private var color by mutableStateOf(Color.Red)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private val writes = mutableListOf<Color>()

    private fun show(system: DesignSystem = DesignSystem.Material) {
        render(system) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    ThemeSeedControls(color) { writes += it; color = it }
                    Spacer(Modifier.height(900.dp))
                }
            }
        }
    }

    private fun slider(label: Int) = compose.onNodeWithContentDescription(host.get().getString(label))
    private fun level(label: Int) = slider(label).fetchSemanticsNode()
        .config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun change(label: Int, next: Float) {
        slider(label).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
            assertTrue(it(next))
        }
        compose.waitForIdle()
    }

    @Test fun seedRoundTripPreservesRgbAtTheQuantizationBoundary() {
        val random = Random(613)
        repeat(4_096) {
            val argb = random.nextInt() or 0xff000000.toInt()
            assertEquals(argb, ThemeSeed.from(Color(argb)).color.toArgb())
        }
    }

    @Test fun hueSurvivesAnAchromaticStopAndTheKeyboardCanAdjustAChannel() {
        show()
        change(R.string.saturation, 0f)
        change(R.string.hue, 120f)
        change(R.string.saturation, 1f)
        assertEquals(Color.Green, color)
        val hue = slider(R.string.hue).assertHeightIsAtLeast(48.dp)
        hue.requestFocus()
        hue.performKeyInput { pressKey(Key.DirectionRight) }
        assertTrue(level(R.string.hue) > 120f)
        compose.runOnIdle { color = Color.Blue }
        assertEquals(240f, level(R.string.hue), .002f)
        snapshot("seed-external")
        row(R.string.reset).performClick()
        compose.onNodeWithText("#007AFF").assertIsDisplayed()
    }

    @Test fun draggingInBothReadingDirectionsUsesThePhysicalThumbPosition() {
        show(DesignSystem.Apple)
        for (layout in LayoutDirection.entries) {
            compose.runOnIdle {
                color = Color.hsl(90f, 1f, .5f)
                direction = layout
            }
            val node = slider(R.string.hue).performScrollTo()
            node.performTouchInput {
                val from = if (layout == LayoutDirection.Ltr) .25f else .75f
                swipe(Offset(width * from, centerY), Offset(width * (1 - from), centerY), 320)
            }
            val value = level(R.string.hue)
            assertTrue("Direction=$layout, hue=$value", value in 245f..310f)
            snapshot("seed-$layout")
        }
    }

    @Test fun scrollingThroughTheHueTrackNeverChangesTheSeed() {
        show()
        val node = slider(R.string.hue)
        val original = node.fetchSemanticsNode().positionInRoot.y
        node.performTouchInput { swipe(center, Offset(centerX, centerY - 240f), 300) }
        compose.waitForIdle()
        assertTrue(node.fetchSemanticsNode().positionInRoot.y < original)
        assertEquals(Color.Red, color)
        assertTrue(writes.isEmpty())
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-night-xhdpi", fontScale = 2f)
    fun manualEditValidatesPreviewsAndCommitsOnlyOnSave() {
        color = Color(0xff805af2)
        show()
        snapshot("seed-large")
        compose.onNodeWithText("#805AF2").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("#fg1234")
        row(R.string.stem_repeat_save).assertIsNotEnabled()
        assertTrue(writes.isEmpty())
        field.performTextReplacement("008844")
        compose.onNode(isDialog()).saveSnapshot("seed-dialog-large")
        row(R.string.cancel).performClick()
        assertTrue(writes.isEmpty())
        compose.onNodeWithText("#805AF2").performClick()
        field.performTextReplacement("#00bB44")
        field.performImeAction()
        compose.onNodeWithText("#00BB44").assertIsDisplayed()
        assertEquals(listOf(Color(0xff00bb44)), writes)
    }
}
