package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaterialHapticsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>
    private val feedback = mutableListOf<HapticFeedbackType>()
    private val recorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            feedback += hapticFeedbackType
        }
    }

    private fun render(content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            LibrePodsTheme(design = Design(system = DesignSystem.Material)) {
                CompositionLocalProvider(LocalHapticFeedback provides recorder, content = content)
            }
        }
        compose.waitForIdle()
    }

    @After fun cleanup() {
        if (::activity.isInitialized) activity.pause().stop().destroy()
    }

    @Test fun buttonAndListActionsGiveOneClickAndIgnoreCancelledOrDisabledTouches() {
        val actions = mutableListOf<String>()
        render {
            Column {
                StyledButton(onClick = { actions += "save" }) { Text("Save") }
                StyledIconButton(onClick = { actions += "add" }) { Text("+") }
                StyledListItem(contentText = "Details", onClick = { actions += "details" })
                StyledButton(enabled = false, onClick = { fail() }) { Text("Disabled") }
            }
        }
        compose.onNodeWithText("Disabled").assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("Save").performTouchInput { down(center); cancel() }
        compose.runOnIdle { assertTrue(feedback.isEmpty()) }
        for (label in listOf("Save", "+", "Details")) compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            assertEquals(listOf("save", "add", "details"), actions)
            assertEquals(List(3) { HapticFeedbackType.ContextClick }, feedback)
        }
    }

    @Test fun togglingByRowAndBySwitchGivesOneFeedbackEachAndExternalUpdatesAreSilent() {
        val checked = mutableStateOf(false)
        render { StyledToggle(label = "Sound", checked = checked.value, onCheckedChange = { checked.value = it }) }
        val row = compose.onNodeWithText("Sound")
        row.performClick()
        row.performTouchInput { click(Offset(right - 40.dp.toPx(), centerY)) }
        compose.runOnIdle {
            assertFalse(checked.value)
            checked.value = true
        }
        compose.runOnIdle {
            assertEquals(listOf(HapticFeedbackType.ToggleOn, HapticFeedbackType.ToggleOff), feedback)
        }
    }

    @Test fun sliderUsesTheLatestExternalValueAndOnlyTicksForUserCrossings() {
        val value = mutableStateOf(75f)
        render {
            StyledSlider(value = value.value, onValueChange = { value.value = it },
                valueRange = 0f..100f, snapPoints = listOf(50f))
        }
        compose.runOnIdle { value.value = 20f }
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
        compose.runOnIdle { assertTrue(feedback.isEmpty()) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        compose.runOnIdle { assertEquals(listOf(HapticFeedbackType.SegmentTick), feedback) }
    }
}

class SliderTicksTest {
    @Test fun fastCrossingsAndJitterDoNotCauseABurst() {
        val ticks = SliderTicks(listOf(20f, 50f, 80f), 10f)
        assertTrue(ticks.move(90f, 0))
        assertFalse(ticks.move(79f, 10))
        assertFalse(ticks.move(81f, 20))
        assertTrue(ticks.move(80f, 200))
        assertFalse(ticks.move(80f, 400))
        assertFalse(ticks.move(75f, 600))
        assertTrue(ticks.move(45f, 800))
    }
}
