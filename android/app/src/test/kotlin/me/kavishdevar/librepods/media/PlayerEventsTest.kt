package me.kavishdevar.librepods.media

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.app.Application
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import java.time.Duration
import com.google.common.collect.ImmutableList
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.utils.musicAttributes
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class PlayerEventsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val system = shadowOf(audio)
    private val address = "AE:01:02:03:04:55"
    private val music = musicAttributes()

    private fun output(type: Int, name: String = address, sink: Boolean = true, id: Int = 5): AudioDeviceInfo {
        val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        // Robolectric's builder leaves the role at ROLE_NONE. Supply the
        // public device's port identity and direction like a real route.
        val port = ReflectionHelpers.getField<Any>(device, "mPort")
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(port, "mHandle"), "mId", id)
        assertEquals(id, device.id)
        ReflectionHelpers.setField(port, "mAddress", name)
        ReflectionHelpers.setField(port, "mRole", if (sink) 2 else 1)
        assertEquals(sink, device.isSink)
        return device
    }
    private fun route(vararg outputs: AudioDeviceInfo) =
        system.setAudioDevicesForAttributes(music, ImmutableList.copyOf(outputs))

    @Before fun ready() {
        shadowOf(context).grantPermissions(BLUETOOTH_CONNECT)
        route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        system.setIsMusicActive(true)
        system.setActivePlaybackConfigurationsFor(listOf(music), false)
    }

    private val owner = AudioOwner(MacAddress(address), 56)
    private val main = Handler(Looper.getMainLooper())
    private val events = mutableListOf<String>()
    private val reports = mutableListOf<MediaStatus>()
    private var present = true
    private var busy = false
    private val curve = MediaCurve.flat.setBalance(7)
    private val open = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
        .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 42)
        .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, "example.player")
    private inner class TestEffect : MediaEffect {
        override fun controlled() = true
        override fun update(curve: MediaCurve) { events += "balance ${curve.balance}" }
        override fun release() { events += "stop" }
    }

    private val runtime = MediaAssist(context, { present && it == owner }, { busy }, { id, _ ->
        events += "start $id"
        TestEffect()
    }, main)

    private fun idle(ms: Long = 0L) = shadowOf(main.looper).idleFor(Duration.ofMillis(ms))
    private fun start() {
        runtime.start(owner, curve) { reports.add(it) }
        idle()
        assertEquals(MediaStatus.NEED_PLAYER, reports.last())
        context.sendBroadcast(open)
        idle()
        assertEquals(MediaStatus.ACTIVE, reports.last())
    }

    @After fun cleanup() {
        runtime.close()
        idle()
    }

    @Test fun missingOutputCallbacksAreCaughtAndPausedSessionsDoNotPoll() {
        start()
        route(output(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        idle(1000)
        assertEquals(MediaStatus.WRONG_ROUTE, reports.last())
        assertEquals(listOf("start 42", "stop"), events)
        route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        idle(2500)
        assertEquals(MediaStatus.ACTIVE, reports.last())
        system.setIsMusicActive(false)
        system.setActivePlaybackConfigurationsFor(emptyList(), true)
        idle()
        assertEquals(MediaStatus.WAITING, reports.last())
        // No callbacks. The inactive session must not poll itself back to life.
        system.setIsMusicActive(true)
        system.setActivePlaybackConfigurationsFor(listOf(music), false)
        idle(25_000)
        assertEquals(MediaStatus.WAITING, reports.last())
        assertEquals(listOf("start 42", "stop", "start 42", "stop"), events)
        runtime.checkPlayback()
        idle()
        assertEquals(MediaStatus.ACTIVE, reports.last())
    }

    @Test fun noListenerBeforeOptInOrAfterStopAndNoWorkForAStalePair() {
        fun count() = shadowOf(context).getReceiversForIntent(open).size
        val before = count()
        runtime.start(owner, curve) { reports.add(it) }
        runtime.stop()
        idle()
        assertEquals(before, count())
        assertTrue(reports.isEmpty())
        start()
        assertEquals(before + 1, count())
        repeat(100) { runtime.edit(curve.setBalance(it % 40 + 1)) }
        idle(44)
        assertEquals(listOf("start 42"), events)
        idle(1)
        assertEquals(listOf("start 42", "balance 20"), events)
        busy = true
        runtime.checkPlayback()
        idle()
        assertEquals(MediaStatus.SUSPENDED, reports.last())
        busy = false
        runtime.checkPlayback()
        idle()
        assertEquals(MediaStatus.ACTIVE, reports.last())
        runtime.edit(curve)
        present = false
        idle(45)
        assertEquals(before, count())
        val expected = listOf("start 42", "balance 20", "stop", "start 42", "stop")
        assertEquals(expected, events)
        context.sendBroadcast(open)
        runtime.checkPlayback()
        idle(30_000)
        assertEquals(expected, events)
    }

    @Test fun aNoisyDisconnectCannotReattachFromAStalePlatformRoute() {
        start()
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        idle(6_000)
        runtime.checkPlayback()
        idle()
        assertEquals(listOf("start 42", "stop"), events)
        assertEquals(MediaStatus.NEED_PLAYER, reports.last())
    }

    @Test fun removingAnUnrelatedPairDoesNotRestartTheEffect() {
        val another = output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "AE:01:02:03:04:56", id = 8)
        system.addOutputDevice(another, false)
        start()
        system.removeOutputDevice(another, true)
        idle(1_500)
        assertEquals(listOf("start 42"), events)
    }

    @Test fun aRemovedOutputStaysBlockedWithoutNoisyEvenIfTheRouteStillMatches() {
        val target = output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        system.addOutputDevice(target, false)
        start()
        system.removeOutputDevice(target, true)
        idle(5_000)
        runtime.checkPlayback()
        idle()
        assertEquals(listOf("start 42", "stop"), events)
        assertEquals(MediaStatus.WRONG_ROUTE, reports.last())
        system.addOutputDevice(target, true)
        idle()
        assertEquals(listOf("start 42", "stop", "start 42"), events)
    }

    @Test fun aPlaybackConfigurationCanArriveJustBeforeTheMusicFlag() {
        system.setIsMusicActive(false)
        runtime.start(owner, curve) { reports.add(it) }
        idle()
        context.sendBroadcast(open)
        idle(100)
        assertEquals(MediaStatus.WAITING, reports.last())
        system.setIsMusicActive(true)
        idle(300)
        assertEquals(MediaStatus.ACTIVE, reports.last())
        busy = true
        runtime.checkPlayback()
        idle()
        busy = false
        system.setIsMusicActive(false)
        runtime.checkPlayback()
        idle(750)
        system.setIsMusicActive(true)
        idle(20_000)
        assertEquals(MediaStatus.WAITING, reports.last())
        assertEquals(listOf("start 42", "stop"), events)
    }

    @Test fun aLateCloseOrSpeechAnnouncementCannotRemoveTheNewOwnerOfAnId() {
        val sessions = MediaSessions(context.packageName)
        val other = Intent(open).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, "second")
        assertTrue(sessions.event(open, null))
        assertTrue(sessions.event(other, "second"))
        val current = sessions.player
        val close = Intent(open).setAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        assertFalse(sessions.event(close, null))
        assertFalse(sessions.event(Intent(open).putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_VOICE), null))
        assertFalse(sessions.event(close.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, "second"), "first"))
        assertSame(current, sessions.player)
        assertTrue(sessions.event(close, "second"))
    }

    @Test fun stoppingAnActiveSessionRejectsQueuedActivityEvenOnAFastRestart() {
        start()
        runtime.edit(curve.setBalance(9))
        runtime.stop()
        runtime.start(owner, curve) { reports.add(it) }
        idle(200)
        assertEquals(MediaStatus.NEED_PLAYER, reports.last())
        assertEquals(listOf("start 42", "stop"), events)
        context.sendBroadcast(open)
        idle()
        runtime.stop()
        runtime.stop()
        idle(60_000)
        assertEquals(listOf("start 42", "stop", "start 42", "stop"), events)
    }

    @Test fun onlyOneConfirmedBluetoothOutputIsEligible() {
        fun allowed() = context.readPlayer(audio, music, address) { false }.routed
        assertTrue(allowed())
        route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, sink = false))
        assertFalse(allowed())
        route(output(AudioDeviceInfo.TYPE_BLE_HEADSET, address.lowercase()))
        assertTrue(allowed())
        route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP), output(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(allowed())
        for (type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_USB_HEADSET)) {
            route(output(type))
            assertFalse(allowed())
        }
        for (other in listOf("AE:01:02:03:04:56", "02:00:00:00:00:00", "")) {
            route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, other))
            assertFalse(allowed())
        }
        route()
        assertFalse(allowed())
        route(output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        shadowOf(context).denyPermissions(BLUETOOTH_CONNECT)
        assertFalse(allowed())
    }

    @Test fun rejectSpeechAlarmsAndCallsEvenWhenAndroidReportsMusic() {
        fun read() = context.readPlayer(audio, music, address) { false }
        assertEquals(MediaPlayback(true, false, true), read())
        assertTrue(context.readPlayer(audio, music, address) { true }.interrupted)
        system.setActivePlaybackConfigurationsFor(listOf(music, music), false)
        assertTrue(read().multiple)
        for ((usage, kind) in listOf(
            AudioAttributes.USAGE_ALARM to AudioAttributes.CONTENT_TYPE_MUSIC,
            AudioAttributes.USAGE_MEDIA to AudioAttributes.CONTENT_TYPE_SPEECH,
            AudioAttributes.USAGE_VOICE_COMMUNICATION to AudioAttributes.CONTENT_TYPE_SPEECH)) {
            val other = AudioAttributes.Builder().setUsage(usage).setContentType(kind).build()
            system.setActivePlaybackConfigurationsFor(listOf(other), false)
            assertTrue(read().interrupted)
        }
        system.setActivePlaybackConfigurationsFor(emptyList(), false)
        assertFalse(read().playing)
    }

    @Test fun announcementContentAndIdentityAreCheckedBeforeTrackingASession() {
        val sessions = MediaSessions(context.packageName)
        val open = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 42)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, "example.player")
        assertFalse(sessions.event(open, "other"))
        assertFalse(sessions.event(Intent(open).putExtra(AudioEffect.EXTRA_CONTENT_TYPE, "not audio"), null))
        assertFalse(sessions.event(open.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_VOICE), null))
        assertTrue(sessions.event(open.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MOVIE), null))
        assertEquals(42, sessions.player?.id)
        assertTrue(sessions.event(Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 42), null))
        assertNull(sessions.player)
    }
}
