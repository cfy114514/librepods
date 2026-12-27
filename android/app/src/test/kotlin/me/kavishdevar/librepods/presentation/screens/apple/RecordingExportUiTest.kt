package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.flow.emptyFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.saveSnapshot
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExport
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExportViewModel
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.SavedRecording
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingExportUiTest : ComposeScreenTest() {
    private val target = Uri.parse("content://test.documents/exports/item")
    private val launches = mutableListOf<Pair<Int, Intent>>()
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
            ) {
                assertTrue(contract is ActivityResultContracts.CreateDocument)
                launches += requestCode to contract.createIntent(host.get(), input)
            }
        }
    }

    private fun show(design: DesignSystem, bytes: Int = 128_000, valid: Boolean = true): File {
        val folder = recordingTestFolder()
        val repository = RecordingRepository(folder)
        val take = repository.createRecording()
        val pcm = Random(1357).nextBytes(bytes)
        if (valid) WavWriter(take.file, 64_000, 1).use { it.write(pcm) } else take.file.writeBytes(pcm)
        val recordings = repository.recordings()
        host = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        attach(design, recordings)
        return take.file
    }

    private fun attach(design: DesignSystem, recordings: List<SavedRecording>?) {
        host.get().setContent {
            LibrePodsTheme(design = Design(system = design)) { Recorder(recordings) }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Recorder(recordings: List<SavedRecording>?) {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
            RecordingExportDialog()
            if (recordings == null) return@CompositionLocalProvider
            RecordingScreen(
                RecordingState(), emptyFlow(), {}, recordings, connected = false,
                startRecording = { fail("Recording started") },
                stopRecording = { fail("Recording stopped") }
            )
        }
    }

    private val copyAction get() = hasContentDescription(
        host.get().getString(R.string.recorder_copy_action).substringBefore("%1\$s").ifBlank {
            host.get().getString(R.string.recorder_copy_action).substringAfter("%1\$s")
        }, substring = true
    )

    private fun open() {
        compose.waitUntil(5_000) { compose.onAllNodes(copyAction).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(copyAction).assertIsDisplayed().assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        row(R.string.recorder_copy_title).assertIsDisplayed()
        assertNull(shadowOf(host.get()).nextStartedActivity)
        assertTrue(launches.isEmpty())
    }

    private fun action(id: Int): SemanticsNodeInteraction =
        row(id).performScrollTo().assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)

    private fun expectSaved() {
        val expected = host.get().getString(R.string.recorder_copy_saved)
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            ShadowToast.getTextOfLatestToast() == expected
        }
    }

    private fun answer(ok: Boolean) {
        compose.runOnIdle {
            val code = launches.last().first
            val result = if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED
            val data = if (ok) Intent().setData(target) else null
            assertTrue(picker.activityResultRegistry.dispatchResult(code, result, data))
        }
    }

    @Test fun aSeparateTouchTargetOpensThePickerAndCopiesOriginalBytesWithoutPlayback() {
        val file = show(DesignSystem.Apple)
        val original = file.readBytes()
        val sink = ByteArrayOutputStream()
        shadowOf(host.get().contentResolver).registerOutputStream(target, sink)
        open()
        row(R.string.recorder_copy_original).assertIsSelected()
        compose.onNode(isDialog()).saveSnapshot("recording-copy-apple")
        action(R.string.recorder_copy_pick).performClick()
        val intent = launches.single().second
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("audio/wav", intent.type)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        val name = requireNotNull(intent.getStringExtra(Intent.EXTRA_TITLE))
        assertTrue(name.matches(Regex("LibrePods_[0-9]{8}_[0-9]{6}[.]wav")))
        assertFalse(name.contains(file.name.substringBefore('_')))
        assertEquals(0, sink.size())
        answer(true)
        expectSaved()
        assertArrayEquals(original, sink.toByteArray())
        assertArrayEquals(original, file.readBytes())
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h600dp-night-xxhdpi", fontScale = 2f)
    fun largeTextOptionsRemainReachableAndPickerBackKeepsTheSelection() {
        val file = show(DesignSystem.Material)
        val original = file.readBytes()
        val sink = ByteArrayOutputStream()
        shadowOf(host.get().contentResolver).registerOutputStream(target, sink)
        open()
        action(R.string.recorder_copy_denoise).performClick()
        row(R.string.recorder_copy_denoise).assertIsSelected()
        compose.onNode(isDialog()).saveSnapshot("recording-copy-zh-large")
        action(R.string.recorder_copy_pick).performClick()
        val name = launches.single().second.getStringExtra(Intent.EXTRA_TITLE)
        assertTrue(name!!.endsWith("_denoised.wav"))
        answer(false)
        action(R.string.recorder_copy_denoise).assertIsSelected()
        assertEquals(0, sink.size())
        val pick = action(R.string.recorder_copy_pick)
        compose.onNode(isDialog()).saveSnapshot("recording-copy-zh-actions")
        pick.performClick()
        answer(true)
        expectSaved()
        assertEquals(original.size, sink.size())
        assertFalse(original.contentEquals(sink.toByteArray()))
        assertArrayEquals(original, file.readBytes())
    }

    @Test @Config(qualifiers = "de-w620dp-h320dp-land-xhdpi", fontScale = 2f)
    fun aShortTakeAndFailingDocumentInCompactLandscapeLeaveTheOriginalAlone() {
        val file = show(DesignSystem.Apple, 16_000)
        val original = file.readBytes()
        val sink = object : ByteArrayOutputStream() {
            override fun close() { throw IOException("Full") }
        }
        shadowOf(host.get().contentResolver).registerOutputStream(target, sink)
        open()
        row(R.string.recorder_copy_denoise).assertDoesNotExist()
        action(R.string.recorder_copy_low_cut).performClick()
        action(R.string.recorder_copy_pick).performClick()
        answer(true)
        val failed = hasText(host.get().getString(R.string.recorder_copy_failed))
        compose.waitUntil(5_000) { compose.onAllNodes(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(failed).assertIsDisplayed()
        row(R.string.recorder_copy_partial).performScrollTo().assertIsDisplayed()
        action(android.R.string.ok).performClick()
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun recreatingTheScreenDuringThePickerKeepsTheReviewedTakeEvenAfterADisconnect() {
        val file = show(DesignSystem.Material)
        val original = file.readBytes()
        val sink = ByteArrayOutputStream()
        shadowOf(host.get().contentResolver).registerOutputStream(target, sink)
        open()
        action(R.string.recorder_copy_low_cut).performClick()
        action(R.string.recorder_copy_pick).performClick()
        compose.waitForIdle()
        val model = ViewModelProvider(host.get())[RecordingExportViewModel::class.java]
        assertTrue(model.state.value is RecordingExport.Picking)
        host.recreate()
        attach(DesignSystem.Material, null)
        assertSame(model, ViewModelProvider(host.get())[RecordingExportViewModel::class.java])
        assertTrue(model.state.value is RecordingExport.Picking)
        assertEquals(1, launches.size)
        answer(true)
        assertFalse(model.state.value is RecordingExport.Picking)
        expectSaved()
        assertEquals(original.size, sink.size())
        assertFalse(original.contentEquals(sink.toByteArray()))
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun unsupportedOldTakesCanStillBePlayedButDoNotOfferProcessing() {
        show(DesignSystem.Material, valid = false)
        compose.onNode(hasText("WAV", substring = true)).assertIsDisplayed().performClick()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(host.get()).nextStartedActivity.action)
        compose.onNode(copyAction).assertDoesNotExist()
        assertTrue(launches.isEmpty())
    }

    @Test fun settingsLibraryWorksOfflineAndRefreshesOnlyFinalizedTakesOnReturn() {
        val folder = recordingTestFolder()
        val repository = RecordingRepository(folder)
        File(folder, "recording-in-progress.part").writeBytes(ByteArray(500))
        render(DesignSystem.Material) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                RecordingExportDialog()
                SavedRecordingsScreen(repository, navigateBack = {})
            }
        }
        val empty = hasText(host.get().getString(R.string.recorder_empty))
        compose.waitUntil(5_000) { compose.onAllNodes(empty).fetchSemanticsNodes().isNotEmpty() }
        row(R.string.recordings_saved).assertIsDisplayed()
        row(R.string.recorder_start).assertDoesNotExist()
        compose.onNode(copyAction).assertDoesNotExist()
        host.pause().stop()
        val file = repository.createRecording().file
        WavWriter(file, 16_000, 1).use { it.write(Random(72).nextBytes(96_000)) }
        host.restart().start().resume()
        compose.waitUntil(5_000) { compose.onAllNodes(copyAction).fetchSemanticsNodes().isNotEmpty() }
        row(R.string.recordings_instruction).assertIsDisplayed()
        compose.onNode(hasText("00:03", substring = true)).assertIsDisplayed()
        snapshot("recordings-offline")
        open()
        action(R.string.cancel).performClick()
        assertTrue(launches.isEmpty())
        assertNull(shadowOf(host.get()).nextStartedActivity)
    }
}
