package me.kavishdevar.librepods.presentation.components

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.util.Locale
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatterySessionObservation
import me.kavishdevar.librepods.data.BatterySessionPartState
import me.kavishdevar.librepods.data.BatterySessionSeries
import me.kavishdevar.librepods.data.BatterySessionSnapshot
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h700dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatterySessionUiTest : ComposeScreenTest() {
    private val current = BatterySessionSnapshot("02:00:00:00:00:01", true)
    private val session = mutableStateOf(current)
    private val now = mutableStateOf(900_000L)
    private val complete = BatterySessionSeries(
        BatteryComponent.HEADSET, (0..3).map { BatterySessionObservation(it * 300_000L, 90 - it) },
        BatterySessionPartState.DISCHARGING, 900_000L, 87
    )

    private fun show(model: AirPodsModel, design: DesignSystem) {
        val spec = AirPodsSpecs.getSpec(model)
        render(design) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
                .verticalScroll(rememberScrollState()).padding(16.dp)) {
                BatterySessionContent(session.value, now.value, spec)
            }
        }
    }

    private fun expectedDuration() = batteryDuration(255, host.get().resources.configuration.locales[0])

    @Test fun hoursAndMinutesUseLocalUnitsAndOmitZeroComponents() {
        val digits = Regex("[0-9]+")
        for (tag in "en de es fr ja ko pt tr uk vi zh-CN zh-TW".split(" ")) {
            val locale = Locale.forLanguageTag(tag)
            for (minutes in listOf(5, 55, 60, 65, 120, 255, 720)) {
                val text = batteryDuration(minutes, locale)
                assertEquals("$tag $text", listOf(minutes / 60, minutes % 60).filter { it > 0 },
                    digits.findAll(text).map { it.value.toInt() }.toList())
            }
        }
    }

    private fun text(id: Int, vararg args: Any) = compose.onNodeWithText(host.get().getString(id, *args))

    private fun checkContrast(id: Int, vararg args: Any) {
        compose.onNodeWithText(host.get().getString(id, *args), useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed().assertReadableText()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h700dp-xhdpi")
    fun maxHasOneSeriesBeforeAndAfterItsFirstReportAndLosesTheEstimateOnSilence() {
        show(AirPodsModel.AIRPODS_MAX_USBC, DesignSystem.Apple)
        row(R.string.headphones).assertIsDisplayed()
        row(R.string.left).assertDoesNotExist()
        row(R.string.right).assertDoesNotExist()
        row(R.string.battery_session_waiting).assertIsDisplayed()
        compose.runOnIdle { session.value = current.copy(headset = complete) }
        text(R.string.battery_session_rough_duration, expectedDuration()).assertIsDisplayed()
        text(R.string.battery_session_trend, 90, 87, 15).assertIsDisplayed()
        snapshot("trend-max")
        checkContrast(R.string.battery_session_rough_duration, expectedDuration())
        checkContrast(R.string.battery_session_trend, 90, 87, 15)
        compose.runOnIdle { now.value = 1_200_001L }
        row(R.string.battery_session_stale).assertIsDisplayed()
        text(R.string.battery_session_rough_duration, expectedDuration()).assertDoesNotExist()
        compose.runOnIdle { session.value = current.copy(connected = false) }
        row(R.string.battery_session_title).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ja-rJP-w320dp-h600dp-night-xhdpi", fontScale = 1.75f)
    fun twoBudSessionShowsTheChargingSideWithoutASecondEstimate() {
        session.value = current.copy(
            left = complete.copy(component = BatteryComponent.LEFT),
            right = BatterySessionSeries(BatteryComponent.RIGHT, state = BatterySessionPartState.CHARGING,
                level = 31, lastReceivedAtElapsedMs = now.value)
        )
        show(AirPodsModel.AIRPODS_PRO_3, DesignSystem.Material)
        text(R.string.battery_session_rough_duration, expectedDuration()).performScrollTo().assertIsDisplayed()
        row(R.string.battery_session_charging).performScrollTo().assertIsDisplayed()
        snapshot("trend-buds")
        checkContrast(R.string.battery_session_charging)
        checkContrast(R.string.battery_session_rough_duration, expectedDuration())
    }
}
