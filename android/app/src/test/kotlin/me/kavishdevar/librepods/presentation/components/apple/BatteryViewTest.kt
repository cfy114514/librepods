package me.kavishdevar.librepods.presentation.components.apple

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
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
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h480dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryViewTest : ComposeScreenTest() {
    private val left = Battery(BatteryComponent.LEFT, 100, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 7)
    private val right = left.copy(component = BatteryComponent.RIGHT, level = 93)
    private val case = left.copy(component = BatteryComponent.CASE, level = 80, status = BatteryStatus.OPTIMIZED_CHARGING)
    private val headset = left.copy(component = BatteryComponent.HEADSET, level = 0)
    private val reports = mutableStateOf(emptySet<Battery>())

    private fun show(
        model: AirPodsModel, initial: Set<Battery>, width: Int = 288, scale: Float = 2f,
        design: DesignSystem = DesignSystem.Apple
    ) {
        reports.value = initial
        val spec = AirPodsSpecs.getSpec(model)
        render(design, scale) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), Alignment.Center) {
                Box(Modifier.width(width.dp)) {
                    BatteryView(reports.value, spec)
                }
            }
        }
    }

    private fun description(label: Int, vararg values: Any) = compose.onNodeWithContentDescription(
        (listOf(host.get().getString(label)) + values.map { if (it is Int) host.get().getString(it) else it }).joinToString(", ")
    )

    private fun singleLine(value: String) {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(value, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(results)) }
        val result = results.single()
        // Text's semantics may report the parent's max width for multiParagraph, including
        // empty space on the left in RTL. Compare the rendered glyph span with the actual node.
        val width = result.getLineRight(0) - result.getLineLeft(0)
        val bounds = "$value ${result.size} line width=$width"
        assertEquals(bounds, 1, result.lineCount)
        assertFalse(bounds, result.didOverflowHeight || result.isLineEllipsized(0))
        assertEquals(bounds, value.length, result.getLineEnd(0, visibleEnd = true))
        assertTrue(bounds, width <= result.size.width)
    }

    @Test fun doubleSizeTextFitsThreeSeparateReadingsAndSpeaksTheChargeLimit() {
        show(AirPodsModel.AIRPODS_PRO_3, setOf(left, right, case))
        snapshot("battery-double")
        for (value in listOf("100%", "93%", "80%")) singleLine(value)
        description(R.string.left, "100%").assertIsDisplayed()
        description(R.string.right, "93%").assertIsDisplayed()
        description(R.string.case_alt, "80%", R.string.optimized_charging).assertIsDisplayed()
    }

    @Test fun actualSettingsListLeavesRoomForTheImagesAboveTheReadings() {
        val spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3)
        render {
            LazyColumn(Modifier.width(320.dp)) {
                item {
                    Box(Modifier.testTag("list-item")) { BatteryView(setOf(left, right, case), spec) }
                }
            }
        }
        compose.onNodeWithTag("list-item").assertHeightIsAtLeast(150.dp)
        singleLine("100%")
    }

    @Test
    @Config(qualifiers = "he-rIL-ldrtl-w268dp-h480dp-night-xhdpi")
    fun narrowRightToLeftWindowKeepsThreePercentagesIntact() {
        show(AirPodsModel.AIRPODS_1, setOf(left, right, case), width = 208, design = DesignSystem.Material)
        snapshot("battery-rtl")
        for (value in listOf("100%", "93%", "80%")) singleLine(value)
        description(R.string.left, "100%").assertIsDisplayed()
        description(R.string.right, "93%").assertIsDisplayed()
    }

    @Test fun headsetNeverShowsCaseOrCachedEarbudsAndPreservesLiveZero() {
        show(AirPodsModel.AIRPODS_MAX_USBC, emptySet(), scale = 1f)
        snapshot("battery-max-wait")
        description(R.string.case_alt).assertDoesNotExist()
        description(R.string.buds).assertDoesNotExist()
        row(R.string.battery_not_available).assertIsDisplayed()
        compose.runOnIdle { reports.value = setOf(left, case, headset.copy(status = BatteryStatus.DISCONNECTED)) }
        compose.onNode(hasContentDescription("%", substring = true)).assertDoesNotExist()
        row(R.string.battery_not_available).assertIsDisplayed()
        compose.runOnIdle { reports.value = setOf(left, case, headset) }
        row(R.string.battery_not_available).assertDoesNotExist()
        description(R.string.headphones, "0%").assertIsDisplayed()
        description(R.string.case_alt).assertDoesNotExist()
        singleLine("0%")
        snapshot("battery-max-zero")
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h480dp-xhdpi")
    fun pairedLevelUsesWeakerSideUntilACellDisconnectsAndShowsStatus() {
        show(AirPodsModel.AIRPODS_PRO_1, setOf(left, right.copy(level = 98),
            case.copy(status = BatteryStatus.CHARGING)), scale = 1f)
        snapshot("battery-pair")
        description(R.string.buds, "98%").assertIsDisplayed()
        description(R.string.case_alt, "80%", R.string.widget_charging).assertIsDisplayed()
        compose.runOnIdle { reports.value = setOf(left, right.copy(level = 98, status = BatteryStatus.DISCONNECTED)) }
        description(R.string.left, "100%").assertIsDisplayed()
        description(R.string.right, "98%", R.string.not_connected).assertIsDisplayed()
    }
}
