package me.kavishdevar.librepods.media

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.utils.AudioOwner
import org.junit.Assert.*
import org.junit.Test

internal class MediaControlTest : MediaStore, MediaProcessor {
    private val a = AudioOwner(MacAddress("00:11:22:33:44:55"), 7)
    private val b = AudioOwner(MacAddress("00:11:22:33:44:56"), 8)
    private val connected = mutableSetOf(a, b)
    private val files = mutableMapOf<String, MediaCurve>()
    private val audio = mutableListOf<String>()
    private val callbacks = mutableListOf<(MediaStatus) -> Unit>()
    private var storageFailure = false
    private var reads = 0
    private var writes = 0

    override fun load(address: String): MediaCurve? {
        reads++
        if (storageFailure) throw IOException()
        return files[address]
    }
    override fun save(address: String, curve: MediaCurve) {
        writes++
        if (storageFailure) throw IOException()
        files[address] = curve
    }
    override fun delete(address: String) {
        if (storageFailure) throw IOException()
        files.remove(address)
    }
    override fun start(owner: AudioOwner, curve: MediaCurve, report: (MediaStatus) -> Unit) {
        callbacks.add(report)
        audio += "start ${owner.session}"
    }
    override fun edit(curve: MediaCurve) { audio += "edit" }
    override fun checkPlayback() { audio += "refresh" }
    override fun stop() { audio += "stop" }
    override fun close() { audio += "close" }

    private fun TestScope.controls() = MediaControl(this, connected::contains,
        this@MediaControlTest, this@MediaControlTest, StandardTestDispatcher(testScheduler))

    @Test fun editingIsVolatileUntilAnExplicitSaveAndReconnectingCannotResumeProcessing() = runTest {
        val control = controls()
        repeat(10) { control.open(a) }
        runCurrent()
        assertEquals(1, reads)
        control.edit(a) { it.setBalance(24) }
        control.enable(a, true)
        control.edit(a) { it.setLevel(4, -18) }
        callbacks.single()(MediaStatus.ACTIVE)
        runCurrent()
        assertEquals(MediaStatus.ACTIVE, control.profiles.value.getValue(a).status)
        assertEquals(listOf("start 7", "edit"), audio)
        assertTrue(files.isEmpty())
        repeat(100) { control.save(a) }
        runCurrent()
        assertEquals(1, writes)
        val session = a.copy(session = 9)
        connected -= a
        connected += session
        control.open(session)
        control.edit(a) { MediaCurve.flat }
        control.save(a)
        control.enable(a, true)
        callbacks.single()(MediaStatus.ACTIVE)
        runCurrent()
        assertEquals(setOf(session), control.profiles.value.keys)
        val loaded = control.profiles.value.getValue(session)
        assertEquals(24, loaded.curve.balance)
        assertEquals(-18, loaded.curve.level(4))
        assertFalse(loaded.enabled)
        assertFalse(loaded.changed)
        assertEquals(listOf("start 7", "edit", "stop"), audio)
        assertEquals(1, writes)
    }

    @Test fun oneOwnerAtATimeAndLateEventsCannotReenableEitherPair() = runTest {
        val control = controls()
        control.open(a)
        control.open(b)
        runCurrent()
        control.enable(a, true)
        control.enable(b, true)
        control.enable(a, true)
        callbacks[0](MediaStatus.ACTIVE)
        callbacks[1](MediaStatus.ACTIVE)
        runCurrent()
        assertEquals(MediaStatus.WAITING, control.profiles.value.getValue(a).status)
        assertEquals(MediaStatus.OFF, control.profiles.value.getValue(b).status)
        control.edit(b) { it.setBalance(-30) }
        control.save(b)
        control.enable(b, false)
        control.checkPlayback()
        runCurrent()
        assertEquals(setOf(b.address.value), files.keys)
        assertEquals(0, control.profiles.value.getValue(a).curve.balance)
        control.close()
        control.close()
        control.open(a)
        callbacks[2](MediaStatus.ACTIVE)
        runCurrent()
        assertTrue(control.profiles.value.isEmpty())
        assertEquals(listOf("start 7", "stop", "start 8", "stop", "start 7", "refresh", "stop", "close"), audio)
    }

    @Test fun confirmedChangesSurviveServiceShutdownAndOldCallbacksCannotRepublishTheProfile() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val curve = MediaCurve.flat.setLevel(4, -8)
        repeat(2) { round ->
            val service = CoroutineScope(SupervisorJob() + io)
            val control = MediaControl(
                service, connected::contains, this@MediaControlTest, this@MediaControlTest, io,
                committed = this@runTest
            )
            control.open(a)
            runCurrent()
            if (round == 0) {
                control.edit(a) { curve }
                control.save(a)
            } else {
                control.delete(a)
            }
            control.close()
            service.cancel()
            runCurrent()
            assertTrue(control.profiles.value.isEmpty())
            assertEquals(if (round == 0) curve else null, files[a.address.value])
        }
    }

    @Test fun clearingCopiesInSettingsRetainsLiveSoundAndDraftsButDropsIdleSavedCurves() = runTest {
        val control = controls()
        val old = MediaCurve.flat.setBalance(3)
        files[a.address.value] = old
        files[b.address.value] = old
        control.open(a)
        control.open(b)
        runCurrent()
        control.enable(a, true)
        files.clear()
        control.savedCopiesChanged()
        runCurrent()
        fun state(owner: AudioOwner) = control.profiles.value.getValue(owner)
        assertNull(state(a).saved)
        assertTrue(state(a).enabled)
        assertTrue(state(a).changed)
        assertEquals(old, state(a).curve)
        assertEquals(MediaCurve.flat, state(b).curve)
        assertNull(state(b).saved)
        control.edit(b) { it.setLevel(8, -8) }
        control.savedCopiesChanged()
        runCurrent()
        assertEquals(-8, state(b).curve.level(8))
        assertEquals(listOf("start 7"), audio)
        assertEquals(0, writes)
    }

    @Test fun discardingAFailedSaveClearsTheErrorWithoutTouchingDiskOrStoppingPlayback() = runTest {
        val control = controls()
        val old = MediaCurve.flat.setBalance(3)
        files[a.address.value] = old
        control.open(a)
        runCurrent()
        control.enable(a, true)
        control.edit(a) { it.setBalance(7) }
        storageFailure = true
        control.save(a)
        runCurrent()
        assertEquals(MediaStorage.SAVE_ERROR, control.profiles.value.getValue(a).storage)
        control.edit(a) { old }
        val restored = control.profiles.value.getValue(a)
        assertFalse(restored.changed)
        assertTrue(restored.enabled)
        assertEquals(MediaStorage.READY, restored.storage)
        assertEquals(old, files[a.address.value])
    }

    @Test fun aKeystoreFailureCannotOverwriteTheOriginalOrDiscardTheDraftSilently() = runTest {
        val control = controls()
        val old = MediaCurve.flat.setLevel(8, -12)
        files[a.address.value] = old
        storageFailure = true
        control.open(a)
        runCurrent()
        fun state() = control.profiles.value.getValue(a)
        assertEquals(MediaStorage.LOAD_ERROR, state().storage)
        control.edit(a) { it.setBalance(1) }
        control.enable(a, true)
        control.save(a)
        assertTrue(audio.isEmpty())
        assertEquals(0, writes)
        storageFailure = false
        repeat(10) { control.retryLoad(a) }
        runCurrent()
        assertEquals(2, reads)
        assertEquals(old, state().curve)
        storageFailure = true
        control.edit(a) { it.setBalance(3) }
        control.save(a)
        runCurrent()
        assertEquals(MediaStorage.SAVE_ERROR, state().storage)
        assertEquals(old.setBalance(3), state().curve)
        assertEquals(old, state().saved)
        storageFailure = false
        control.save(a)
        runCurrent()
        assertFalse(state().changed)
        assertEquals(old.setBalance(3), files.getValue(a.address.value))
        control.enable(a, true)
        storageFailure = true
        control.delete(a)
        runCurrent()
        assertEquals(MediaStorage.DELETE_ERROR, state().storage)
        assertEquals(listOf("start 7", "stop"), audio)
        storageFailure = false
        control.delete(a)
        runCurrent()
        assertFalse(state().enabled)
        assertEquals(MediaCurve.flat, state().curve)
        assertTrue(files.isEmpty())
    }
}
