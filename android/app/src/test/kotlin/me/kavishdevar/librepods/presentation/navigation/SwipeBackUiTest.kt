package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w1100dp-h760dp-mdpi")
class SwipeBackUiTest : ComposeScreenTest() {
    private val stack = NavBackStack<Screen>(Screen.DeviceList, Screen.AppSettings, Screen.BLESettings)
    private val paneWidth = mutableStateOf(450.dp)
    private var requestBack: (() -> Unit)? = null
    private val active = mutableSetOf<Screen>()

    private fun show(swipeEnabled: Boolean = true) {
        renderRaw {
            Box(Modifier.width(paneWidth.value).fillMaxHeight().testTag("pane")) {
                ScreenNavDisplay(stack, swipeEnabled) { screen, back -> Page(screen, back) }
            }
        }
    }

    @Composable
    private fun Page(screen: Screen, navigateBack: (() -> Unit)?) {
        if (LocalIsCurrentEntry.current) requestBack = navigateBack
        DisposableEffect(screen) {
            active.add(screen)
            onDispose { active.remove(screen) }
        }
        var count by rememberSaveable { mutableIntStateOf(0) }
        Box(Modifier.fillMaxSize()) {
            BasicText(if (count == 0) screen.toString() else "$screen $count", Modifier.clickable { count++ })
        }
    }

    private fun swipe(distance: Float) {
        compose.onNodeWithTag("pane").performTouchInput {
            swipe(Offset(25f, centerY), Offset(25f + distance, centerY), durationMillis = 800)
        }
        compose.waitForIdle()
    }

    @Test fun slowSwipeUsesVisiblePaneInsteadOfTheFullWindow() {
        show()
        swipe(100f)
        assertEquals(Screen.BLESettings, stack.last())
        swipe(235f)
        assertEquals(listOf(Screen.DeviceList, Screen.AppSettings), stack.toList())
        compose.onNodeWithText("AppSettings").assertIsDisplayed()
    }

    @Test fun resizingRecalculatesTheThresholdWithoutChangingTheOpenPage() {
        show()
        compose.runOnIdle { paneWidth.value = 900.dp }
        swipe(235f)
        assertEquals(Screen.BLESettings, stack.last())
        compose.runOnIdle { paneWidth.value = 420.dp }
        swipe(235f)
        assertEquals(Screen.AppSettings, stack.last())
    }

    @Test fun disabledGestureStillAcceptsToolbarBack() {
        show(swipeEnabled = false)
        swipe(409f)
        assertEquals(Screen.BLESettings, stack.last())
        compose.runOnIdle { requireNotNull(requestBack).invoke() }
        compose.waitForIdle()
        assertEquals(Screen.AppSettings, stack.last())
    }

    @Test fun rapidToolbarRequestsDismissOnlyTheScreenThatReceivedTheTap() {
        show()
        val callback = requireNotNull(requestBack)
        compose.runOnIdle { repeat(4) { callback() } }
        compose.waitForIdle()
        assertEquals(Screen.AppSettings, stack.last())
        compose.runOnIdle { callback() }
        compose.waitForIdle()
        assertEquals(Screen.AppSettings, stack.last())
    }

    @Test fun staleDismissNeverPopsAReplacementDestination() {
        show()
        val callback = requireNotNull(requestBack)
        compose.runOnIdle {
            stack.removeAt(stack.lastIndex)
            stack.add(Screen.Troubleshooting)
            callback()
        }
        compose.waitForIdle()
        assertEquals(Screen.Troubleshooting, stack.last())
    }

    @Test fun idlePaneDoesNotKeepASecondScreenSubscribedOrAccessible() {
        show()
        assertEquals(setOf(Screen.BLESettings), active.toSet())
        compose.onNodeWithText("AppSettings").assertDoesNotExist()
        compose.runOnIdle { requireNotNull(requestBack).invoke() }
        compose.waitForIdle()
        assertEquals(setOf(Screen.AppSettings), active.toSet())
    }

    @Test fun backPreviewCancellationThenSystemBackLeavesTheCorrectParent() {
        show()
        val dispatcher = host.get().onBackPressedDispatcher
        compose.runOnIdle {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 20f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(280f, 20f, .72f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.waitForIdle()
        assertEquals(Screen.BLESettings, stack.last())
        assertEquals(setOf(Screen.BLESettings), active.toSet())
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(listOf(Screen.DeviceList, Screen.AppSettings), stack.toList())
    }

    @Test fun saveablePageStateSurvivesBothCancelledAndCommittedPop() {
        show()
        compose.onNodeWithText("BLESettings").performClick()
        compose.runOnIdle { stack.add(Screen.Troubleshooting) }
        compose.waitForIdle()
        compose.onNodeWithText("Troubleshooting").assertIsDisplayed()
        swipe(90f)
        compose.onNodeWithText("Troubleshooting").assertIsDisplayed()
        swipe(290f)
        compose.onNodeWithText("BLESettings 1").assertIsDisplayed()
    }

    @Test fun disconnectDuringPredictiveBackKeepsTheToolStateAndChangesThePreviewParent() {
        val address = MacAddress("02:00:00:00:00:01")
        val tool = Screen.LiveListen(address)
        stack[1] = Screen.AppleScreen(address)
        stack[2] = tool
        show()
        compose.onNodeWithText(tool.toString()).performClick()
        val dispatcher = host.get().onBackPressedDispatcher
        compose.runOnIdle {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 20f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(280f, 20f, .72f, BackEventCompat.EDGE_LEFT))
        }
        compose.runOnIdle { stack.leaveDevice(address) }
        compose.waitForIdle()
        assertEquals(setOf(Screen.DeviceList, tool), active.toSet())
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.onNodeWithText("$tool 1").assertIsDisplayed()
        assertEquals(setOf(tool), active.toSet())
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.onNodeWithText("DeviceList").assertIsDisplayed()
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun replacementDuringBackAnimationDoesNotLoseItsBackAction() {
        show()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { requireNotNull(requestBack).invoke() }
        compose.mainClock.advanceTimeBy(64L)
        compose.runOnUiThread { stack[stack.lastIndex] = Screen.OpenSourceLicenses }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("OpenSourceLicenses").assertIsDisplayed()
        compose.runOnIdle { requireNotNull(requestBack).invoke() }
        compose.waitForIdle()
        assertEquals(Screen.AppSettings, stack.last())
    }

    @Test fun draggingRightToLeftCannotLeaveTheParentExposed() {
        show()
        compose.onNodeWithTag("pane").performTouchInput {
            swipe(Offset(418f, centerY), Offset(28f, centerY), durationMillis = 90)
        }
        compose.waitForIdle()
        assertEquals(Screen.BLESettings, stack.last())
        assertEquals(setOf(Screen.BLESettings), active.toSet())
    }

    @Test fun returningToTheRootAfterSiblingReplacementAlwaysDisplaysTheList() {
        show()
        repeat(5) {
            compose.runOnIdle {
                stack.selectSection(stack.last(), Screen.DeviceList, null, emptyMap())
            }
            compose.onNodeWithText("DeviceList").assertIsDisplayed()
            compose.runOnIdle { stack.add(Screen.AppSettings) }
            compose.onNodeWithText("AppSettings").assertIsDisplayed()
            compose.runOnIdle { stack.add(Screen.Troubleshooting) }
            compose.onNodeWithText("Troubleshooting").assertIsDisplayed()
            compose.runOnIdle { stack.selectSection(stack.last(), Screen.AppSettings, null, emptyMap()) }
            compose.onNodeWithText("AppSettings").assertIsDisplayed()
            compose.runOnIdle { requireNotNull(requestBack).invoke() }
            compose.onNodeWithText("DeviceList").assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w1100dp-h760dp-mdpi")
    fun rtlBackSwipesTowardTheLeftInsideTheSamePane() {
        show()
        compose.onNodeWithTag("pane").performTouchInput {
            swipe(Offset(410f, centerY), Offset(130f, centerY), durationMillis = 800)
        }
        compose.waitForIdle()
        assertEquals(Screen.AppSettings, stack.last())
    }
}
