package me.kavishdevar.librepods.utils

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.app.Application
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioDeviceInfo.*
import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import com.google.common.collect.ImmutableList
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [MediaOutputReadingTest.TestAudio::class])
class MediaOutputReadingTest {
    @Implements(AudioManager::class)
    class TestAudio : ShadowAudioManager() {
        var reads = 0
        var onRead: () -> Unit = {}
        var muteUnavailable = false

        @Implementation
        override fun getAudioDevicesForAttributes(attributes: AudioAttributes): List<AudioDeviceInfo> {
            reads++
            onRead()
            return super.getAudioDevicesForAttributes(attributes)
        }

        @Implementation
        override fun isStreamMute(stream: Int): Boolean {
            if (muteUnavailable) error("Unavailable")
            return super.isStreamMute(stream)
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(AudioManager::class.java)
    private val audio = Shadow.extract<TestAudio>(manager)
    private val pair = "AA:BB:CC:DD:EE:01"
    private val other = "AA:BB:CC:DD:EE:02"
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    @Before fun setup() {
        shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
        manager.setStreamVolume(STREAM_MUSIC, 5, 0)
    }

    private fun output(type: Int, address: String? = null): AudioDeviceInfo {
        val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        if (address != null) {
            ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(device, "mPort"), "mAddress", address)
        }
        return device
    }

    private fun route(vararg values: AudioDeviceInfo) =
        audio.setAudioDevicesForAttributes(music, ImmutableList.copyOf(values))

    private fun read() = readMediaOutput(app, pair)

    @Test fun reportsOnlyTheSelectedMusicDestinationAndNeverStartsPlaybackOrChangesVolume() {
        for (type in listOf(TYPE_BLUETOOTH_A2DP, TYPE_BLE_HEADSET)) {
            route(output(type, pair.lowercase()))
            assertEquals(MediaOutputReading(MediaDestination.THIS_PAIR), read())
            route(output(type, other))
            val result = read()
            assertEquals(MediaDestination.OTHER, result.destination)
            assertFalse(result.toString().contains(other))
        }
        route(output(TYPE_BUILTIN_SPEAKER))
        assertEquals(MediaDestination.PHONE, read().destination)
        route(output(TYPE_BUILTIN_EARPIECE))
        assertEquals(MediaDestination.PHONE, read().destination)
        route(output(TYPE_WIRED_HEADPHONES))
        assertEquals(MediaDestination.OTHER, read().destination)
        assertEquals(7, audio.reads)
        assertEquals(5, manager.getStreamVolume(STREAM_MUSIC))
        assertTrue(audio.dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun emptyAmbiguousCallOnlyAndRedactedDestinationsStayUnknown() {
        for (address in listOf("", "02:00:00:00:00:00", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF", "hidden")) {
            route(output(TYPE_BLUETOOTH_A2DP, address))
            assertEquals(MediaDestination.UNKNOWN, read().destination)
        }
        route()
        assertEquals(MediaDestination.UNKNOWN, read().destination)
        route(output(TYPE_BUILTIN_SPEAKER), output(TYPE_BLUETOOTH_A2DP, pair))
        assertEquals(MediaDestination.UNKNOWN, read().destination)
        route(output(TYPE_BLUETOOTH_SCO, pair))
        assertEquals(MediaDestination.UNKNOWN, read().destination)
    }

    @Test fun lostPermissionOrAnUnknownPeerRevealsNeitherTheDestinationNorAMuteFlag() {
        route(output(TYPE_BLUETOOTH_A2DP, pair))
        manager.setStreamVolume(STREAM_MUSIC, 0, 0)
        assertEquals(MediaOutputReading(), readMediaOutput(app, ""))
        assertEquals(MediaOutputReading(), readMediaOutput(app, "02:00:00:00:00:00"))
        shadowOf(app).denyPermissions(BLUETOOTH_CONNECT)
        assertEquals(MediaOutputReading(), read())
        assertEquals(0, audio.reads)

        shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
        audio.onRead = { shadowOf(app).denyPermissions(BLUETOOTH_CONNECT) }
        assertEquals(MediaOutputReading(), read())
        assertEquals(1, audio.reads)
    }

    @Test fun volumeAndRouteReadFailuresAreIndependent() {
        route(output(TYPE_BLUETOOTH_A2DP, pair))
        audio.setIsStreamMute(STREAM_MUSIC, true)
        assertEquals(MediaOutputReading(MediaDestination.THIS_PAIR, true), read())
        audio.setIsStreamMute(STREAM_MUSIC, false)
        manager.setStreamVolume(STREAM_MUSIC, 0, 0)
        assertEquals(MediaOutputReading(MediaDestination.THIS_PAIR, true), read())
        audio.onRead = { throw SecurityException("redacted") }
        assertEquals(MediaOutputReading(MediaDestination.UNKNOWN, true), read())
        audio.onRead = {}
        manager.setStreamVolume(STREAM_MUSIC, 4, 0)
        audio.muteUnavailable = true
        assertEquals(MediaOutputReading(MediaDestination.THIS_PAIR), read())
        manager.setStreamVolume(STREAM_MUSIC, 0, 0)
        assertEquals(MediaOutputReading(MediaDestination.THIS_PAIR, true), read())
    }
}
