package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Adapter
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Binding
import me.kavishdevar.librepods.bluetooth.AudioProfileLifecycleTest.Profile
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.WearRelease
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.After
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [Adapter::class])
class EarAudioProfileTest {
    private val app = RuntimeEnvironment.getApplication()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val radio = Shadow.extract<Adapter>(adapter)
    private val address = "00:11:22:33:44:55"
    private val device = AppleDevice(app, adapter, adapter.getRemoteDevice(address), ConnectionState.CONNECTED)

    @After fun stop() = device.aacp.stopMonitoring()

    private fun acquire() = checkNotNull(radio.acquired.poll(5, SECONDS))

    private fun Binding.use(proxy: Profile): List<String> {
        deliver(proxy)
        assertSame(proxy, checkNotNull(radio.closed.poll(5, SECONDS)).proxy)
        return proxy.actions
    }

    private fun remove(permitted: () -> Boolean = { true }): Map<Int, Binding> {
        device.audioProfiles.parkForRemoval(permitted)
        return List(2) { acquire() }.associateBy { it.profile }
    }

    private fun insert(permitted: () -> Boolean = { true }) {
        device.audioProfiles.restoreAfterRemoval(permitted)
    }

    @Test fun doNotToggleTheAndroidMediaAndCallPreferencesEvenWithPrivilegedAccess() {
        shadowOf(app).grantPermissions("android.permission.BLUETOOTH_PRIVILEGED", "android.permission.MODIFY_PHONE_STATE")
        val requests = remove()
        for (profile in listOf(HEADSET, A2DP)) {
            val result = requests.getValue(profile).use(Profile(state = { STATE_CONNECTED }))
            assertEquals(listOf("disconnect $address"), result)
        }
    }

    @Test fun callsOnlyNeverEnableMediaAndMediaOnlyNeverEnableCalls() {
        for (active in listOf(HEADSET, A2DP)) {
            val requests = remove()
            for (profile in listOf(HEADSET, A2DP)) {
                val result = requests.getValue(profile).use(Profile(state = {
                    if (profile == active) STATE_CONNECTED else STATE_DISCONNECTED
                }))
                assertEquals(if (profile == active) listOf("disconnect $address") else emptyList(), result)
            }
            insert()
            val restore = acquire()
            assertEquals(active, restore.profile)
            assertEquals(listOf("connect $address"), restore.use(Profile()))
            assertTrue(radio.acquired.isEmpty())
        }
    }

    @Test fun onlyAnAcceptedReleaseCanReconnectAndNeverWhenAndroidIsAlreadyReconnecting() {
        val bindings = remove()
        for ((id, request) in bindings) {
            val proxy = Profile(state = { STATE_CONNECTED }, acceptsDisconnect = id == A2DP)
            assertEquals(listOf("disconnect $address"), request.use(proxy))
        }
        insert()
        val restore = acquire()
        assertEquals(A2DP, restore.profile)
        assertTrue(restore.use(Profile(state = { STATE_CONNECTING })).isEmpty())
        assertNull(radio.acquired.poll(150, MILLISECONDS))
    }

    @Test fun aManualLossWhileTheProfileProxyIsBusyCancelsBothTheRequestAndTheRestore() {
        val bindings = remove()
        val profiles = device.audioProfiles
        val proxy = Profile(state = {
            profiles.profileChanged(A2DP, STATE_DISCONNECTED)
            STATE_CONNECTED
        })
        assertTrue(bindings.getValue(A2DP).use(proxy).isEmpty())
        assertTrue(bindings.getValue(HEADSET).use(Profile()).isEmpty())
        assertEquals(WearRelease.NONE, profiles.releaseState(A2DP))
        insert()
        assertNull(radio.acquired.poll(150, MILLISECONDS))
    }

    @Test fun aRejectedCallProfileAndAReconnectedMediaProfileCannotRetainControlOrRestoreAudio() {
        val requests = remove()
        val profiles = device.audioProfiles
        for ((profile, request) in requests) {
            val proxy = Profile(
                state = { STATE_CONNECTED },
                acceptsDisconnect = profile == A2DP,
                beforeDisconnect = { profiles.profileChanged(profile, STATE_DISCONNECTED) }
            )
            assertEquals(listOf("disconnect $address"), request.use(proxy))
            assertEquals(if (profile == A2DP) WearRelease.ACCEPTED else WearRelease.NONE, profiles.releaseState(profile))
        }
        profiles.profileChanged(A2DP, STATE_CONNECTED)
        profiles.profileChanged(A2DP, STATE_DISCONNECTED)
        assertEquals(WearRelease.NONE, profiles.releaseState(A2DP))
        insert()
        assertNull(radio.acquired.poll(150, MILLISECONDS))
    }

    @Test fun cancellingTheRemovalRetiresTheEarlierGrantAndAnyQueuedRequest() {
        val requests = remove()
        val profiles = device.audioProfiles
        requests.getValue(A2DP).use(Profile(state = { STATE_CONNECTED }))
        profiles.profileChanged(A2DP, STATE_DISCONNECTED)
        assertEquals(WearRelease.ACCEPTED, profiles.releaseState(A2DP))
        profiles.profileChanged(HEADSET, STATE_DISCONNECTING)
        profiles.cancelRemoval()
        assertTrue(requests.getValue(HEADSET).use(Profile(state = { STATE_CONNECTED })).isEmpty())
        assertEquals(WearRelease.NONE, profiles.releaseState(A2DP))
        insert()
        assertNull(radio.acquired.poll(150, MILLISECONDS))
    }

    @Test fun aCallOrHandoffDuringTheStateQueryCancelsThePendingChange() {
        var permitted = true
        val bindings = remove { permitted }
        val first = bindings.getValue(A2DP)
        val proxy = Profile(state = {
            permitted = false
            STATE_CONNECTED
        })
        assertTrue(first.use(proxy).isEmpty())
        assertTrue(bindings.getValue(HEADSET).use(Profile(state = { STATE_CONNECTED })).isEmpty())
        insert()
        assertNull(radio.acquired.poll(150, MILLISECONDS))
    }

    @Test fun changedMindWhileWaitingForAProxyLeavesBothProfilesUntouched() {
        val bindings = remove()
        insert()
        for (binding in bindings.values) {
            assertTrue(binding.use(Profile(state = { STATE_CONNECTED })).isEmpty())
        }
        assertTrue(radio.acquired.isEmpty())
    }

    @Test fun rapidReinsertionWhileAndroidIsDisconnectingRestoresOnlyThatProfile() {
        val bindings = remove()
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val active = Profile(state = { STATE_CONNECTED }) {
            started.countDown()
            check(proceed.await(5, SECONDS))
        }
        try {
            bindings.getValue(A2DP).deliver(active)
            assertTrue(started.await(5, SECONDS))
            insert()
        } finally {
            proceed.countDown()
        }
        assertSame(active, checkNotNull(radio.closed.poll(5, SECONDS)).proxy)
        assertTrue(bindings.getValue(HEADSET).use(Profile(state = { STATE_CONNECTED })).isEmpty())
        val restore = acquire()
        assertEquals(A2DP, restore.profile)
        assertEquals(listOf("connect $address"), restore.use(Profile(state = { STATE_DISCONNECTING })))
        assertTrue(radio.acquired.isEmpty())
    }

    @Test fun noPendingRestoreRunsAfterCallOrConnectionLoss() {
        val bindings = remove()
        for ((_, binding) in bindings) {
            assertEquals(listOf("disconnect $address"), binding.use(Profile(state = { STATE_CONNECTED })))
        }
        var permitted = true
        insert { permitted }
        val restores = List(2) { acquire() }
        permitted = false
        assertTrue(restores.first().use(Profile()).isEmpty())
        permitted = true
        device.linkLost()
        assertTrue(restores.last().use(Profile()).isEmpty())
    }

    @Test fun anAbandonedRestoreCannotLeakIntoTheNextWearCycle() {
        for (binding in remove().values) binding.use(Profile(state = { STATE_CONNECTED }))
        insert { false }
        repeat(2) {
            assertTrue(acquire().use(Profile()).isEmpty())
        }
        // The next removal finds that neither profile is connected. A later
        // insertion must not reuse an earlier, interrupted authorization.
        for (binding in remove().values) assertTrue(binding.use(Profile()).isEmpty())
        insert()
        assertNull(radio.acquired.poll(200, MILLISECONDS))
    }

    @Test fun initialWearDoesNotRouteAudioOnItsOwn() {
        repeat(100) { insert() }
        assertNull(radio.acquired.poll(200, MILLISECONDS))
    }

    @Test fun rejectedAndExpiredProxyRequestsAlsoConsumeTheOldRestore() {
        for (binding in remove().values) binding.use(Profile(state = { STATE_CONNECTED }))
        insert()
        val rejected = acquire()
        val expired = acquire()
        rejected.listener.onServiceDisconnected(rejected.profile)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(8_001))
        assertTrue(expired.use(Profile()).isEmpty())
        for (binding in remove().values) assertTrue(binding.use(Profile()).isEmpty())
        insert()
        assertNull(radio.acquired.poll(200, MILLISECONDS))
    }
}
