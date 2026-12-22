package me.kavishdevar.librepods.utils

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import com.google.common.collect.ImmutableList
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class MediaControllerTest {
    private val audio = RuntimeEnvironment.getApplication().getSystemService(AudioManager::class.java)
    private val shadow = shadowOf(audio)
    private var starts = 0
    private val controller = MediaController(audio, { true }) { starts++ }
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private fun route(type: Int) {
        shadow.setAudioDevicesForAttributes(music, ImmutableList.of(AudioDeviceInfoBuilder.newBuilder().setType(type).build()))
    }

    private fun media(on: Boolean) {
        shadow.setIsMusicActive(on)
        shadow.setActivePlaybackConfigurationsFor(if (on) listOf(music) else emptyList(), true)
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))

    @After fun close() = controller.close()

    @Test fun restartingDuringPlaybackDoesNotCountAsANewTrack() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        media(true)
        controller.start()
        media(true)
        settle()
        assertEquals(0, starts)
        assertTrue(controller.canTakeOver()) // Only the less intrusive already-playing rules apply.
        media(false)
        assertFalse(controller.canTakeOver())
        media(true)
        settle()
        assertEquals(1, starts)
    }

    @Test fun sustainedMusicTriggersOnceAndTransientPlaybackDoesNot() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.start()
        media(true)
        media(false)
        settle()
        assertEquals(0, starts)
        media(true)
        media(true)
        settle()
        assertEquals(1, starts)
        media(false)
        media(true)
        settle()
        assertEquals(2, starts)
    }

    @Test fun otherHeadphonesAndNonMediaUsageCannotTriggerTakeover() {
        route(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        controller.start()
        media(true)
        settle()
        assertEquals(0, starts)
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        media(false)
        val alarm = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        shadow.setIsMusicActive(true)
        shadow.setActivePlaybackConfigurationsFor(listOf(alarm), true)
        settle()
        assertEquals(0, starts)
        assertFalse(controller.canTakeOver())
    }

    @Test fun shutdownClearsDelayedWorkAndRestartUsesOnlyNewCallback() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.start()
        media(true)
        controller.close()
        settle()
        media(false)
        var restarts = 0
        val next = MediaController(audio, { true }) { restarts++ }
        try {
            next.start()
            media(true)
            settle()
            assertEquals(0, starts)
            assertEquals(1, restarts)
        } finally {
            next.close()
        }
    }
}
