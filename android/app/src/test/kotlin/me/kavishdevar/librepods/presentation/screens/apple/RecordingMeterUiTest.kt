package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.flow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingState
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
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingMeterUiTest : ComposeScreenTest() {
    private var starts = 0
    private val samples = flow {
        starts++
        val first = if (starts == 1) 1 else 10_000
        for (i in first..10_000) emit(MicrophoneState(
            isActive = true, packetsReceived = i.toLong(), durationMs = i * 50L,
            level = ((i * 17) % 41) / 40f
        ))
    }

    @Test fun leavingAndRestoringTheSameTakeRestoresPixelsButAnotherTakeStartsEmpty() {
        var show by mutableStateOf(true)
        var take by mutableStateOf("one")
        render {
            val holder = rememberSaveableStateHolder()
            if (show) holder.SaveableStateProvider("meter") {
                Box(Modifier.testTag("meter").fillMaxSize()) { RecordingMeterPanel(take, samples) }
            }
        }
        fun capture() = compose.onNodeWithTag("meter").captureToImage().asAndroidBitmap()
        fun returnTo(id: String) {
            compose.runOnIdle { show = false }
            compose.onNodeWithTag("meter").assertDoesNotExist()
            compose.runOnIdle { take = id; show = true }
            compose.onNodeWithText("08:20").assertIsDisplayed()
        }
        val original = capture()
        returnTo("one")
        val same = capture()
        assertTrue(original.sameAs(same))
        returnTo("two")
        val other = capture()
        assertFalse(original.sameAs(other))
        original.recycle()
        same.recycle()
        other.recycle()
        assertEquals(3, starts)
    }

    @Test @Config(qualifiers = "zh-rCN-w390dp-h780dp-night-xxhdpi")
    fun oneCollectorForAnEntireTakeAndStopIsAlwaysAvailable() {
        var stops = 0
        render(DesignSystem.Apple) {
            RecordingScreen(
                RecordingState(isRecording = true), samples, {}, emptyList(), true,
                startRecording = { error("Never auto-start") },
                stopRecording = { stops++ }
            )
        }
        compose.onNodeWithText("08:20").assertIsDisplayed()
        snapshot("recording-meter")
        row(R.string.recorder_stop).assertIsDisplayed().performClick()
        assertEquals(1, starts)
        assertEquals(1, stops)
    }
}
