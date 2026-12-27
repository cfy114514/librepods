package me.kavishdevar.librepods.utils

import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.AppleSettings
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Runs in the APK process, using the installed native library and Android audio service. */
class AudioDeviceSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val audio get() = instrumentation.targetContext.getSystemService(AudioManager::class.java)
    private val owner = AudioOwner(MacAddress("02:00:00:00:00:01"), 1L)

    @Test fun installedNativeLibrarySupportsDuckingAndManualOverrides() {
        var currentVolume = 150
        var writes = 0
        val output = object : MediaOutput {
            override fun routedTo(owner: AudioOwner) = owner == this@AudioDeviceSmokeTest.owner
            override fun playing() = true
            override fun pause() = error("Unexpected pause")
            override fun play() = error("Unexpected resume")
            override fun volume() = currentVolume
            override fun maximum() = 150
            override fun adjust(level: Int): Boolean {
                writes++
                currentVolume = level
                return true
            }
        }
        val playback = AccessoryPlayback(output, SystemClock::elapsedRealtime)
        val prefs = AppleSettings(conversationAwarenessReducedVolume = 20f)
        playback.conversation(owner, 2, prefs)
        repeat(12) { playback.tick() }
        assertEquals(30, currentVolume)
        playback.finish(owner)
        repeat(12) { playback.tick() }
        assertEquals(150, currentVolume)
        assertEquals(24, writes)
        playback.conversation(owner, 2, prefs)
        playback.tick()
        currentVolume = 70
        playback.finish(owner)
        playback.tick()
        assertEquals(70, currentVolume)
        assertFalse(playback.ramping)
    }

    @Test fun noConnectedSessionCannotSendAnAndroidCommand() {
        val manager = audio
        val before = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        instrumentation.runOnMainSync {
            val controls = MediaController(manager, { false }) {}
            try {
                controls.start()
                assertFalse(controls.stem(owner, StemAction.VOLUME_UP, SystemClock.elapsedRealtime()) { true })
            } finally {
                controls.close()
            }
        }
        assertEquals(before, manager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test fun emulatorVolumeStepsLeaveRingtoneAndCallsUntouched() {
        // Only an explicitly selected disposable emulator may change its volume.
        assumeTrue(InstrumentationRegistry.getArguments().getString("allowEmulatorVolume") == "true")
        assumeTrue(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
        val manager = audio
        assertFalse(manager.isVolumeFixed)
        assertEquals(AudioManager.MODE_NORMAL, manager.mode)
        val music = AudioManager.STREAM_MUSIC
        val stored = manager.getStreamVolume(music)
        val ring = manager.getStreamVolume(AudioManager.STREAM_RING)
        val voice = manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        val low = manager.getStreamMinVolume(music) + 2
        assertTrue(low + 1 <= manager.getStreamMaxVolume(music))
        fun awaitLevel(expected: Int) {
            val deadline = SystemClock.elapsedRealtime() + 3_000
            while (manager.getStreamVolume(music) != expected && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(25)
            }
            assertEquals(expected, manager.getStreamVolume(music))
        }
        try {
            manager.setStreamVolume(music, low, 0)
            awaitLevel(low)
            manager.adjustStemVolume(StemAction.VOLUME_UP)
            awaitLevel(low + 1)
            assertEquals(ring, manager.getStreamVolume(AudioManager.STREAM_RING))
            assertEquals(voice, manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL))
            manager.adjustStemVolume(StemAction.VOLUME_DOWN)
            awaitLevel(low)
            // Feed a simulated phrase to the packaged native planner while
            // reading and adjusting the emulator's actual media stream.
            val confirmations = mutableListOf<Boolean>()
            val output = object : MediaOutput {
                override fun routedTo(owner: AudioOwner) = owner == this@AudioDeviceSmokeTest.owner
                override fun playing() = true
                override fun pause() = error("Unexpected pause")
                override fun play() = error("Unexpected resume")
                override fun volume() = manager.getStreamVolume(music)
                override fun maximum() = manager.getStreamMaxVolume(music)
                override fun adjust(level: Int): Boolean {
                    manager.setStreamVolume(music, level, 0)
                    return true
                }
                override fun volumeReadback(owner: AudioOwner, confirmed: Boolean) {
                    confirmations += confirmed
                }
            }
            val playback = AccessoryPlayback(output, SystemClock::elapsedRealtime)
            fun settle() {
                repeat(24) {
                    if (!playback.ramping) return
                    playback.tick()
                    SystemClock.sleep(40)
                }
                fail("Conversation volume did not settle")
            }
            val settings = AppleSettings(
                relativeConversationAwarenessVolumeEnabled = true,
                conversationAwarenessVolume = 50f
            )
            for (manual in listOf(false, true)) {
                playback.conversation(owner, 1, settings)
                settle()
                awaitLevel(low / 2)
                val request = requireNotNull(playback.volumeRestore.value)
                if (manual) assertTrue(playback.restoreVolume(request)) else playback.finish(owner)
                assertFalse(playback.restoreVolume(request))
                settle()
                awaitLevel(low)
                assertNull(playback.volumeRestore.value)
            }
            assertTrue(confirmations.size >= 4)
            assertTrue(confirmations.all { it })
            assertEquals(ring, manager.getStreamVolume(AudioManager.STREAM_RING))
            assertEquals(voice, manager.getStreamVolume(AudioManager.STREAM_VOICE_CALL))
        } finally {
            manager.setStreamVolume(music, stored, 0)
            awaitLevel(stored)
        }
    }
}
