package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.content.Context
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Adapter
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Profile
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.services.AudioLinks
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [Adapter::class])
class InitialAudioProfilesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val radio = Shadow.extract<Adapter>(adapter)
    private val address = MacAddress("00:11:22:33:44:55")
    private val device = adapter.getRemoteDevice(address.value)
    private val main = Looper.getMainLooper()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val links = AudioLinks(scope, { null }) { _, _ -> fail("unexpected link loss") }
    private val found = mutableListOf<String>()

    @After fun stop() = scope.cancel()

    private fun boot(): Map<Int, AudioProfileLifecycleTest.Binding> {
        links.start(app, adapter) {
            assertSame(main.thread, Thread.currentThread())
            found.add(it.address)
        }
        val bindings = List(2) { checkNotNull(radio.acquired.poll(5, SECONDS)) }.associateBy { it.profile }
        assertEquals(setOf(A2DP, HEADSET), bindings.keys)
        return bindings
    }

    private fun awaitClose(profile: Profile) {
        val closed = checkNotNull(radio.closed.poll(5, SECONDS))
        assertSame(profile, closed.proxy)
        shadowOf(main).idle()
    }

    @Test fun aWaitingStartupSnapshotCannotHoldTheServiceOrTheDiscoveryCallback() {
        for (binding in boot().values) {
            for (type in generateSequence(binding.listener.javaClass as Class<*>) { it.superclass }) {
                assertFalse(type.declaredFields.joinToString { it.type.simpleName }, type.declaredFields.any {
                    it.type == AudioLinks::class.java || Context::class.java.isAssignableFrom(it.type) ||
                        Function::class.java.isAssignableFrom(it.type)
                })
            }
        }
    }

    @Test fun queryAndBindingAreOffMainButDiscoveryIsPublishedOnMain() {
        val binding = boot().getValue(A2DP)
        var query: Thread? = null
        val proxy = Profile(connected = {
            query = Thread.currentThread()
            listOf(device, device)
        })
        binding.deliver(proxy)
        awaitClose(proxy)
        assertEquals(listOf(address.value), found)
        assertTrue(links.attached(address, A2DP))
        assertFalse(links.attached(address, HEADSET))
        assertNotSame(main.thread, query)
        assertNotSame(main.thread, binding.caller)
    }

    @Test fun neitherALateSnapshotNorAnEarlierGenerationCanUndoADisconnect() {
        val old = boot()
        val current = boot()
        links.changed(address, A2DP, STATE_DISCONNECTED)
        var queried = 0
        for (binding in listOf(old.getValue(HEADSET), current.getValue(A2DP))) {
            val proxy = Profile(connected = {
                queried++
                listOf(device)
            })
            binding.deliver(proxy)
            awaitClose(proxy)
        }
        assertEquals(1, queried)
        assertTrue(found.isEmpty())
        assertFalse(links.attached(address))
    }

    @Test fun resetWhileAQueryIsBlockedDropsItsResultAndReleasesTheProxy() {
        val binding = boot().getValue(A2DP)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val proxy = Profile(connected = {
            started.countDown()
            check(release.await(5, SECONDS))
            listOf(device)
        })
        try {
            binding.deliver(proxy)
            assertTrue(started.await(5, SECONDS))
            links.reset()
        } finally {
            release.countDown()
        }
        awaitClose(proxy)
        assertFalse(links.attached(address))
        assertTrue(found.isEmpty())
    }

    @Test fun aBroadcastDuringTheQueryWinsOverTheOlderStartupSnapshot() {
        val binding = boot().getValue(HEADSET)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val proxy = Profile(connected = {
            started.countDown()
            check(release.await(5, SECONDS))
            listOf(device)
        })
        try {
            binding.deliver(proxy)
            assertTrue(started.await(5, SECONDS))
            links.changed(address, HEADSET, STATE_DISCONNECTED)
            repeat(10) { binding.deliver(proxy) }
            assertTrue(radio.closed.isEmpty())
        } finally {
            release.countDown()
        }
        awaitClose(proxy)
        assertFalse(links.attached(address))
        assertTrue(found.isEmpty())
    }

    @Test fun stoppedServiceClosesALateProxyWithoutQueryingOrAnnouncing() {
        val binding = boot().getValue(HEADSET)
        scope.cancel()
        var queried = false
        val proxy = Profile(connected = {
            queried = true
            listOf(device)
        })
        binding.deliver(proxy)
        awaitClose(proxy)
        assertFalse(queried)
        assertTrue(found.isEmpty())
        assertFalse(links.attached(address))
    }

    @Test fun aRevokedPermissionClosesTheProxyWithoutReportingAnEmptySnapshotOrLoggingThePeer() {
        val binding = boot().getValue(A2DP)
        val proxy = Profile(connected = { throw SecurityException("No access to ${address.value}") })
        binding.deliver(proxy)
        awaitClose(proxy)
        assertTrue(found.isEmpty())
        assertEquals(listOf(address), links.seed(A2DP, listOf(address)))
        val messages = org.robolectric.shadows.ShadowLog.getLogsForTag("AudioProfileListener")
        assertTrue(messages.any { it.msg.contains("SecurityException") })
        assertTrue(messages.none { it.msg.contains(address.value) || it.throwable != null })
    }
}
