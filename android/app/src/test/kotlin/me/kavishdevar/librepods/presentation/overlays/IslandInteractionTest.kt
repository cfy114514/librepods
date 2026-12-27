package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ComposeView
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.data.app.AccessibilitySettings
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandInteractionTest : ComposeScreenTest() {
    private var settings by mutableStateOf(IslandSettings(expandedWidth = 960f, expandedHeight = 400f,
        compactWidth = 800f, compactHeight = 160f, keepCompactVisible = true))
    private var opaque by mutableStateOf(false)
    private var opened = 0
    private val changes = mutableListOf<IslandState>()
    private val modeChanges = mutableListOf<Int>()
    private val title get() = compose.onNodeWithText("Studio")

    private fun show(
        state: IslandState = IslandState.EXPANDED,
        name: String = "Studio",
        scale: Float = 1f,
        design: Design = Design()
    ) {
        renderRaw(scale) {
            LibrePodsTheme(design = design, accessibilitySettings = AccessibilitySettings(reduceTransparency = opaque)) {
                Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                    IslandContent(
                        name = name, model = AirPodsModel.AIRPODS_PRO_3, type = IslandType.CONNECTED,
                        batteryLevel = 82, reversed = false, otherDeviceName = null,
                        islandSettings = settings, islandState = state,
                        openApp = { opened++ }, changeState = { next -> changes.add(next) },
                        showOffListeningMode = false, noiseControlModeValue = 2,
                        onNoiseControlModeChanged = { modeChanges.add(it) },
                        onAdaptiveStrengthChanged = { error("Unexpected adaptive edit") }
                    )
                }
            }
        }
    }

    @Test fun expandedControlsLeaveVerticalSwipesToTheIsland() {
        settings = settings.copy(showListeningModeControl = true)
        show(design = Design(system = DesignSystem.Apple))
        val from = compose.onNodeWithContentDescription(host.get().getString(R.string.noise_cancellation))
        val to = compose.onNodeWithContentDescription(host.get().getString(R.string.transparency))
        val delta = to.fetchSemanticsNode().boundsInRoot.center - from.fetchSemanticsNode().boundsInRoot.center
        from.performTouchInput { swipe(center, center + delta, 360) }
        compose.waitForIdle()
        assertEquals(listOf(3), modeChanges)
        assertTrue(changes.isEmpty())
        from.performTouchInput { swipe(center, center - Offset(0f, 200f), 300) }
        compose.waitForIdle()
        assertEquals(listOf(IslandState.COMPACT), changes)
        assertEquals(listOf(3), modeChanges)
        assertEquals(0, opened)
    }

    @Test @Config(qualifiers = "w390dp-h800dp-xxxhdpi")
    fun compactRingRemainsLegibleAtFourPixelsPerDp() {
        settings = OverlayViewport(1560, 3200, 4f).island(IslandSettings(), false)
        show(IslandState.COMPACT)
        val image = compose.onRoot().captureToImage().toPixelMap()
        val center = image.height / 2
        val rows = (center - 100..center + 100).count { y ->
            (image.width / 2..image.width / 2 + 170).any { x ->
                val color = image[x, y]
                color.green > color.red + 0.3f && color.green > color.blue + 0.3f
            }
        }
        assertTrue("green ring height was $rows px", rows >= 14 * 4)
        snapshot("island-compact-xxxhdpi")
    }

    @Test fun labelsCenterInsideTheAvailableRowWhenThereIsNoDisplayCutout() {
        settings = IslandSettings()
        show()
        val top = compose.onNodeWithText("Connected", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val bottom = compose.onNodeWithText("Studio", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        val middle = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.y
        assertEquals(middle, (top + bottom) / 2f, 4f)
    }

    @Test fun commonModelNameFitsTheDefaultLegacyWindow() {
        settings = IslandSettings()
        show(name = "AirPods Pro")
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("AirPods Pro").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().isLineEllipsized(0))
        snapshot("island-common-title")
    }

    @Test fun oneSwipeYieldsOneStateChangeAfterRelease() {
        show()
        title.performTouchInput {
            down(center)
            repeat(72) { moveBy(Offset(0f, -3f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(IslandState.COMPACT), changes)
        assertEquals(0, opened)
    }

    @Test fun cancellingAnUpwardSwipeLeavesTheIslandOpen() {
        show()
        title.performTouchInput {
            down(center)
            repeat(40) { moveBy(Offset(0f, -4f)) }
            cancel()
        }
        compose.waitForIdle()
        assertTrue(changes.isEmpty())
        assertEquals(0, opened)
    }

    @Test fun aTapSeesTheUpdatedPreferenceWithoutReopeningTheIsland() {
        show()
        compose.runOnIdle { settings = settings.copy(expandedOpenAppOnTap = true) }
        title.performTouchInput {
            down(center)
            up()
        }
        compose.waitForIdle()
        assertEquals(1, opened)
        assertTrue(changes.isEmpty())
    }

    @Test fun compactRingAnnouncesTheDeviceAndBatteryWithBothTalkBackActions() {
        show(IslandState.COMPACT)
        val control = compose.onNode(hasContentDescription("Studio", substring = true) and
            hasContentDescription("82%", substring = true))
        control.performClick()
        control.performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(1, opened)
        assertEquals(listOf(IslandState.EXPANDED), changes)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        assertEquals(IslandState.CLOSE, changes.last())
    }

    @Test fun compactOpacityIsHonoredAndCanBeOverriddenByAccessibility() {
        settings = settings.copy(compactBackgroundAlpha = 0.55f)
        show(IslandState.COMPACT)
        fun sample(): Float {
            val image = compose.onRoot().captureToImage().toPixelMap()
            return image[image.width / 2, image.height / 2].red
        }
        assertEquals(0.45f, sample(), 0.04f)
        compose.runOnIdle { opaque = true }
        assertEquals(0f, sample(), 0.04f)
    }

    private fun attached(keepOpen: Boolean): IslandWindow {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        val window = IslandWindow(ApplicationProvider.getApplicationContext(),
            AppSettingsEntity(islandSettings = settings.copy(keepCompactVisible = false)))
        window.show(name = "Studio", session = 41L, keepOpen = keepOpen)
        advanceUiBy(900)
        assertTrue(window.isVisible)
        return window
    }

    private fun pass(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    @Test fun changingSizingUpdatesAnAlreadyVisibleWindowWithoutReplacingIt() {
        settings = IslandSettings(expandedWidth = 729f, expandedHeight = 310f)
        val window = attached(keepOpen = true)
        try {
            fun attachedView() = WindowInspector.getGlobalWindowViews().filterIsInstance<ComposeView>().single()
            val view = attachedView()
            val context = view.context
            val viewport = context.overlayViewport()
            val automatic = settings.copy(autoSizeExpanded = true)
            val expected = viewport.island(automatic, true)
            assertEquals(729, (view.layoutParams as WindowManager.LayoutParams).width)
            window.updateSettings(AppSettingsEntity(islandSettings = automatic))
            advanceUiBy(900)
            assertTrue(view === attachedView())
            assertEquals(expected.expandedWidth.toInt(), (view.layoutParams as WindowManager.LayoutParams).width)
            window.updateSettings(AppSettingsEntity(islandSettings = settings))
            advanceUiBy(900)
            assertEquals(729, (attachedView().layoutParams as WindowManager.LayoutParams).width)
        } finally {
            window.close()
            advanceUiBy(420)
        }
    }

    @Test fun heldFingerSuspendsTheRealTimeoutUntilRelease() {
        val window = attached(keepOpen = false)
        title.performTouchInput { down(center) }
        advanceUiBy(48)
        pass(5_000)
        assertEquals(IslandState.EXPANDED, window.islandState)
        title.performTouchInput { cancel() }
        advanceUiBy(48)
        pass(4_000)
        assertEquals(IslandState.EXPANDED, window.islandState)
        pass(750)
        assertEquals(IslandState.CLOSE, window.islandState)
        advanceUiBy(420)
        assertFalse(window.isVisible)
    }

    @Test fun previewDoesNotBecomeTimedAfterDraggingOnIt() {
        val window = attached(keepOpen = true)
        title.performTouchInput {
            down(center)
            repeat(60) { moveBy(Offset(if (it % 2 == 0) 1f else -1f, 0f)) }
            cancel()
        }
        advanceUiBy(48)
        pass(5_000)
        assertEquals(IslandState.EXPANDED, window.islandState)
        window.close()
        advanceUiBy(420)
        assertFalse(window.isVisible)
    }
    @Test fun reopenedPairSurvivesThePreviousExitAndItsTimeout() {
        val window = attached(keepOpen = false)
        pass(2_600)
        window.close()
        advanceUiBy(80)
        window.show(name = "Second", session = 42L, keepOpen = true)
        advanceUiBy(640)
        pass(6_000)
        assertEquals(IslandState.EXPANDED, window.islandState)
        assertTrue(window.isVisible)
        window.close()
        advanceUiBy(420)
        assertFalse(window.isVisible)
    }

    @Test fun timeoutCollapsesAPinnedCompactIslandUntilTheUserSwipesItAway() {
        val window = attached(keepOpen = false)
        window.updateSettings(AppSettingsEntity(islandSettings = settings))
        pass(5_000)
        assertEquals(IslandState.COMPACT, window.islandState)
        advanceUiBy(900)
        val control = compose.onNode(hasContentDescription("Studio", substring = true))
        control.performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(0f, -8f)) }
            up()
        }
        advanceUiBy(420)
        assertFalse(window.isVisible)
    }
}
