package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.SavedRecording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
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

    @Test fun theMeterStopsCollectingOffscreenAndResumesAtTheLatestElapsedTime() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val levels = MutableStateFlow(MicrophoneState(true, 1, durationMs = 61_000))
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        render {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                RecordingMeterPanel("one", levels)
            }
        }
        compose.runOnIdle {
            assertEquals(0, levels.subscriptionCount.value)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.onNodeWithText("01:01").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, levels.subscriptionCount.value)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
        }
        compose.runOnIdle {
            assertEquals(0, levels.subscriptionCount.value)
            repeat(1_200) { i ->
                levels.value = MicrophoneState(true, i + 2L, durationMs = 61_050L + 50L * i)
            }
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.onNodeWithText("02:01").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, levels.subscriptionCount.value)
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
        compose.runOnIdle { assertEquals(0, levels.subscriptionCount.value) }
    }

    @Test fun theFirstFrameOfALargeLibraryOnlyNeedsNearbyRecordings() {
        val touched = mutableSetOf<Int>()
        val entries = List(1_000) { index ->
            SavedRecording(
                Uuid.random(), File("test-$index.wav"),
                Instant.fromEpochMilliseconds(1_780_000_000_000L - index * 120_000L), (index + 1L) * 32_044
            )
        }
        val library = object : AbstractList<SavedRecording>() {
            override val size get() = entries.size
            override fun get(index: Int) = entries[index].also { touched += index }
        }
        render(DesignSystem.Apple) {
            RecordingScreen(
                RecordingState(), samples, {}, library, true,
                startRecording = { error("Never auto-start") },
                stopRecording = { error("Never auto-stop") }
            )
        }
        snapshot("recording-library")
        row(R.string.recorder_start).assertIsDisplayed()
        assertTrue("Touched ${touched.size} of ${library.size}", touched.size in 1..145)
        compose.onNodeWithText(entries.first().uuid.toString()).assertDoesNotExist()
        assertEquals(0, starts)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(entries.size)
        compose.waitForIdle()
        assertTrue(touched.contains(entries.lastIndex))
        assertFalse(touched.contains(entries.size / 2))
        row(R.string.recorder_start).assertIsDisplayed()
    }

    @Test @Config(fontScale = 2f, qualifiers = "zh-rCN-w320dp-h600dp-night-xxhdpi")
    fun aFinalizedTakeShowsItsDurationAndOpensOnlyOnClickWithAReadOnlyGrant() {
        val folder = recordingTestFolder()
        val repository = RecordingRepository(folder)
        val take = repository.createRecording()
        WavWriter(take.file, 8_000, 1).use { it.write(ByteArray(65 * 16_000)) }
        val library = repository.recordings()
        render(DesignSystem.Material) {
            RecordingScreen(
                RecordingState(), samples, {}, library, false,
                startRecording = { error("Never auto-start") },
                stopRecording = { error("Never auto-stop") }
            )
        }
        val activity = shadowOf(host.get())
        assertNull(activity.nextStartedActivity)
        val item = hasText("01:05", substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(item).assertIsDisplayed()
        snapshot("recording-playback-large")
        compose.onNode(item).performClick()
        val chooser = activity.nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val view = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals("audio/wav", view.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, view.flags)
        assertEquals("content", view.data?.scheme)
        assertEquals(take.file.name, view.data?.lastPathSegment)
        assertEquals(0, starts)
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

/** Robolectric changes filesDir per test, while AndroidX caches the provider roots
 * by authority. Attach the manifest provider as Android does in a new process. */
internal fun recordingTestFolder(): File {
    val app = RuntimeEnvironment.getApplication()
    val authority = "${BuildConfig.APPLICATION_ID}.provider"
    // Robolectric supports the flags overload used by FileProvider itself.
    @Suppress("DEPRECATION")
    val info = requireNotNull(app.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA))
    FileProvider().attachInfo(app, info)
    return File(app.filesDir, "Recordings").also { it.mkdirs() }
}
