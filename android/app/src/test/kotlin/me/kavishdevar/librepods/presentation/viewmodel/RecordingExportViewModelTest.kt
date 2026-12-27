package me.kavishdevar.librepods.presentation.viewmodel

import android.app.Application
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.audio.RecordingCopyMode
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.SavedRecording
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class RecordingExportViewModelTest {
    @get:Rule val temp = TemporaryFolder()
    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver
    private val store = ViewModelStore()
    private val model get() = ViewModelProvider.create(store, ViewModelProvider.NewInstanceFactory())[
        RecordingExportViewModel::class
    ]
    private val state get() = model.state.value
    private val target = Uri.parse("content://test.documents/document/42")

    @After fun cleanup() { store.clear() }

    private fun take(): SavedRecording {
        val repository = RecordingRepository(temp.newFolder())
        val recording = repository.createRecording()
        WavWriter(recording.file, 64_000, 1).use { it.write(Random(352).nextBytes(256_000)) }
        return repository.recordings().single()
    }

    private fun waitFor(expected: RecordingExport.Result) {
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (state is RecordingExport.Saving && System.nanoTime() < limit) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        assertEquals(expected, state)
    }

    @Test fun retainsOnlyTheConfirmedTakeWhilePickingAndIgnoresDuplicateResults() {
        val first = take()
        val other = take()
        val owner = model
        val sink = object : ByteArrayOutputStream() {
            var closed = false
            override fun close() { closed = true }
        }
        shadowOf(resolver).registerOutputStream(target, sink)
        owner.destination(resolver, target)
        owner.choose(first, 2000)
        owner.pick { suggested ->
            assertTrue(suggested.matches(Regex("LibrePods_[0-9]{8}_[0-9]{6}[.]wav")))
            assertFalse(suggested.contains(first.uuid.toString()))
        }
        assertSame(owner, model)
        assertEquals(0, sink.size())
        model.choose(other, 2000)
        model.select(RecordingCopyMode.DENOISE)
        model.pick { fail("Only one pending request") }
        assertSame(first, (state as RecordingExport.Picking).options.take)
        model.destination(resolver, target)
        model.destination(resolver, target)
        waitFor(RecordingExport.Result.SAVED)
        assertTrue(sink.closed)
        assertArrayEquals(first.file.readBytes(), sink.toByteArray())
        model.dismiss()
        model.destination(resolver, target)
        assertEquals(RecordingExport.Idle, state)
        assertArrayEquals(first.file.readBytes(), sink.toByteArray())
    }

    @Test fun thePickerMayBeCancelledAndASeparateTakeAlwaysStartsLossless() {
        val recording = take()
        model.choose(recording, 2000)
        model.select(RecordingCopyMode.DENOISE)
        model.pick { assertTrue(it.endsWith("_denoised.wav")) }
        model.destination(resolver, null)
        assertEquals(RecordingCopyMode.DENOISE, (state as RecordingExport.Options).mode)
        model.dismiss()
        model.choose(recording, 2000)
        assertEquals(RecordingCopyMode.ORIGINAL, (state as RecordingExport.Options).mode)
        model.pick { throw ActivityNotFoundException() }
        assertEquals(RecordingExport.Result.NO_PICKER, state)
    }

    @Test fun excludesEffectsWithoutEnoughSamples() {
        val recording = take()
        for (duration in listOf(0L, 11L, 12L, 639L, 640L)) {
            model.choose(recording, duration)
            val options = state as RecordingExport.Options
            assertTrue(options.supports(RecordingCopyMode.ORIGINAL))
            assertEquals(duration >= 12, options.supports(RecordingCopyMode.LOW_CUT))
            assertEquals(duration >= 640, options.supports(RecordingCopyMode.DENOISE))
            model.select(RecordingCopyMode.DENOISE)
            assertEquals(duration >= 640, (state as RecordingExport.Options).mode == RecordingCopyMode.DENOISE)
            model.dismiss()
        }
    }

    @Test fun noWritingForUnexpectedUrisOrMissingRecordings() {
        val recording = take()
        val own = "${BuildConfig.APPLICATION_ID}.provider"
        for (uri in listOf(
            Uri.fromFile(recording.file), Uri.EMPTY, Uri.parse("content:///no-provider"),
            Uri.parse("content://docs"), Uri.parse("content://$own/recordings/test"),
            Uri.parse("content://0@$own/recordings/test"), Uri.parse("https://docs.test/recordings")
        )) {
            val sink = ByteArrayOutputStream()
            shadowOf(resolver).registerOutputStream(uri, sink)
            model.choose(recording, 2000)
            model.pick {}
            model.destination(resolver, uri)
            assertEquals(RecordingExport.Result.FAILED, state)
            assertEquals(0, sink.size())
            model.dismiss()
        }
        val sink = ByteArrayOutputStream()
        shadowOf(resolver).registerOutputStream(target, sink)
        model.choose(recording, 2000)
        model.pick {}
        assertTrue(recording.file.delete())
        model.destination(resolver, target)
        waitFor(RecordingExport.Result.FAILED)
        assertEquals(0, sink.size())
    }

    @Test fun providerCloseFailureDoesNotReportSuccessOrChangeTheRecording() {
        val recording = take()
        val original = recording.file.readBytes()
        val thread = AtomicReference<Thread>()
        val sink = object : ByteArrayOutputStream() {
            override fun close() {
                thread.set(Thread.currentThread())
                throw IOException("Failed to finish writing")
            }
        }
        shadowOf(resolver).registerOutputStream(target, sink)
        model.choose(recording, 2000)
        model.select(RecordingCopyMode.LOW_CUT)
        model.pick { assertTrue(it.endsWith("_lowcut.wav")) }
        model.destination(resolver, target)
        waitFor(RecordingExport.Result.FAILED)
        assertNotNull(thread.get())
        assertNotSame(Looper.getMainLooper().thread, thread.get())
        assertEquals(original.size, sink.size())
        assertFalse(original.contentEquals(sink.toByteArray()))
        assertArrayEquals(original, recording.file.readBytes())
    }

    @Test fun cancellationInterruptsABlockedProviderWithoutOverwritingTheNextResult() {
        val started = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val sink = object : OutputStream() {
            override fun write(b: Int) = error("Missing buffer")
            override fun write(b: ByteArray, off: Int, len: Int) {
                started.countDown()
                gate.await(10, TimeUnit.SECONDS)
            }
            override fun close() { closed.countDown() }
        }
        val first = take()
        val original = first.file.readBytes()
        shadowOf(resolver).registerOutputStream(target, sink)
        try {
            model.choose(first, 2000)
            model.pick {}
            model.destination(resolver, target)
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertTrue((state as RecordingExport.Saving).percent.value < 100)
            model.dismiss()
            assertEquals(RecordingExport.Result.CANCELLED, state)
            model.dismiss()
            val next = take()
            model.choose(next, 2000)
            assertTrue(closed.await(5, TimeUnit.SECONDS))
            shadowOf(Looper.getMainLooper()).idle()
            assertSame(next, (state as RecordingExport.Options).take)
            assertArrayEquals(original, first.file.readBytes())
        } finally {
            gate.countDown()
        }
    }
}
