package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h700dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppleCardTest : ComposeScreenTest() {
    private var connects = 0
    private var closes = 0
    private val left = Battery(BatteryComponent.LEFT, 100, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 100L)
    private val levels = setOf(left, left.copy(component = BatteryComponent.RIGHT, level = 71),
        left.copy(component = BatteryComponent.CASE, level = 80, status = BatteryStatus.OPTIMIZED_CHARGING))

    private fun card(
        settings: ProximityCardSettings = ProximityCardSettings(), scale: Float = 1f,
        model: AirPodsModel = AirPodsModel.AIRPODS_PRO_3, connected: Boolean = false, name: String? = null
    ) {
        val spec = AirPodsSpecs.getSpec(model)
        render(DesignSystem.Apple, scale) {
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), Alignment.BottomCenter) {
                Box(Modifier.size(with(density) { settings.width.toDp() }, with(density) { settings.height.toDp() })) {
                    ProximityCardContent(
                        name = name ?: spec.displayName, batteries = levels, settings = settings, spec = spec,
                        cardState = ProximityCardState.VISIBLE, onConnect = { connects++ }, onClosed = { closes++ },
                        airPodsConnected = connected
                    )
                }
            }
        }
    }

    private fun dismissButton() = compose.onNodeWithContentDescription(host.get().getString(R.string.hide_prox_card))
    private fun reading(percent: Int) = compose.onNode(hasContentDescription("$percent%", substring = true))

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h640dp-xhdpi")
    fun shortTitleCanFitAtDoubleScaleWithoutAOneLetterLine() {
        card(ProximityCardSettings(showConnectButton = false), scale = 2f, name = "Kopfhörer")
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Kopfhörer")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val title = layouts.single()
        assertEquals(1, title.lineCount)
        assertFalse(title.isLineEllipsized(0))
        assertFalse(title.hasVisualOverflow)
        dismissButton().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test fun defaultCardKeepsEveryCellVisibleWithAFullSizeDismissButton() {
        card()
        snapshot("apple-card")
        for (level in listOf(100, 71, 80)) reading(level).assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        row(R.string.connect).assertIsDisplayed().performClick()
        dismissButton().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle {
            assertEquals(1, connects)
            assertEquals(1, closes)
        }
    }

    @Test
    @Config(qualifiers = "de-rDE-w720dp-h280dp-land-xxhdpi")
    fun shortLandscapeWindowMakesAllActionsAndReadingsReachableWithDoubleFonts() {
        card(ProximityCardSettings(width = 780f, height = 600f), scale = 2f)
        snapshot("apple-card-small")
        for (level in listOf(100, 71, 80)) reading(level).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        row(R.string.connect).performScrollTo().assertIsDisplayed().performClick()
        snapshot("apple-card-scrolled")
        dismissButton().performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, connects)
            assertEquals(1, closes)
        }
    }

    @Test fun connectedMaxIgnoresAnOldCaseAndDoesNotStartTheEarbudVideo() {
        card(ProximityCardSettings(height = 1200f, useVideo = true), model = AirPodsModel.AIRPODS_MAX_2, connected = true)
        row(R.string.connect).assertDoesNotExist()
        reading(80).assertDoesNotExist()
        row(R.string.battery_not_available).assertIsDisplayed()
        dismissButton().assertIsDisplayed()
        snapshot("apple-card-headset")
    }
}
