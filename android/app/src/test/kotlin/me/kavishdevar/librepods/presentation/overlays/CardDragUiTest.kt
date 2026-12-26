package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h700dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardDragUiTest : ComposeScreenTest() {
    private var closes = 0
    private var connects = 0
    private var name by mutableStateOf("Alpha")
    private var state by mutableStateOf(ProximityCardState.VISIBLE)

    private fun card(material: Boolean = false, short: Boolean = false, close: Boolean = true) {
        val height = if (short) 160.dp else 408.dp
        render(if (material) DesignSystem.Material else DesignSystem.Apple, if (short) 2f else 1f) {
            val settings = with(LocalDensity.current) {
                ProximityCardSettings(width = 338.dp.toPx(), height = height.toPx(),
                    useMaterialStyle = material, showCloseButton = close)
            }
            Box(Modifier.size(338.dp, height)) {
                ProximityCardContent(name, emptySet(), settings, state, { connects++ }, { closes++ },
                    AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3))
            }
        }
    }

    private fun title() = compose.onNodeWithText(name)
    private fun dismiss() = compose.onNodeWithContentDescription(host.get().getString(R.string.hide_prox_card))
    private fun drag(dp: Int, duration: Long = 600L) {
        title().performTouchInput { swipe(center, center + Offset(0f, dp.dp.toPx()), duration) }
        compose.waitForIdle()
    }

    @Test fun lightPullReturnsToRestEvenOnDenseDisplays() {
        card()
        val start = title().fetchSemanticsNode().boundsInRoot
        drag(58)
        assertEquals(0, closes)
        assertEquals(start, title().fetchSemanticsNode().boundsInRoot)
        row(R.string.connect).performClick()
        assertEquals(1, connects)
    }

    @Test
    @Config(qualifiers = "w390dp-h700dp-mdpi")
    fun deliberatePullOnMdpiDismissesExactlyOnce() {
        card(material = true)
        drag(116)
        assertEquals(1, closes)
    }

    @Test fun cancellationAfterALongPullReturnsToRest() {
        card()
        val start = title().fetchSemanticsNode().boundsInRoot
        title().performTouchInput {
            down(center)
            repeat(40) { moveBy(Offset(0f, 4.dp.toPx())) }
            cancel()
        }
        compose.waitForIdle()
        assertEquals(0, closes)
        assertEquals(start, title().fetchSemanticsNode().boundsInRoot)
    }

    @Test fun flingToTheTopOfEnlargedContentDoesNotDismissUntilTheNextPull() {
        card(short = true, close = false)
        row(R.string.connect).performScrollTo().assertIsDisplayed().performTouchInput {
            swipe(center, center + Offset(0f, 240.dp.toPx()), 260L)
        }
        title().assertIsDisplayed()
        assertEquals(0, closes)
        drag(95)
        assertEquals(1, closes)
    }

    @Test fun materialPullAtTheTopStillWorksWithLargeScrollableText() {
        card(material = true, short = true, close = false)
        drag(100)
        assertEquals(1, closes)
        assertEquals(0, connects)
    }

    @Test fun replacementWhileDismissingNeverClosesTheNextPair() {
        card()
        compose.mainClock.autoAdvance = false
        dismiss().performClick()
        advanceUiBy(48)
        compose.runOnIdle { name = "Beta" }
        advanceUiBy(600)
        assertEquals(0, closes)
        title().assertIsDisplayed()
        dismiss().performClick()
        advanceUiBy(480)
        assertEquals(1, closes)
    }

    @Test fun closeWhileButtonExitIsRunningHasOnlyOneCompletion() {
        card()
        compose.mainClock.autoAdvance = false
        dismiss().performClick()
        advanceUiBy(48)
        compose.runOnIdle { state = ProximityCardState.CLOSED }
        advanceUiBy(600)
        assertEquals(1, closes)
    }
    @Test fun dismissAccessibilityActionIsAvailableEvenWithoutTheButton() {
        card(material = true, close = false)
        dismiss().assertDoesNotExist()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        compose.runOnIdle { assertEquals(1, closes) }
    }

    @Test fun shortDownwardFlingClosesButHorizontalAndUpwardDragsDoNot() {
        card()
        title().performTouchInput {
            swipe(center, center + Offset(140.dp.toPx(), 12.dp.toPx()), 90)
            swipe(center, center - Offset(0f, 120.dp.toPx()), 120)
        }
        compose.waitForIdle()
        assertEquals(0, closes)
        drag(88, 48)
        assertEquals(1, closes)
    }

    @Test fun anotherFingerCancelsThePullWithoutClickingConnect() {
        card()
        title().performTouchInput {
            down(center)
            moveBy(Offset(0f, 146.dp.toPx()), 250)
            down(1, center)
            up(0)
            up(1)
        }
        compose.waitForIdle()
        assertEquals(0, closes)
        assertEquals(0, connects)
        drag(136)
        assertEquals(1, closes)
    }
}
