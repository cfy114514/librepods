package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "vi-w320dp-h747dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandSizingTest : ComposeScreenTest() {
    private var material by mutableStateOf(false)
    private var font by mutableFloatStateOf(1f)
    private val card get() = compose.onNodeWithTag("island")

    private fun display(name: String) = renderRaw {
        val density = Density(LocalDensity.current.density, font)
        val view = host.get().overlayViewport()
        val settings = IslandSettings.adaptive().copy(useMaterialStyle = material)
        val fitted = view.island(settings, true, density.islandMinimum(settings))
        CompositionLocalProvider(LocalDensity provides density) {
            LibrePodsTheme(design = Design(system = if (material) DesignSystem.Material else DesignSystem.Apple)) {
                Box(Modifier.testTag("island")) {
                    IslandContent(
                        name = name, model = AirPodsModel.AIRPODS_PRO_2_USBC, type = IslandType.CONNECTED,
                        batteryLevel = 100, reversed = false, otherDeviceName = null,
                        islandSettings = fitted, islandState = IslandState.EXPANDED,
                        sample = true, showOffListeningMode = false, noiseControlModeValue = 2,
                        onNoiseControlModeChanged = {}, onAdaptiveStrengthChanged = {}
                    )
                }
            }
        }
    }

    private fun line(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    @Test fun coverScreenShowsTheBatteryAndModelInOneRowInBothStyles() {
        val name = "AirPods Pro 2"
        display(name)
        val connected = host.get().getString(R.string.island_connected_text)
        for (style in listOf(false, true)) {
            compose.runOnIdle { material = style }
            card.saveSnapshot("island-cover-" + if (style) "material" else "apple")
            assertFalse(line(name).isLineEllipsized(0))
            assertFalse(line(connected).isLineEllipsized(0))
            compose.onNodeWithContentDescription("100%").assertIsDisplayed()
            val frame = card.fetchSemanticsNode().boundsInRoot
            assertTrue(frame.width <= 296 * 3 + 1 && frame.height <= 90 * 3)
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w280dp-h680dp-hdpi")
    fun largerTextGrowsTheWindowAndKeepsTheChargeAndStatusReadable() {
        val name = "AirPods Pro"
        display(name)
        val connected = host.get().getString(R.string.island_connected_text)
        val normal = card.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { font = 2f }
        for (style in listOf(false, true)) {
            compose.runOnIdle { material = style }
            card.saveSnapshot("island-large-" + if (style) "material" else "apple")
            val frame = card.fetchSemanticsNode().boundsInRoot
            assertTrue(frame.height > normal.height && frame.width <= normal.width + 1)
            assertFalse(line(connected).isLineEllipsized(0))
            assertTrue("Keep the model recognizable", line(name).getLineEnd(0, visibleEnd = true) >= "AirPods".length)
            compose.onNodeWithContentDescription("100%").assertIsDisplayed()
        }
    }
}
