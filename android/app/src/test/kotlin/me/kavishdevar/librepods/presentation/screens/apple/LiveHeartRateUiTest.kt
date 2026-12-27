package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import kotlin.time.Instant
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.TestAppleSettings
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "zh-rCN-w360dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveHeartRateUiTest : AccessoryScreenTest() {
    private val sample = HeartRateSample(123, Instant.fromEpochMilliseconds(1_700_000_000_000))
    private var live by mutableStateOf(AppleState(hrmState = BuddyState.ACTIVE, currentHeartRate = sample))
    private val stopped = AppleState()
    private var stopRequests = 0

    private fun show(design: DesignSystem, scale: Float = 1f) {
        render(design, fontScale = scale) {
            HeartRateScreen(
                AppleUiState(state = live), null, { error("Unexpected start") }, { stopRequests++ },
                emptyList(), { error("Unexpected clear") }, { error("Unexpected edit") }
            )
        }
    }

    @Test fun settingsDistinguishWaitingForASampleFromAlertsBeingOff() {
        val pair = device("Buds")
        val metadata = pair.metadata.value
        live = AppleState(hrmState = BuddyState.WAITING)
        render(DesignSystem.Apple, fontScale = 1.5f) {
            TestAppleSettings(AppleUiState(
                metadata = metadata, state = live, settings = AppleSettings(hrmAlertEnabled = true)
            ), pair) { error("Unexpected edit") }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("heart_rate")
        row(R.string.heart_rate_alerts_disabled_warning).assertDoesNotExist()
        row(R.string.waiting_ellipsis).assertIsDisplayed()
        compose.runOnIdle { live = live.copy(hrmState = BuddyState.ACTIVE, currentHeartRate = sample) }
        compose.onNodeWithText("每分钟 123 次").assertIsDisplayed()
        compose.runOnIdle { live = stopped }
        row(R.string.heart_rate_alerts_disabled_warning).assertIsDisplayed()
        compose.onNodeWithText("每分钟 123 次").assertDoesNotExist()
    }

    @Test fun liveValueAndUnitShareOneLocalizedAccessibleLabel() {
        show(DesignSystem.Apple, 1.8f)
        snapshot("hr-live-zh")
        compose.onNodeWithText("每分钟 123 次", useUnmergedTree = true).assertIsDisplayed().assertReadableText()
        compose.onNodeWithText(" bpm").assertDoesNotExist()
        compose.runOnIdle { live = live.copy(currentHeartRate = sample.copy(bpm = 79)) }
        compose.onNodeWithText("每分钟 79 次", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("每分钟 123 次").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "es-w320dp-h540dp-hdpi")
    fun theLastReadingDisappearsWithNoSyntheticZeroDuringStop() {
        show(DesignSystem.Material, 2f)
        compose.onNodeWithContentDescription(host.get().getString(R.string.hrm_stop)).performClick()
        assertEquals(1, stopRequests)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { live = stopped }
            // This host runs Android's main looper independently of Compose frames.
            advanceUiBy(32)
            snapshot("hr-after-stop")
            val start = host.get().getString(R.string.hrm_start)
            assertTrue(compose.onAllNodesWithContentDescription(start).fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("1", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText(" bpm", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("0 lpm").assertDoesNotExist()
            compose.onNodeWithText("123 lpm").assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test @Config(qualifiers = "es-w320dp-h540dp-hdpi")
    fun onlyACompleteReadingCanReplaceWaiting() {
        live = AppleState(hrmState = BuddyState.ACTIVE)
        show(DesignSystem.Material, 2f)
        row(R.string.waiting_ellipsis).assertIsDisplayed()
        for (invalid in listOf(0, 255)) {
            compose.runOnIdle { live = live.copy(currentHeartRate = sample.copy(bpm = invalid)) }
            row(R.string.waiting_ellipsis).assertIsDisplayed()
        }
        compose.runOnIdle { live = live.copy(currentHeartRate = sample) }
        val text = compose.onNodeWithText("123 lpm", useUnmergedTree = true)
        text.assertIsDisplayed().assertReadableText()
        snapshot("hr-live-es")
        compose.runOnIdle { live = live.copy(hrmState = BuddyState.WAITING, currentHeartRate = null) }
        text.assertDoesNotExist()
        row(R.string.waiting_ellipsis).assertIsDisplayed()
    }
}
