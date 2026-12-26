package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppleButtonTest : ComposeScreenTest() {
    private val feedback = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            feedback.add(hapticFeedbackType)
        }
    }
    private var enabled by mutableStateOf(true)
    private var target by mutableStateOf("first")
    private val clicks = mutableListOf<String>()
    private val apply get() = compose.onNodeWithText("Apply")

    private fun show(scroll: Boolean = false) {
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                    val owner = target
                    StyledButton(
                        modifier = Modifier.fillMaxWidth(), enabled = enabled, onClick = { clicks.add(owner) }
                    ) { Text("Apply") }
                    if (scroll) repeat(40) { Text("Option $it") }
                }
            }
        }
    }

    @Test fun aTouchAndAnAccessibilityClickEachGiveOneHapticAndUseTheCurrentHandler() {
        show()
        apply.performTouchInput { click() }
        compose.runOnIdle { target = "second" }
        apply.performClick()
        assertEquals(listOf("first", "second"), clicks)
        assertEquals(List(2) { HapticFeedbackType.ContextClick }, feedback)
    }

    @Test fun cancellingAHeldDragOrDisablingAnActionDoesNotFireOrVibrate() {
        show()
        apply.performTouchInput {
            down(center)
            repeat(40) { moveBy(Offset(if (it % 2 == 0) 30f else -30f, 0f)) }
            cancel()
        }
        compose.runOnIdle { enabled = false }
        apply.assertIsNotEnabled().performTouchInput { click() }
        compose.waitForIdle()
        assertTrue(clicks.isEmpty())
        assertTrue("Unexpected feedback count: " + feedback.size, feedback.isEmpty())
    }

    @Test fun scrollingOverAButtonIsNotAnAction() {
        show(scroll = true)
        apply.performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(clicks.isEmpty())
        assertTrue(feedback.isEmpty())
    }

    @Test fun holdingAndCancellingReturnsTheLabelToItsOriginalPosition() {
        show()
        val label = compose.onNodeWithText("Apply", useUnmergedTree = true)
        val before = label.fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        apply.performTouchInput { down(center) }
        advanceUiBy(320)
        apply.performTouchInput { moveBy(Offset(112f, 0f)) }
        advanceUiBy(80)
        val active = label.fetchSemanticsNode().boundsInRoot
        assertTrue("pressed $active original $before", active.width > before.width)
        assertTrue(active.width < before.width * 1.18f)
        assertTrue(active.center.x > before.center.x)
        apply.performTouchInput { cancel() }
        advanceUiBy(800)
        compose.mainClock.autoAdvance = true
        val after = label.fetchSemanticsNode().boundsInRoot
        assertEquals(before.center.x, after.center.x, 0.1f)
        assertEquals(before.width, after.width, 0.1f)
        assertTrue(clicks.isEmpty())
        assertTrue(feedback.isEmpty())
    }

    @Test fun disablingBeforeReleaseCancelsThePendingTouch() {
        show()
        apply.performTouchInput { down(center) }
        compose.runOnIdle { enabled = false }
        apply.assertIsNotEnabled().performTouchInput { up() }
        compose.runOnIdle { enabled = true }
        apply.performClick()
        assertEquals(listOf("first"), clicks)
        assertEquals(listOf(HapticFeedbackType.ContextClick), feedback)
    }
}
