package me.kavishdevar.librepods.services

import kotlin.random.Random
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthPlatformEvidence
import me.kavishdevar.librepods.data.HealthProfileState.*
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthServiceState
import me.kavishdevar.librepods.data.connectionHealthReport
import org.junit.Assert.*
import org.junit.Test

class RepeatedReconnectsTest {
    private val peer = "AA:BB:CC:DD:EE:01"
    private val other = "AA:BB:CC:DD:EE:02"
    private var now = 0L
    private val monitor = ConnectionHealthMonitor { now }.also { it.started() }
    private val selected = checkNotNull(monitor.selectPeer(peer))
    private val calls = HealthAudioProfile.CALLS
    private val media = HealthAudioProfile.MEDIA

    private fun ConnectionHealthReport.marked() =
        rows.filter { it.repeatedReconnects }.mapTo(mutableSetOf()) { it.kind }

    private fun report() = connectionHealthReport(peer, monitor.snapshot(),
        HealthPlatformEvidence(now, true, true), now)

    private fun cycles(profile: HealthAudioProfile = calls) {
        monitor.profileChanged(selected, profile, CONNECTED)
        repeat(3) {
            monitor.profileChanged(selected, profile, DISCONNECTED)
            now += 1_000
            monitor.profileChanged(selected, profile, CONNECTED)
            now += 9_000
        }
    }

    @Test fun startupFailuresTransitionsAndDuplicateBroadcastsAreNotReconnections() {
        repeat(100) {
            monitor.profileChanged(selected, calls, CONNECTING)
            monitor.profileChanged(selected, calls, DISCONNECTED)
            now++
        }
        repeat(100) {
            monitor.profileChanged(selected, calls, CONNECTED)
            monitor.profileChanged(selected, calls, DISCONNECTING)
            monitor.profileChanged(selected, calls, CONNECTED)
            now++
        }
        repeat(100) {
            monitor.profileChanged(selected, calls, DISCONNECTED)
            monitor.profileChanged(selected, calls, CONNECTED)
        }
        assertTrue(monitor.snapshot().repeatedSince.isEmpty())
        assertTrue(report().marked().isEmpty())
        monitor.profileChanged(selected, calls, DISCONNECTED)
        now += 130_000
        repeat(20) { monitor.profileChanged(selected, calls, DISCONNECTED) }
        monitor.profileChanged(selected, calls, CONNECTED)
        assertTrue(report().marked().isEmpty())
    }

    @Test fun expirationIncludesTheFirstLossAndAppliesEvenBeforeTheNextServicePoll() {
        cycles()
        now = 120_000L
        val sample = monitor.snapshot()
        assertEquals(mapOf(HealthRowKind.CALLS to 0L), sample.repeatedSince)
        val platform = HealthPlatformEvidence(now, true, true)
        val value = connectionHealthReport(peer, sample, platform, now)
        assertEquals(setOf(HealthRowKind.CALLS), value.marked())
        now++
        assertTrue(connectionHealthReport(peer, sample, platform, now).marked().isEmpty())
        assertTrue(report().marked().isEmpty())
        monitor.profileChanged(selected, calls, DISCONNECTED)
        now++
        monitor.profileChanged(selected, calls, CONNECTED)
        assertEquals(mapOf(HealthRowKind.CALLS to 10_000L), monitor.snapshot().repeatedSince)
        assertEquals(mapOf(HealthRowKind.CALLS to 0L), sample.repeatedSince)
    }

    @Test fun olderBroadcastsAndSlowLookupsCannotManufactureACycle() {
        monitor.profileChanged(selected, calls, CONNECTED)
        repeat(20) {
            val read = requireNotNull(monitor.beginProfileObservation(selected, calls))
            now++
            monitor.profileChanged(selected, calls, CONNECTED)
            assertFalse(monitor.profileObserved(read, DISCONNECTED))
            assertFalse(monitor.profileChanged(selected, calls, DISCONNECTED, now - 1))
            assertFalse(monitor.profileChanged(selected, calls, DISCONNECTED, now + 1))
        }
        assertTrue(report().marked().isEmpty())
    }

    @Test fun onlyARealControlCloseAndNewSocketCanAddACycle() {
        var socket = checkNotNull(monitor.controlOpened(selected))
        repeat(100) {
            val replacement = checkNotNull(monitor.controlOpened(selected))
            assertFalse(monitor.controlClosed(socket))
            socket = replacement
            assertTrue(monitor.controlPacket(socket))
            now++
        }
        assertTrue(report().marked().isEmpty())
        repeat(3) {
            assertTrue(monitor.controlClosed(socket))
            assertFalse(monitor.controlClosed(socket))
            now += 35_000
            socket = checkNotNull(monitor.controlOpened(selected))
        }
        assertEquals(setOf(HealthRowKind.CONTROL), report().marked())
        assertTrue(monitor.controlClosed(socket))
        assertEquals(setOf(HealthRowKind.CONTROL), report().marked())
        monitor.invalidateBluetooth()
        assertTrue(monitor.snapshot().repeatedSince.isEmpty())
        assertFalse(monitor.controlClosed(socket))
        assertTrue(report().marked().isEmpty())
    }

    @Test fun anotherPeerPermissionLossOrAnExpiredServiceCannotLeakHistory() {
        cycles(media)
        cycles(calls)
        val sample = monitor.snapshot()
        val platform = HealthPlatformEvidence(now, true, true)
        assertEquals(setOf(HealthRowKind.MEDIA, HealthRowKind.CALLS), report().marked())
        assertTrue(connectionHealthReport(other, sample, platform, now).marked().isEmpty())
        for (bad in listOf(platform.copy(bluetoothPermission = false), platform.copy(bluetoothEnabled = false),
            platform.copy(bluetoothPermission = null), platform.copy(observedAt = now - 15_001), null)) {
            assertTrue(connectionHealthReport(peer, sample, bad, now).marked().isEmpty())
        }
        for (bad in listOf(sample.copy(service = HealthServiceState.STOPPED), sample.copy(observedAt = now - 15_001),
            sample.copy(observedAt = now + 1), sample.copy(profiles = emptyMap()),
            sample.copy(repeatedSince = mapOf(HealthRowKind.CALLS to Long.MIN_VALUE, HealthRowKind.MEDIA to Long.MAX_VALUE)))) {
            assertTrue(connectionHealthReport(peer, bad, platform, now).marked().isEmpty())
        }
        monitor.selectPeer(other)
        monitor.selectPeer(peer)
        assertTrue(report().marked().isEmpty())
        assertFalse(monitor.profileChanged(selected, media, CONNECTED))
        monitor.close()
        assertTrue(monitor.snapshot().repeatedSince.isEmpty())
    }

    @Test fun interleavedProfilesMatchAnIndependentFullEventHistory() {
        val rng = Random(782)
        val all = mapOf(calls to mutableListOf<Long>(), media to mutableListOf())
        for (profile in all.keys) monitor.profileChanged(selected, profile, CONNECTED)
        repeat(8_192) {
            val profile = if (rng.nextBoolean()) calls else media
            now += rng.nextLong(1, 35_000)
            monitor.profileChanged(selected, profile, DISCONNECTING)
            val lost = now
            repeat(rng.nextInt(1, 12)) {
                monitor.profileChanged(selected, profile, DISCONNECTED)
                now++
            }
            repeat(rng.nextInt(5)) {
                monitor.profileChanged(selected, profile, CONNECTING)
                monitor.profileChanged(selected, profile, DISCONNECTED)
                now++
            }
            now += rng.nextLong(1, 1_000)
            repeat(rng.nextInt(1, 12)) { monitor.profileChanged(selected, profile, CONNECTED) }
            all.getValue(profile).add(lost)
            val actual = monitor.snapshot().repeatedSince
            for ((p, kind) in listOf(calls to HealthRowKind.CALLS, media to HealthRowKind.MEDIA)) {
                val log = all.getValue(p)
                val expected = log.getOrNull(log.size - 3)?.takeIf { now - it <= 120_000L }
                assertEquals(expected, actual[kind])
            }
        }
    }
}
