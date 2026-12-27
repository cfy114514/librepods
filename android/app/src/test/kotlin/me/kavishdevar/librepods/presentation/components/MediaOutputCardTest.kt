package me.kavishdevar.librepods.presentation.components

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.google.common.collect.ImmutableList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.*
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.utils.MediaOutputReadingTest.TestAudio
import me.kavishdevar.librepods.utils.musicAttributes
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w380dp-h840dp-hdpi", shadows = [TestAudio::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaOutputCardTest : ComposeScreenTest() {
    private fun awaitLabel(label: Int) {
        val matcher = hasText(host.get().getString(label))
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theLiveCardReadsMediaOffMainOnlyOnTapAndDropsTheResultWhenTheServiceChanges() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(BLUETOOTH_CONNECT)
        shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setState(BluetoothAdapter.STATE_ON)
        val audio = Shadow.extract<TestAudio>(app.getSystemService(AudioManager::class.java))
        val thread = AtomicReference<Thread>()
        audio.onRead = { thread.set(Thread.currentThread()) }
        val speaker = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER).build()
        audio.setAudioDevicesForAttributes(musicAttributes(), ImmutableList.of(speaker))
        val address = "AA:BB:CC:DD:EE:01"
        val bound = mutableLongStateOf(1L)
        val samples = AtomicInteger()
        val observed = SystemClock.elapsedRealtime()
        render {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ObservedConnectionHealthCard(address, 7L, bound.longValue, readService = {
                    samples.incrementAndGet()
                    ConnectionHealthSnapshot(
                        address, 1L, HealthServiceState.STARTED, SystemClock.elapsedRealtime(),
                        mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, observed))
                    )
                })
            }
        }
        awaitLabel(R.string.connection_health_connected)
        assertTrue(samples.get() > 0)
        assertEquals(0, audio.reads)
        row(R.string.media_output_check).performScrollTo().performClick()
        awaitLabel(R.string.media_output_phone)
        row(R.string.media_output_phone).performScrollTo().assertIsDisplayed()
        assertNotSame(Looper.getMainLooper().thread, thread.get())
        snapshot("output-live")
        val before = samples.get()
        row(R.string.connection_health_refresh).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5_000) { samples.get() > before }
        row(R.string.media_output_phone).assertExists()
        compose.runOnIdle { bound.longValue++ }
        awaitLabel(R.string.connection_health_connected)
        row(R.string.media_output_phone).assertDoesNotExist()
        assertEquals(1, audio.reads)
        assertTrue(audio.dispatchedMediaKeyEvents.isEmpty())
    }
}
