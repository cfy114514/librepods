package me.kavishdevar.librepods.services

import android.app.Application
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.WearRelease
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class AudioReleasesTest {
    private val a = MacAddress("AA:BB:CC:DD:EE:01")
    private val b = MacAddress("AA:BB:CC:DD:EE:02")
    private val disk = mutableMapOf<String, Any?>()
    private var now = 10_000L
    private var writes = 0
    private fun load(boot: Int = 7) = AudioReleases(boot, { now }, disk.toMap()) { key, value ->
        writes++
        if (value == null) disk.remove(key) else disk[key] = value
    }

    @Test fun openReportsAndScanGapsCannotRefreshTheFiveMinuteDeadline() {
        val session = load()
        session.remember(a, false)
        repeat(10_000) { i ->
            now += 29
            assertTrue(session.suppress(a, if (i % 2 == 0) true else null))
            assertFalse(session.suppress(b, true))
        }
        assertEquals(2, writes)
        val restored = load()
        now = 309_999
        assertTrue(restored.suppress(a, null))
        now++
        assertFalse(restored.suppress(a, null))
        assertTrue(disk.isEmpty())
        assertEquals(3, writes)
    }

    @Test fun aRealCloseConsumesOnlyTheOpenedCaseEvenAfterRestart() {
        val before = load()
        before.remember(a, false)
        before.remember(b, false)
        assertTrue(before.suppress(a, true))
        assertTrue(before.suppress(a, null))
        val restored = load()
        assertTrue(restored.suppress(a, false))
        assertFalse(restored.suppress(a, true))
        assertTrue(restored.suppress(b, false))
        assertTrue(restored.suppress(b, null))
        assertEquals(setOf(b.value), disk.keys)
        restored.clear(b)
        assertFalse(load().suppress(b, true))
    }

    @Test fun unknownBootKeepsAnInMemoryHoldAndNeverReusesAnotherBoot() {
        load().remember(a, true)
        assertFalse(load(8).suppress(a, null))
        assertTrue(disk.isEmpty())
        val current = load(-1)
        current.remember(a, true)
        assertTrue(current.suppress(a, null))
        assertTrue(disk.isEmpty())
        assertFalse(load(-1).suppress(a, true))
    }

    @Test fun malformedExpiredAndFutureEntriesAreDiscardedWithoutADeviceWakeup() {
        now = 400_000L
        for (invalid in listOf(null, false, 50L, "", "7:", "7:10", "7:400000:no", "8:300000:true",
            "7:400001:false", "7:-1:true", "7:100000:true", "7:300000:true:extra", "7:${Long.MIN_VALUE}:true")) {
            disk[a.value] = invalid
            disk["other"] = "7:300000:true"
            assertFalse(invalid.toString(), load().suppress(a, null))
            assertTrue(disk.isEmpty())
        }
        val history = load()
        history.remember(a, false)
        now--
        assertFalse(history.suppress(a, null))
        assertTrue(disk.isEmpty())
    }

    @Test fun profileBounceAndParkedEarsDoNotBlockTheNextBleDiscovery() {
        val scope = TestScope()
        try {
            val releases = load()
            val links = AudioLinks(
                scope, { if (it == a) 2L else 3L }, scope.testScheduler::currentTime,
                wearRelease = { address, profile ->
                    if (address == b && profile == BluetoothProfile.HEADSET) WearRelease.ACCEPTED else WearRelease.NONE
                }
            ) { address, _ ->
                releases.remember(address, true)
            }
            links.seed(BluetoothProfile.A2DP, listOf(a))
            links.seed(BluetoothProfile.HEADSET, listOf(b))
            links.park(b, 3L)
            links.changed(b, BluetoothProfile.HEADSET, BluetoothProfile.STATE_DISCONNECTED)
            links.changed(a, BluetoothProfile.A2DP, BluetoothProfile.STATE_DISCONNECTED)
            scope.advanceTimeBy(2660)
            links.changed(a, BluetoothProfile.HEADSET, BluetoothProfile.STATE_CONNECTED)
            scope.advanceTimeBy(3000)
            scope.runCurrent()
            assertTrue(disk.isEmpty())
            links.changed(a, BluetoothProfile.HEADSET, BluetoothProfile.STATE_DISCONNECTED)
            scope.advanceTimeBy(3000)
            scope.runCurrent()
            assertTrue(load().suppress(a, true))
            assertFalse(load().suppress(b, true))
        } finally {
            scope.cancel()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class AudioReleasesStorageTest {
    @Test fun privatePreferenceRestoresOnlyOnThisAndroidBoot() {
        val app = RuntimeEnvironment.getApplication()
        val a = MacAddress("AA:BB:CC:DD:EE:01")
        val b = MacAddress("AA:BB:CC:DD:EE:02")
        val prefs = app.getSharedPreferences("audio_releases_v1", Context.MODE_PRIVATE)
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 9)
        val first = AudioReleases.load(app)
        first.remember(a, true)
        first.remember(b, false)
        val restored = AudioReleases.load(app)
        assertTrue(restored.suppress(a, null))
        assertTrue(restored.suppress(b, null))
        restored.clear(a)
        assertEquals(setOf(b.value), prefs.all.keys)
        assertFalse(AudioReleases.load(app).suppress(a, true))
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 10)
        assertFalse(AudioReleases.load(app).suppress(b, true))
        assertTrue(prefs.all.isEmpty())
    }
}
