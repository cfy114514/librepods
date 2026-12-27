package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Adapter
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Profile
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.HealthPlatformEvidence
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.connectionHealthReport
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.screens.settings.SupportReport
import me.kavishdevar.librepods.presentation.screens.settings.supportDevice
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.services.AudioLinks
import me.kavishdevar.librepods.services.AudioCheckStatus
import me.kavishdevar.librepods.services.ControlReport
import me.kavishdevar.librepods.services.bondedAudio
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [Adapter::class])
class InitialAudioProfilesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val radio = Shadow.extract<Adapter>(adapter)
    private val address = MacAddress("00:11:22:33:44:55")
    private val device = adapter.getRemoteDevice(address.value)
    private val main = Looper.getMainLooper()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var published: AppleDevice? = null
    private val links = AudioLinks(
        scope, { null }, SystemClock::elapsedRealtime,
        observed = { mac, profile, evidence ->
            assertSame(main.thread, Thread.currentThread())
            published?.takeIf { it.macAddress == mac }?.aacp?.profileChanged(profile, evidence)
        }
    ) { _, _ -> fail("unexpected link loss") }
    private val found = mutableListOf<String>()

    @After fun stop() {
        scope.cancel()
        published?.aacp?.stopMonitoring()
    }

    private fun publish() {
        published = AppleDevice(app, adapter, device, ConnectionState.DISCONNECTED)
        links.reportConnections(address)
    }

    private fun health(kind: HealthRowKind): HealthStatus {
        val now = SystemClock.elapsedRealtime()
        return connectionHealthReport(address.value, checkNotNull(published).aacp.healthSnapshot(),
            HealthPlatformEvidence(now, bluetoothPermission = true, bluetoothEnabled = true), now
        ).rows.single { it.kind == kind }.status
    }

    @Test fun onlyFlappingCallAudioAppearsInTheSupportPreviewWithoutAnExtraBluetoothQuery() {
        publish()
        val peer = requireNotNull(published)
        fun preview(): String {
            val now = SystemClock.elapsedRealtime()
            val sample = supportDevice(
                peer.metadata.value, peer.connectionState.value, address.value, peer.aacp.healthSnapshot(),
                HealthPlatformEvidence(now, bluetoothPermission = true, bluetoothEnabled = true), now
            )
            return SupportReport(37, true, true, true, HealthBackgroundPolicy.UNRESTRICTED,
                true, null, LoadStatus.READY, listOf(sample)).text()
        }
        links.changed(address, A2DP, STATE_CONNECTED)
        links.changed(address, HEADSET, STATE_CONNECTED)
        repeat(3) {
            shadowOf(main).idleFor(10, SECONDS)
            repeat(100) { links.changed(address, HEADSET, STATE_DISCONNECTED) }
            links.changed(address, HEADSET, STATE_CONNECTING)
            assertFalse(preview().contains("repeated_reconnects"))
            shadowOf(main).idleFor(1, SECONDS)
            repeat(100) { links.changed(address, HEADSET, STATE_CONNECTED) }
        }
        val text = preview()
        assertEquals(listOf("calls.repeated_reconnects=true"),
            text.lines().filter { "repeated_reconnects" in it })
        assertTrue("media=CONNECTED" in text && "calls=CONNECTED" in text)
        assertFalse(address.value in text)
        shadowOf(main).idleFor(98, SECONDS)
        assertFalse(preview().contains("repeated_reconnects"))
        assertTrue(radio.acquired.isEmpty())
    }

    @Test fun knownDeviceConsumesOnlyPositiveEvidenceFromTheTwoExistingQueries() {
        val bindings = boot()
        publish()
        val media = Profile(connected = { listOf(device) })
        val calls = Profile()
        bindings.getValue(A2DP).deliver(media)
        awaitClose(media)
        bindings.getValue(HEADSET).deliver(calls)
        awaitClose(calls)
        assertEquals(HealthStatus.CONNECTED, health(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.UNKNOWN, health(HealthRowKind.CALLS))
        assertEquals(HealthStatus.UNKNOWN, health(HealthRowKind.CONTROL))
        links.changed(address, A2DP, STATE_DISCONNECTED)
        assertEquals(HealthStatus.DISCONNECTED, health(HealthRowKind.MEDIA))
        assertTrue(radio.acquired.isEmpty())
    }

    @Test fun aSlowReadAndLateDiscoveryDoNotTurnAStaleConnectionIntoAFreshOne() {
        val binding = boot().getValue(HEADSET)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = Profile(connected = {
            started.countDown()
            check(release.await(5, SECONDS))
            listOf(device)
        })
        try {
            binding.deliver(calls)
            assertTrue(started.await(5, SECONDS))
            shadowOf(main).idleFor(80, SECONDS)
        } finally {
            release.countDown()
        }
        awaitClose(calls)
        shadowOf(main).idleFor(41, SECONDS)
        publish()
        assertEquals(HealthStatus.STALE, health(HealthRowKind.CALLS))
        assertEquals(HealthStatus.UNKNOWN, health(HealthRowKind.MEDIA))
        assertTrue(radio.acquired.isEmpty())
    }

    private fun recheck(): Map<Int, AudioProfileLifecycleTest.Binding> {
        links.deviceCheck.start({ app.bondedAudio(adapter, it) }) { peer, current ->
            assertSame(main.thread, Thread.currentThread())
            assertTrue(current())
            found.add(peer.value)
            ControlReport.NOT_LISTED
        }
        shadowOf(main).idle()
        return List(2) { checkNotNull(radio.acquired.poll(5, SECONDS)) }.associateBy { it.profile }
    }

    @Test fun manualInventoryRepairsAMissedEventAndOnlyInspectsBondedPeers() {
        links.seed(A2DP, emptyList())
        links.seed(HEADSET, emptyList())
        shadowOf(device).setBondState(BluetoothDevice.BOND_BONDED)
        val unpaired = adapter.getRemoteDevice("00:11:22:33:44:77")
        shadowOf(unpaired).setBondState(BluetoothDevice.BOND_NONE)
        val bindings = recheck()
        for (profile in listOf(A2DP, HEADSET)) {
            val binding = bindings.getValue(profile)
            assertNotSame(main.thread, binding.caller)
            var query: Thread? = null
            val proxy = Profile(connected = {
                query = Thread.currentThread()
                listOf(unpaired, device, device)
            })
            binding.deliver(proxy)
            awaitClose(proxy)
            assertNotSame(main.thread, query)
            assertTrue(proxy.actions.isEmpty())
        }
        assertTrue(links.attached(address, A2DP))
        assertTrue(links.attached(address, HEADSET))
        assertFalse(links.attached(MacAddress(unpaired.address)))
        assertEquals(listOf(address.value), found)
        assertEquals(AudioCheckStatus.NO_SERVICE, links.deviceCheck.status.value)
    }

    @Test fun expiredCheckClosesLateProxiesWithoutReadingDevicesOrPublishingResults() {
        val bindings = recheck()
        shadowOf(main).idleFor(6, SECONDS)
        assertEquals(AudioCheckStatus.INCOMPLETE, links.deviceCheck.status.value)
        var reads = 0
        for (binding in bindings.values) {
            val proxy = Profile(connected = {
                reads++
                listOf(device)
            })
            binding.deliver(proxy)
            awaitClose(proxy)
        }
        assertEquals(0, reads)
        assertTrue(found.isEmpty())
        assertFalse(links.attached(address))
    }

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
