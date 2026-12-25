package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.AccessibilitySettings
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.ProximityCardSettings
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
class MaterialOverlayTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>
    private var connects = 0
    private var closes = 0

    private fun battery(part: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        Battery(part, level, status, BatterySource.AACP, 1L)

    private fun render(
        readings: Set<Battery>, model: AirPodsModel = AirPodsModel.AIRPODS_PRO_3,
        dark: Boolean = false, large: Boolean = false, connected: Boolean = false,
        compact: Boolean = false, controls: Boolean = false, showIsland: Boolean = true,
        card: ProximityCardSettings = ProximityCardSettings(useMaterialStyle = true)
    ) {
        val spec = AirPodsSpecs.getSpec(model)
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            val density = Density(LocalDensity.current.density, if (large) 1.5f else 1f)
            CompositionLocalProvider(LocalDensity provides density) {
                LibrePodsTheme(
                    design = Design(system = DesignSystem.Material), darkTheme = dark,
                    accessibilitySettings = AccessibilitySettings(increaseContrast = large, reduceTransparency = large)
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(vertical = 32.dp),
                        contentAlignment = Alignment.TopCenter) {
                        if (showIsland) IslandContent(
                            name = spec.displayName, model = model, type = IslandType.CONNECTED,
                            batteryLevel = readings.first().level, reversed = false, otherDeviceName = null,
                            islandSettings = IslandSettings(useMaterialStyle = true, showListeningModeControl = controls),
                            islandState = if (compact) IslandState.COMPACT else IslandState.EXPANDED,
                            showOffListeningMode = true, noiseControlModeValue = 1,
                            onNoiseControlModeChanged = {}, onAdaptiveStrengthChanged = {}
                        )
                        Box(Modifier.align(Alignment.BottomCenter).width(with(density) { card.width.toDp() })) {
                            ProximityCardContent(
                                name = spec.displayName, batteries = readings, settings = card,
                                iconName = spec.genericIconName, airPodsConnected = connected,
                                cardState = ProximityCardState.VISIBLE, onConnect = { connects++ }, onClosed = { closes++ }
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @After fun cleanup() {
        if (::activity.isInitialized) activity.pause().stop().destroy()
    }

    private fun snapshot(name: String) {
        val folder = System.getenv("LIBREPODS_SCREENSHOT_DIR") ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val target = File(folder, "overlay-$name-sdk${Build.VERSION.SDK_INT}.png")
            target.parentFile?.mkdirs()
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun chargingCaseAndDistinctEarbudLevelsKeepConnectAndDismissActions() {
        render(setOf(battery(BatteryComponent.LEFT, 71), battery(BatteryComponent.RIGHT, 56),
            battery(BatteryComponent.CASE, 24, BatteryStatus.CHARGING)))
        compose.onNode(hasContentDescription("56%", substring = true)).assertIsDisplayed()
        compose.onNode(hasContentDescription("24%", substring = true)).assertIsDisplayed()
        snapshot("material")
        compose.onNodeWithText(activity.get().getString(R.string.connect)).performClick()
        compose.onNodeWithContentDescription(activity.get().getString(R.string.hide_prox_card)).performClick()
        compose.runOnIdle {
            assertEquals(1, connects)
            assertEquals(1, closes)
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun singleEarbudPreservesRealZeroAndHidesDisconnectedPlaceholder() {
        render(setOf(battery(BatteryComponent.RIGHT, 0),
            battery(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED)),
            dark = true, large = true, connected = true)
        compose.onNode(hasContentDescription(activity.get().getString(R.string.right), substring = true)).assertIsDisplayed()
        compose.onNode(hasContentDescription(activity.get().getString(R.string.left), substring = true)).assertDoesNotExist()
        compose.onNodeWithText(activity.get().getString(R.string.connect)).assertDoesNotExist()
        snapshot("material-single-dark")
    }

    @Test fun compactAndHeadsetRespectDisabledActions() {
        render(setOf(battery(BatteryComponent.HEADSET, 84)), model = AirPodsModel.AIRPODS_MAX_USBC,
            compact = true, card = ProximityCardSettings(useMaterialStyle = true, showCloseButton = false, showConnectButton = false))
        compose.onNode(hasContentDescription(activity.get().getString(R.string.headphones), substring = true)).assertIsDisplayed()
        compose.onNodeWithText(activity.get().getString(R.string.connect)).assertDoesNotExist()
        compose.onNodeWithContentDescription(activity.get().getString(R.string.hide_prox_card)).assertDoesNotExist()
        snapshot("material-compact")
    }

    @Test fun largeTextLeavesRoomForListeningControlsAndThreeBatteryLevels() {
        render(setOf(battery(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING),
            battery(BatteryComponent.RIGHT, 95, BatteryStatus.CHARGING), battery(BatteryComponent.CASE, 9)),
            large = true, controls = true)
        compose.onNode(hasContentDescription("95%", substring = true)).assertIsDisplayed()
        compose.onNodeWithText(activity.get().getString(R.string.connect)).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(activity.get().getString(R.string.island_connected_text))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().didOverflowHeight)
        snapshot("material-controls-large")
    }

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w280dp-h660dp-xxhdpi")
    fun narrowCoverDisplayStacksReadingsWithLargeTextAndRtl() {
        render(setOf(battery(BatteryComponent.LEFT, 76),
            battery(BatteryComponent.RIGHT, 100, BatteryStatus.CHARGING), battery(BatteryComponent.CASE, 13)),
            large = true, card = ProximityCardSettings(width = 780f, useMaterialStyle = true))
        val right = compose.onNode(hasContentDescription("100%", substring = true)).assertIsDisplayed()
        val case = compose.onNode(hasContentDescription("13%", substring = true)).assertIsDisplayed()
        assertTrue(right.fetchSemanticsNode().boundsInRoot.bottom <= case.fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithText(activity.get().getString(R.string.connect)).assertIsDisplayed()
        val subtitle = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(activity.get().getString(R.string.not_connected))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(subtitle) }
        val layout = subtitle.single()
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        snapshot("material-cover-rtl")
    }

    @Test
    @Config(qualifiers = "w740dp-h280dp-land-xxhdpi")
    fun shortLandscapeScreenKeepsConnectAndDismissReachable() {
        render(setOf(battery(BatteryComponent.LEFT, 76),
            battery(BatteryComponent.RIGHT, 100, BatteryStatus.CHARGING), battery(BatteryComponent.CASE, 13)),
            large = true, showIsland = false, card = ProximityCardSettings(width = 780f, useMaterialStyle = true))
        compose.onNodeWithText(activity.get().getString(R.string.connect))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(activity.get().getString(R.string.hide_prox_card))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, connects)
            assertEquals(1, closes)
        }
    }
}
