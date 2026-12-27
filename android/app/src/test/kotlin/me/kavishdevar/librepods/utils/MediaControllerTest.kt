package me.kavishdevar.librepods.utils

import android.os.SystemClock
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.AppleSettings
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
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.util.ReflectionHelpers

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class MediaControllerTest {
    @Implements(AudioManager::class)
    class RecordingAudio : ShadowAudioManager() {
        val requests = mutableListOf<Triple<Int, Int, Int>>()
        val writes = mutableListOf<Int>()
        var ignoreChanges = false

        @Implementation
        override fun setStreamVolume(stream: Int, index: Int, flags: Int) {
            if (stream == AudioManager.STREAM_MUSIC) {
                writes += index
                if (ignoreChanges) return
            }
            super.setStreamVolume(stream, index, flags)
        }

        @Implementation
        override fun adjustStreamVolume(stream: Int, direction: Int, flags: Int) {
            // The default shadow copies the new volume to all streams. Capture
            // the actual stream, direction and flags at the Android API boundary.
            requests += Triple(stream, direction, flags)
            super.adjustStreamVolume(stream, direction, flags)
        }
    }
    private val audio = RuntimeEnvironment.getApplication().getSystemService(AudioManager::class.java)
    private val shadow = shadowOf(audio)
    private var starts = 0
    private var a2dpReady = true
    private val controller = MediaController(audio, { true }, mayResumeA2dp = { a2dpReady }) { starts++ }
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

    private fun lowerMusic(): ConversationRestore {
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0)
        controller.conversation(owner, 1, AppleSettings(conversationAwarenessVolume = 50f))
        assertNull(controller.volumeRestore.value)
        settle()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        return requireNotNull(controller.volumeRestore.value)
    }

    @Test fun manualRestoreNeedsTheSameVolumeAndDoesNotSendMediaKeys() {
        val request = lowerMusic()
        controller.restoreConversationVolume(request)
        assertNull(controller.volumeRestore.value)
        controller.restoreConversationVolume(request)
        settle()
        assertEquals(10, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
        controller.conversation(owner, 3, AppleSettings())
        val next = lowerMusic()
        controller.restoreConversationVolume(request)
        settle()
        assertSame(next, controller.volumeRestore.value)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 7, 0)
        controller.restoreConversationVolume(next)
        settle()
        assertEquals(7, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertNull(controller.volumeRestore.value)
    }

    @Test fun losingTheProfileDuringARestoreCancelsAllRemainingSteps() {
        controller.restoreConversationVolume(lowerMusic())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        // AudioManager still reports the previous A2DP route.
        a2dpReady = false
        settle()
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        a2dpReady = true
        controller.conversation(owner, 3, AppleSettings())
        settle()
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun neitherSpeechEndNorCallInterruptionRestoresToAStaleProfile() {
        lowerMusic()
        a2dpReady = false
        controller.conversation(owner, 3, AppleSettings())
        settle()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        a2dpReady = true
        lowerMusic()
        a2dpReady = false
        controller.phoneCallChanged(true)
        settle()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertNull(controller.volumeRestore.value)
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun profileLossAndSpeakerChangesRejectTheRestore() {
        val first = lowerMusic()
        a2dpReady = false
        controller.restoreConversationVolume(first)
        settle()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertNull(controller.volumeRestore.value)
        a2dpReady = true
        controller.conversation(owner, 3, AppleSettings())
        val next = lowerMusic()
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.restoreConversationVolume(next)
        settle()
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertNull(controller.volumeRestore.value)
    }

    @Test
    @Config(shadows = [RecordingAudio::class])
    fun ignoredVolumeChangesProduceOnlyASessionWarningAndAConfirmedStepClearsIt() {
        val output = shadow as RecordingAudio
        val settings = AppleSettings(conversationAwarenessVolume = 50f)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0)
        output.writes.clear()
        output.ignoreChanges = true
        controller.conversation(owner, 1, settings)
        settle()
        assertEquals(listOf(9), output.writes)
        assertEquals(10, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(owner, controller.unconfirmedVolume.value)
        controller.conversation(owner, 3, settings)
        controller.release(MacAddress("01:02:03:04:05:07"))
        assertEquals(owner, controller.unconfirmedVolume.value)
        output.ignoreChanges = false
        controller.conversation(owner, 1, settings)
        settle()
        assertNull(controller.unconfirmedVolume.value)
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        output.ignoreChanges = true
        controller.conversation(owner, 3, settings)
        settle()
        assertEquals(owner, controller.unconfirmedVolume.value)
        controller.release(owner.address)
        assertNull(controller.unconfirmedVolume.value)
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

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

    @Test fun configuredHoldsDispatchOneCompleteKeyAndLeaveOtherShortcutsAlone() {
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        val keys = mapOf(
            StemAction.PLAY_PAUSE to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            StemAction.PREVIOUS_TRACK to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            StemAction.NEXT_TRACK to KeyEvent.KEYCODE_MEDIA_NEXT
        )
        for (action in StemAction.entries) {
            if (action.isVolume) continue // Stream adjustments are covered separately.
            assertEquals(action in keys, controller.stem(owner, action, SystemClock.elapsedRealtime()) { true })
        }
        val expected = StemAction.entries.mapNotNull(keys::get).flatMap { key ->
            listOf(key to KeyEvent.ACTION_DOWN, key to KeyEvent.ACTION_UP)
        }
        assertEquals(expected, shadow.dispatchedMediaKeyEvents.map { it.keyCode to it.action })
    }

    @Test
    @Config(shadows = [RecordingAudio::class])
    fun onePressChangesOnlyMusicByOneStepAndRejectsDuplicateReports() {
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        fun change(action: StemAction) = controller.stem(owner, action, SystemClock.elapsedRealtime()) { true }
        assertTrue(change(StemAction.VOLUME_UP))
        assertFalse(change(StemAction.VOLUME_UP))
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        settle()
        assertTrue(change(StemAction.VOLUME_DOWN))
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertEquals(listOf(
            Triple(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI),
            Triple(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        ), (shadow as RecordingAudio).requests)
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun oneVolumeStepCannotBeRedirectedToASpeakerAnotherDeviceOrACall() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        fun send(age: Long = 0, valid: Boolean = true) =
            controller.stem(owner, StemAction.VOLUME_UP, SystemClock.elapsedRealtime() - age) { valid }
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AA:BB:CC:DD:EE:FF")
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        assertFalse(send(1_001))
        assertFalse(send(-1))
        assertFalse(send(valid = false))
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        assertFalse(send())
        audio.mode = AudioManager.MODE_NORMAL
        controller.phoneCallChanged(true)
        assertFalse(send())
        assertEquals(5, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun aVolumePressDoesNotCancelEarResume() {
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 8, 0)
        media(true)
        controller.removed(owner)
        media(false)
        assertTrue(controller.stem(owner, StemAction.VOLUME_DOWN, SystemClock.elapsedRealtime()) { true })
        assertEquals(7, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        controller.inserted(owner)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun headsetModeIsOneDeliberateLongPressWithoutASecondAssistantRequest() {
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        var unlocked = false
        val headset = MediaController(audio, { true }, interactiveUnlocked = { unlocked }) { starts++ }
        fun send(age: Long = 0, valid: Boolean = true) =
            headset.stem(owner, StemAction.HEADSET_ASSISTANT, SystemClock.elapsedRealtime() - age) { valid }
        try {
            assertFalse(send())
            unlocked = true
            for (mode in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE)) {
                audio.mode = mode
                assertFalse(send())
            }
            audio.mode = AudioManager.MODE_NORMAL
            assertFalse(send(valid = false))
            assertFalse(send(1_001))
            route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            assertFalse(send())
            route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
            assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
            assertTrue(send())
            assertFalse(send())
            val events = shadow.dispatchedMediaKeyEvents
            assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
            assertTrue(events.all { it.keyCode == KeyEvent.KEYCODE_HEADSETHOOK && !it.isCanceled })
            assertEquals(1, events.map { it.downTime }.distinct().size)
            assertEquals(listOf(0, 1, 0), events.map { it.repeatCount })
            assertEquals(listOf(false, true, false), events.map { it.isLongPress })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue(send())
            assertEquals(6, shadow.dispatchedMediaKeyEvents.size)
        } finally {
            headset.close()
        }
    }

    @Test fun foregroundMotionRequiresTheSameUnlockedMediaRouteAtActivationAndPlayback() {
        var unlocked = false
        var selected = true
        val player = MediaController(audio, { it == owner }, interactiveUnlocked = { unlocked }) { starts++ }
        fun send(action: StemAction = StemAction.NEXT_TRACK, age: Long = 0) =
            player.headMedia(owner, action, SystemClock.elapsedRealtime() - age) { selected }
        try {
            route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
            assertFalse(player.canStartHeadMedia(owner))
            unlocked = true
            assertTrue(player.canStartHeadMedia(owner))
            assertFalse(send(StemAction.HEADSET_ASSISTANT))
            assertFalse(send(StemAction.DIGITAL_ASSISTANT))
            assertFalse(send(StemAction.CUSTOM_SHORTCUT))
            assertFalse(send(age = 1001))
            selected = false
            assertFalse(send())
            selected = true
            unlocked = false
            assertFalse(send())
            unlocked = true
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            assertFalse(player.canStartHeadMedia(owner))
            assertFalse(send())
            audio.mode = AudioManager.MODE_NORMAL
            route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            assertFalse(player.canStartHeadMedia(owner))
            assertFalse(send())
            route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "01:02:03:04:05:99")
            assertFalse(send())
            route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
            assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
            assertTrue(send())
            val events = shadow.dispatchedMediaKeyEvents
            assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
            assertTrue(events.all { it.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT })
        } finally {
            player.close()
        }
    }

    @Test fun rejectedHeadsetRepeatReleasesWithACancelledUpEvent() {
        val sent = mutableListOf<KeyEvent>()
        assertThrows(SecurityException::class.java) {
            dispatchMediaPress(KeyEvent.KEYCODE_HEADSETHOOK) {
                if (it.isLongPress) throw SecurityException("handler unavailable")
                sent += it
            }
        }
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), sent.map { it.action })
        assertTrue(sent.last().isCanceled)
    }

    @Test fun staleCallAndOtherRoutesNeverReceiveControls() {
        fun send(age: Long = 0, valid: Boolean = true) =
            controller.stem(owner, StemAction.PLAY_PAUSE, SystemClock.elapsedRealtime() - age) { valid }
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "01:02:03:04:05:99")
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        assertFalse(send(1_001))
        assertFalse(send(-1))
        assertFalse(send(valid = false))
        for (mode in listOf(AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_IN_CALL, AudioManager.MODE_RINGTONE)) {
            audio.mode = mode
            assertFalse(send())
        }
        audio.mode = AudioManager.MODE_NORMAL
        controller.close()
        assertFalse(send())
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun explicitHoldCancelsAutomaticPlaybackOnReturn() {
        reinsertBeforeAudioReroutes()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        assertTrue(controller.stem(owner, StemAction.NEXT_TRACK, SystemClock.elapsedRealtime()) { true })
        controller.routeReady(owner)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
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

    @Test fun aStaleMediaDeviceCannotResumeBeforeTheBluetoothProfileReconnects() {
        reinsertBeforeAudioReroutes()
        a2dpReady = false
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        repeat(6) { settle() }
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
        a2dpReady = true
        controller.routeReady(owner)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun aMissingProfileDoesNotExtendTheInsertionDeadline() {
        reinsertBeforeAudioReroutes()
        a2dpReady = false
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8_001))
        a2dpReady = true
        controller.routeReady(owner)
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun classicProfileAvailabilityDoesNotBlockLeAudio() {
        reinsertBeforeAudioReroutes()
        a2dpReady = false
        route(AudioDeviceInfo.TYPE_BLE_HEADSET, owner.address.value)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun verifiedHandoffPausesMediaAndDoesNotImmediatelyTakeItBack() {
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        controller.start()
        media(true)
        settle()
        assertTrue(controller.handoff(owner, SystemClock.elapsedRealtime()) { true })
        val events = shadow.dispatchedMediaKeyEvents
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), events.map { it.action })
        assertTrue(events.all { it.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE })
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        media(false)
        media(true)
        repeat(6) { settle() }
        assertEquals(0, starts)
        assertFalse(controller.canTakeOver())
        media(false)
        repeat(3) { settle() }
        media(true)
        settle()
        assertEquals(1, starts)
    }

    @Test fun noHandoffKeyForCallsStaleReportsUnrelatedRoutesOrOldSessions() {
        controller.start()
        media(true)
        settle()
        fun send(age: Long = 0, valid: Boolean = true) =
            controller.handoff(owner, SystemClock.elapsedRealtime() - age) { valid }
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "01:02:03:04:05:99")
        assertFalse(send())
        route(AudioDeviceInfo.TYPE_BLE_HEADSET, owner.address.value)
        assertFalse(send(1_001))
        assertFalse(send(-1))
        assertFalse(send(valid = false))
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        assertFalse(send())
        audio.mode = AudioManager.MODE_NORMAL
        controller.phoneCallChanged(true)
        assertFalse(send())
        controller.phoneCallChanged(false)
        assertFalse(send())
        settle()
        media(false)
        assertFalse(send())
        media(true)
        controller.close()
        assertFalse(send())
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun stalePlaybackCallbackCannotPauseSpeechOrAnotherSound() {
        route(AudioDeviceInfo.TYPE_BLE_HEADSET, owner.address.value)
        controller.start()
        media(true)
        settle()
        val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        shadow.setActivePlaybackConfigurationsFor(listOf(speech), false)
        assertFalse(controller.handoff(owner, SystemClock.elapsedRealtime()) { true })
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
        shadow.setActivePlaybackConfigurationsFor(listOf(music), false)
        assertTrue(controller.handoff(owner, SystemClock.elapsedRealtime()) { true })
    }

    @Test fun losingOwnershipWhileWaitingForTheRouteCancelsAutomaticResume() {
        reinsertBeforeAudioReroutes()
        assertFalse(controller.handoff(owner, SystemClock.elapsedRealtime()) { true })
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        controller.routeReady(owner)
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun handoffOfAnotherPairCannotCancelTheOriginalResume() {
        reinsertBeforeAudioReroutes()
        val other = owner.copy(address = MacAddress("01:02:03:04:05:99"))
        assertFalse(controller.handoff(other, SystemClock.elapsedRealtime()) { true })
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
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

    @Test fun aConversationCannotResumeMediaAfterTheProfileDisappears() {
        val pause = AppleSettings(conversationAwarenessPauseMusicEnabled = true)
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        controller.conversation(owner, 2, pause)
        media(false)
        a2dpReady = false
        controller.conversation(owner, 3, pause)
        a2dpReady = true
        controller.routeReady(owner)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun conversationEndsAtLevelThreeWithoutWaitingForANoiseModeChange() {
        val pause = AppleSettings(conversationAwarenessPauseMusicEnabled = true)
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        controller.conversation(owner, 2, pause)
        media(false)
        controller.conversation(owner, 3, pause)
        controller.conversation(owner, 9, pause)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
        media(true)
        controller.conversation(owner, 3, pause)
        assertEquals(4, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun reinsertedWhileSpeakingWaitsForBothTheEndAndTheOriginalRoute() {
        val pause = AppleSettings(conversationAwarenessPauseMusicEnabled = true)
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        controller.conversation(owner, 1, pause)
        media(false)
        controller.removed(owner)
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        controller.inserted(owner)
        settle()
        controller.conversation(owner, 7, pause)
        settle()
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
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

    @Test fun anIncomingCallCannotPlayMusicOnTheReappearingRoute() {
        reinsertBeforeAudioReroutes()
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        audio.mode = AudioManager.MODE_NORMAL
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun ringingCancelsAnEarlierEarPauseEvenIfTheCallEndsBeforeTheRouteReturns() {
        reinsertBeforeAudioReroutes()
        audio.mode = AudioManager.MODE_RINGTONE
        settle()
        audio.mode = AudioManager.MODE_NORMAL
        settle()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        settle()
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE),
            shadow.dispatchedMediaKeyEvents.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
    }

    @Test fun conversationOrRemovalDuringACallDoesNotSendAnyMediaKey() {
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        media(true)
        audio.mode = AudioManager.MODE_IN_CALL
        val pause = AppleSettings(conversationAwarenessPauseMusicEnabled = true)
        controller.conversation(owner, 1, pause)
        controller.removed(owner)
        media(false)
        controller.inserted(owner)
        controller.conversation(owner, 8, pause)
        assertTrue(shadow.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun telephonyAndAudioModeMustBothEndBeforeNewMediaKeysAreAllowed() {
        controller.start()
        route(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, owner.address.value)
        controller.phoneCallChanged(true)
        val earlier = SystemClock.elapsedRealtime()
        fun next(at: Long = SystemClock.elapsedRealtime()) =
            controller.stem(owner, StemAction.NEXT_TRACK, at) { true }
        assertFalse(next())
        audio.mode = AudioManager.MODE_IN_CALL
        settle()
        controller.phoneCallChanged(false)
        assertTrue(controller.callActive.value)
        audio.mode = AudioManager.MODE_NORMAL
        settle()
        assertFalse(controller.callActive.value)
        assertFalse(next(earlier))
        assertTrue(next())
        assertEquals(2, shadow.dispatchedMediaKeyEvents.size)
    }

    @Test fun speakerMusicDuringRingingCannotClaimTheHeadphones() {
        controller.start()
        route(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        media(true)
        controller.phoneCallChanged(true)
        settle()
        assertFalse(controller.canTakeOver())
        controller.phoneCallChanged(false)
        settle()
        assertEquals(0, starts)
        media(false)
        settle()
        media(true)
        settle()
        assertEquals(1, starts)
    }

    @Test fun closedControllerStopsReceivingAudioModeChanges() {
        controller.start()
        controller.start()
        controller.close()
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        settle()
        assertFalse(controller.callActive.value)
        controller.phoneCallChanged(true)
        assertFalse(controller.callActive.value)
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
