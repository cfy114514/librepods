package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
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
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w320dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StyledSliderDirectionTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>
    private val direction = mutableStateOf(LayoutDirection.Ltr)
    private val value = mutableStateOf(25f)
    private val enabled = mutableStateOf(true)
    private val slider get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    private fun render(system: DesignSystem, labelled: Boolean = false) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            LibrePodsTheme(design = Design(system = system)) {
                CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                    StyledSlider(label = "Tone", independent = true, value = value.value, onValueChange = { value.value = it },
                        startLabel = if (labelled) "Very\nquiet\nsurroundings" else null,
                        endLabel = if (labelled) "Loud" else null,
                        enabled = enabled.value, valueRange = 0f..100f, snapPoints = listOf(50f))
                }
            }
        }
        compose.waitForIdle()
    }

    @After fun cleanup() {
        if (::activity.isInitialized) activity.pause().stop().destroy()
    }

    @Test fun appleThumbAndDragFollowTheReadingDirection() = dragBothWays(DesignSystem.Apple)
    @Test fun materialSliderKeepsItsNativeDirectionHandling() = dragBothWays(DesignSystem.Material)

    private fun dragBothWays(system: DesignSystem) {
        render(system)
        slider.assertContentDescriptionEquals("Tone")
        for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle {
                value.value = 25f
                direction.value = layout
            }
            slider.performTouchInput {
                val start = if (layout == LayoutDirection.Ltr) 0.25f else 0.75f
                swipe(Offset(width * start, centerY), Offset(width * (1f - start), centerY), 320)
            }
            compose.runOnIdle { assertTrue("$system $layout value ${value.value}", value.value in 60f..90f) }
        }
    }

    @Test fun wrappedEndpointLabelsKeepAppleDragsAtTheVisibleTrack() {
        render(DesignSystem.Apple, labelled = true)
        for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle {
                value.value = 25f
                direction.value = layout
            }
            // The track is near the bottom, beneath three lines of text.
            slider.performTouchInput {
                val y = bottom - 24.dp.toPx()
                val start = if (layout == LayoutDirection.Ltr) 0.25f else 0.75f
                swipe(Offset(width * start, y), Offset(width * (1f - start), y), 320)
            }
            compose.runOnIdle { assertTrue("$layout value ${value.value}", value.value in 60f..90f) }
        }
    }

    @Test fun appleSliderSupportsAccessibleProgressAndRespectsDisabledState() {
        render(DesignSystem.Apple)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(49.99f)) }
        compose.runOnIdle {
            assertEquals(50f, value.value, 0f)
            enabled.value = false
        }
        slider.assertIsNotEnabled().performTouchInput {
            swipe(center, Offset(right, centerY), 200)
        }
        compose.runOnIdle { assertEquals(50f, value.value, 0f) }
    }
}
