package me.kavishdevar.librepods.utils

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.view.KeyEvent
import com.google.common.collect.ImmutableList
import java.time.Duration
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class MediaControllerTest {
    private val audio = RuntimeEnvironment.getApplication().getSystemService(AudioManager::class.java)
    private val shadow = shadowOf(audio)
    private var starts = 0
    private val controller = MediaController(audio, { true }) { starts++ }
    private val owner = AudioOwner(MacAddress("01:02:03:04:05:06"), 1L)
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private fun route(type: Int, address: String? = null) {
        val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        if (address != null) {
            // Robolectric's builder exposes the type but not the Bluetooth address.
            ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(device, "mPort"), "mAddress", address)
        }
        shadow.setAudioDevicesForAttributes(music, ImmutableList.of(device))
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

    @Test fun emptyFirstCallbackCanSettleIntoMusicWithoutAnotherNotification() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.start()
        media(false)
        shadow.setIsMusicActive(true)
        shadow.setActivePlaybackConfigurationsFor(listOf(music), false)
        settle()
        assertEquals(1, starts)
        assertTrue(controller.canTakeOver())
        media(true)
        settle()
        assertEquals(1, starts)
    }

    @Test fun staleMusicCallbackCannotTakeOverAfterUsageChanges() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.start()
        media(true)
        val alarm = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        shadow.setActivePlaybackConfigurationsFor(listOf(alarm), false)
        settle()
        assertEquals(0, starts)
        assertFalse(controller.canTakeOver())
    }

    @Test fun emptyConfigInAMidTrackBurstDoesNotRestartPlayback() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        media(true)
        controller.start()
        shadow.setActivePlaybackConfigurationsFor(emptyList(), true)
        media(true)
        settle()
        assertEquals(0, starts)
        assertTrue(controller.canTakeOver())
    }

    @Test fun untypedMediaCanTakeOverButVoiceAndNotificationsCannot() {
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.start()
        shadow.setIsMusicActive(true)
        fun play(usage: Int, type: Int) {
            val stream = AudioAttributes.Builder().setUsage(usage).setContentType(type).build()
            shadow.setActivePlaybackConfigurationsFor(listOf(stream), true)
            settle()
        }
        play(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SPEECH)
        play(AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.CONTENT_TYPE_UNKNOWN)
        assertEquals(0, starts)
        play(AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_UNKNOWN)
        assertEquals(1, starts)
    }

    private fun reinsertBeforeAudioReroutes() {
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        controller.removed(owner)
        controller.removed(owner)
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size) // One pause key down/up pair.
        media(false)
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.inserted(owner)
    }

    @Test fun delayedAudioRouteResumesOnceEvenWithoutAProfileChange() {
        reinsertBeforeAudioReroutes()
        repeat(3) { settle() }
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        controller.routeReady(owner)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun manualPlaybackFollowedByStopCancelsThePendingResume() {
        reinsertBeforeAudioReroutes()
        media(true)
        media(false)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun routeThatAppearsAfterTheWaitingWindowCannotResumeMusic() {
        reinsertBeforeAudioReroutes()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        controller.routeReady(owner)
        settle()
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun resumingWaitsForTheOriginalRouteAndCannotSurviveDisconnect() {
        reinsertBeforeAudioReroutes()
        controller.routeReady(owner)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AA:BB:CC:DD:EE:FF")
        settle()
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
        controller.release(owner.address)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        controller.inserted(owner.copy(session = 2L))
        controller.routeReady(owner)
        settle()
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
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
