package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import android.content.res.Configuration
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.util.Locale
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h780dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryHistoryUiTest : ComposeScreenTest() {
    @Test fun retentionAndTimestampsFormatInEveryShippedLanguage() {
        val context = RuntimeEnvironment.getApplication()
        val titles = mutableSetOf<String>()
        for (tag in "en de es fr ja ko pt tr uk vi zh-CN zh-TW".split(" ")) {
            val configuration = Configuration(context.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(tag))
            val res = context.createConfigurationContext(configuration).resources
            val title = res.getString(R.string.battery_history_title)
            assertTrue("$tag unexpectedly reused $title", titles.add(title))
            for (days in 1..30) {
                assertTrue(tag, res.getQuantityString(R.plurals.battery_history_days, days, days).contains(days.toString()))
                assertTrue(tag, res.getQuantityString(R.plurals.battery_history_range, days, days).contains(days.toString()))
            }
            val observation = res.getString(R.string.battery_history_reading, 0, "15:45")
            assertTrue("$tag $observation", '0' in observation && '%' in observation && "15:45" in observation)
            val trend = res.getString(R.string.battery_session_trend, 91, 83, 27)
            assertTrue("$tag $trend", listOf("91", "83", "27").all(trend::contains))
        }
    }

    @Test
    @Config(qualifiers = "de-rDE-w640dp-h320dp-land-mdpi", fontScale = 2f)
    fun allRetentionPeriodsRemainReachableOnShortScreens() {
        val state = mutableStateOf(AppleSettings())
        render(DesignSystem.Material) {
            BatteryHistorySettings(state.value) { block -> state.value = block(state.value) }
        }
        row(R.string.battery_history_title).performClick()
        compose.onNode(isDialog()).saveSnapshot("history-open")
        for (days in listOf(30, 7, 1)) {
            val label = host.get().resources.getQuantityString(R.plurals.battery_history_days, days, days)
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(days, state.value.batteryHistoryDays) }
        }
        compose.onNode(isDialog()).saveSnapshot("history-choices")
        row(R.string.scene_close).assertIsDisplayed().performClick()
        row(R.string.battery_history_today).assertIsDisplayed()
    }
}
