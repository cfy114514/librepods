package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.content.Context
import android.os.Looper
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AudioProfiles
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthProfileEvidence
import me.kavishdevar.librepods.data.HealthProfileState
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBluetoothAdapter
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [AudioProfileLifecycleTest.Adapter::class])
class AudioProfileLifecycleTest {
    data class Binding(val profile: Int, val listener: BluetoothProfile.ServiceListener, val caller: Thread) {
        fun deliver(proxy: Profile) = listener.onServiceConnected(profile, proxy)
    }

    data class Closed(val profile: Int, val proxy: BluetoothProfile, val caller: Thread)

    @Implements(BluetoothAdapter::class)
    class Adapter : ShadowBluetoothAdapter() {
        val acquired = LinkedBlockingQueue<Binding>()
        val closed = LinkedBlockingQueue<Closed>()

        @Implementation
        override fun getProfileProxy(context: Context, listener: BluetoothProfile.ServiceListener, profile: Int): Boolean {
            acquired.add(Binding(profile, listener, Thread.currentThread()))
            return true
        }

        @Implementation
        override fun closeProfileProxy(profile: Int, proxy: BluetoothProfile) {
            closed.add(Closed(profile, proxy, Thread.currentThread()))
        }
    }

    class Profile(
        private val connected: () -> List<BluetoothDevice> = { emptyList() },
        private val state: () -> Int = { BluetoothProfile.STATE_DISCONNECTED },
        private val acceptsDisconnect: Boolean = true,
        private val beforeDisconnect: () -> Unit = {}
    ) : BluetoothProfile {
        val actions = mutableListOf<String>()
        var thread: Thread? = null
        override fun getConnectedDevices(): List<BluetoothDevice> = connected()
        override fun getDevicesMatchingConnectionStates(states: IntArray): List<BluetoothDevice> = emptyList()
        override fun getConnectionState(device: BluetoothDevice) = state()

        @Suppress("unused")
        fun setConnectionPolicy(device: BluetoothDevice, policy: Int) = actions.add("policy $policy " + device.address)

        @Suppress("unused")
        fun connect(device: BluetoothDevice): Boolean {
            thread = Thread.currentThread()
            return actions.add("connect " + device.address)
        }

        @Suppress("unused")
        fun disconnect(device: BluetoothDevice): Boolean {
            beforeDisconnect()
            thread = Thread.currentThread()
            actions.add("disconnect " + device.address)
            return acceptsDisconnect
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val radio = Shadow.extract<Adapter>(adapter)
    private val address = "00:11:22:33:44:55"
    private val device = AppleDevice(app, adapter, adapter.getRemoteDevice(address), ConnectionState.CONNECTED)
    private val main = Looper.getMainLooper().thread
    private fun acquire() = checkNotNull(radio.acquired.poll(5, SECONDS))
    private fun closed() = checkNotNull(radio.closed.poll(5, SECONDS))

    @After fun stop() = device.aacp.stopMonitoring()

    @Test fun turningTheRadioOffRetiresEvenFreshHealthEvidence() {
        val connected = HealthProfileEvidence(HealthProfileState.CONNECTED, android.os.SystemClock.elapsedRealtime())
        device.aacp.profileChanged(HealthAudioProfile.MEDIA, connected)
        device.aacp.profileChanged(HealthAudioProfile.CALLS, connected)
        val before = device.aacp.healthSnapshot()
        assertEquals(2, before.profiles.size)
        assertTrue(before.profiles.values.all { it.state == HealthProfileState.CONNECTED })
        device.adapterOff()
        val after = device.aacp.healthSnapshot()
        assertTrue(after.profiles.toString(), after.profiles.isEmpty())
        assertTrue(after.selectionGeneration > before.selectionGeneration)
    }

    @Test fun waitingForTheFrameworkDoesNotRetainTheDeviceOrActions() {
        device.connectA2dp()
        val binding = acquire()
        val fields = binding.listener.javaClass.declaredFields
        assertFalse(fields.joinToString { it.type.simpleName }, fields.any {
            it.type == AudioProfiles::class.java || it.type == AppleDevice::class.java ||
                Context::class.java.isAssignableFrom(it.type)
        })
    }

    @Test fun profileBindingOperationsAndReleaseDoNotRunOnTheMainThread() {
        device.connectA2dp()
        val binding = acquire()
        val proxy = Profile()
        binding.deliver(proxy)
        val released = closed()
        assertSame(proxy, released.proxy)
        assertEquals(A2DP, released.profile)
        assertEquals(listOf("connect $address"), proxy.actions)
        assertNotSame("operation", main, proxy.thread)
        assertNotSame("close", main, released.caller)
        assertNotSame("bind", main, binding.caller)
    }

    @Test fun repeatedDeliveryDoesNotReleaseTheSameProfileTwice() {
        device.disconnectHeadset()
        val binding = acquire()
        val proxy = Profile()
        repeat(5) { binding.deliver(proxy) }
        val extra = Profile()
        binding.deliver(extra)
        val released = listOf(closed(), closed())
        assertTrue(released.all { it.profile == HEADSET })
        assertEquals(setOf(proxy, extra), released.map { it.proxy }.toSet())
        assertTrue(radio.closed.isEmpty())
        assertEquals(listOf("disconnect $address"), proxy.actions)
        assertTrue(extra.actions.isEmpty())
    }

    @Test fun aStaleOrRejectedAcquisitionOnlyReleasesItsOwnProxy() {
        device.connectHeadset()
        val stale = acquire()
        stale.listener.onServiceDisconnected(HEADSET)
        device.disconnectHeadset()
        val replacement = acquire()
        val old = Profile()
        stale.deliver(old)
        assertSame(old, closed().proxy)
        assertTrue(old.actions.isEmpty())
        val actual = Profile()
        replacement.deliver(actual)
        assertSame(actual, closed().proxy)
        assertEquals(listOf("disconnect $address"), actual.actions)
    }

    @Test fun retiredDeviceReleasesLateProxiesAndCannotRegisterAgain() {
        device.connectA2dp()
        val binding = acquire()
        device.aacp.stopMonitoring()
        repeat(1_000) { device.connectHeadset() }
        val orphan = Profile()
        binding.deliver(orphan)
        assertSame(orphan, closed().proxy)
        assertTrue(orphan.actions.isEmpty())
        assertTrue(radio.acquired.isEmpty())
    }

    @Test fun aNewerDisconnectOverridesAReconnectionEvenWhileTheSystemCallIsBlocked() {
        device.reconnectA2dp()
        val first = acquire()
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val blocking = Profile {
            started.countDown()
            check(resume.await(5, SECONDS))
        }
        try {
            first.deliver(blocking)
            assertTrue(started.await(5, SECONDS))
            repeat(500) { device.disconnectA2dp() }
            assertTrue(radio.acquired.isEmpty())
        } finally {
            resume.countDown()
        }
        assertSame(blocking, closed().proxy)
        val selected = Profile()
        acquire().deliver(selected)
        assertSame(selected, closed().proxy)
        assertEquals(listOf("disconnect $address"), selected.actions)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(501))
        assertNull("the original 500ms reconnect must not fire", radio.acquired.poll(200, MILLISECONDS))
    }

    @Test fun recordingRecoveryStillRestoresA2dpAfterTheGracePeriod() {
        device.reconnectA2dp()
        val first = Profile()
        acquire().deliver(first)
        assertSame(first, closed().proxy)
        assertEquals(listOf("disconnect $address"), first.actions)
        val mainLoop = shadowOf(Looper.getMainLooper())
        mainLoop.idleFor(Duration.ofMillis(499))
        assertTrue(radio.acquired.isEmpty())
        mainLoop.idleFor(Duration.ofMillis(1))
        val second = Profile()
        acquire().deliver(second)
        assertSame(second, closed().proxy)
        assertEquals(listOf("connect $address"), second.actions)
    }

    @Test fun delayedRequestsCollapseToTheLastOperationAndLinkLossInvalidatesIt() {
        repeat(500) {
            device.disconnectA2dp()
            device.connectA2dp()
        }
        val first = acquire()
        assertTrue(radio.acquired.isEmpty())
        val proxy = Profile()
        first.deliver(proxy)
        assertSame(proxy, closed().proxy)
        assertEquals(listOf("connect $address"), proxy.actions)
        device.connectHeadset()
        val second = acquire()
        device.linkLost()
        val stale = Profile()
        second.deliver(stale)
        assertSame(stale, closed().proxy)
        assertTrue(stale.actions.isEmpty())
    }
}
