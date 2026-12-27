package me.kavishdevar.librepods.presentation.utils

import android.app.Application
import android.icu.text.RelativeDateTimeFormatter.RelativeDateTimeUnit.*
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class BatteryAgeTest : ComposeScreenTest() {
    @Test fun waitsOnlyUntilTheNextVisibleUnitAndClampsClockRollbacks() {
        assertEquals(BatteryAge(0, SECOND, 1000), batteryAge(-1))
        assertEquals(BatteryAge(59, SECOND, 1), batteryAge(59_999))
        assertEquals(BatteryAge(1, MINUTE, 60_000), batteryAge(60_000))
        assertEquals(BatteryAge(59, MINUTE, 1), batteryAge(3_599_999))
        assertEquals(BatteryAge(1, HOUR, 3_600_000), batteryAge(3_600_000))
        assertEquals(BatteryAge(25, HOUR, 500), batteryAge(26L * 3_600_000 - 500))
    }

    @Test @Config(qualifiers = "zh-rCN-w390dp-h780dp-hdpi")
    fun localTimeDoesNotPollOffscreenAndRefreshesOnResumeAndNewSamples() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        var clock = 101_000L
        var reads = 0
        val now = { reads++; clock }
        val timestamp = mutableLongStateOf(100_000L)
        render {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                Text(rememberRelativeTime(timestamp.longValue, now))
            }
        }
        compose.onNodeWithText("秒", substring = true).assertIsDisplayed()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        val stopped = compose.runOnIdle { reads }
        clock += 120_000
        advanceUiBy(3_000)
        assertEquals(stopped, reads)
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.onNodeWithText("分钟", substring = true).assertIsDisplayed()
        val shown = compose.runOnIdle { reads }
        advanceUiBy(3_000)
        assertEquals(shown, reads)
        compose.runOnIdle { timestamp.longValue = clock - 2_000 }
        compose.onNodeWithText("秒", substring = true).assertIsDisplayed()
        compose.runOnIdle { timestamp.longValue = 0 }
        compose.onNodeWithText("—").assertIsDisplayed()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.DESTROYED }
    }
}
