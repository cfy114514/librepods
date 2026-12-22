package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class ConnectionHealthTest {
    private companion object {
        const val EVIDENCE_MAX_AGE_MS = 120_000L
        const val SAMPLE_MAX_AGE_MS = 15_000L
    }

    private val peer = "AA:BB:CC:DD:EE:01"
    private val now = 200_000L
    private val platform = HealthPlatformEvidence(now, bluetoothPermission = true, bluetoothEnabled = true,
        batteryOptimizationExempt = true, backgroundRestricted = false)
    private fun snapshot(profiles: Map<HealthAudioProfile, HealthProfileEvidence> = emptyMap(),
                         control: HealthControlEvidence? = null) =
        ConnectionHealthSnapshot(peer, 1, HealthServiceState.STARTED, now, profiles, control)
    private fun ConnectionHealthReport.row(kind: HealthRowKind) = rows.single { it.kind == kind }
    private fun ConnectionHealthReport.status(kind: HealthRowKind) = row(kind).status

    @Test fun serviceResponseAndSocketOpenAreNotEvidenceOfAudioOrReceivedData() {
        val value = connectionHealthReport(peer, snapshot(control = HealthControlEvidence(true, now)), platform, now)
        assertEquals(HealthStatus.UNKNOWN, value.status(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.UNKNOWN, value.status(HealthRowKind.CALLS))
        assertEquals(HealthStatus.WAITING_FOR_DATA, value.status(HealthRowKind.CONTROL))
        assertEquals(HealthStatus.SERVICE_RESPONDING, value.status(HealthRowKind.SERVICE))
    }

    @Test fun profileAndControlEvidenceRemainIndependent() {
        val value = connectionHealthReport(peer, snapshot(mapOf(
            HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now),
            HealthAudioProfile.CALLS to HealthProfileEvidence(HealthProfileState.DISCONNECTED, now)),
            HealthControlEvidence(false, now)), platform, now)
        assertEquals(HealthStatus.CONNECTED, value.status(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.DISCONNECTED, value.status(HealthRowKind.CALLS))
        assertEquals(HealthStatus.DISCONNECTED, value.status(HealthRowKind.CONTROL))
    }

    @Test fun expiredEvidenceRetainsLastObservationWithoutClaimingCurrentState() {
        val old = now - EVIDENCE_MAX_AGE_MS - 1
        val value = connectionHealthReport(peer, snapshot(mapOf(
            HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, old)),
            HealthControlEvidence(true, old, old)), platform, now)
        assertEquals(HealthStatus.STALE, value.status(HealthRowKind.MEDIA))
        assertEquals(HealthProfileState.CONNECTED, value.rows.first().lastProfileState)
        assertEquals(HealthStatus.STALE, value.status(HealthRowKind.CONTROL))
    }

    @Test fun recentInboundPacketIsRequiredForReceivingState() {
        val value = connectionHealthReport(peer, snapshot(control = HealthControlEvidence(true, now - 1000, now)), platform, now)
        assertEquals(HealthStatus.RECEIVING_DATA, value.status(HealthRowKind.CONTROL))
    }

    @Test fun anotherPeerCannotSupplyAudioOrControlEvidence() {
        val other = snapshot(mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now)),
            HealthControlEvidence(true, now, now)).copy(peer = "AA:BB:CC:DD:EE:02")
        val value = connectionHealthReport(peer, other, platform, now)
        assertEquals(HealthStatus.UNKNOWN, value.status(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.UNKNOWN, value.status(HealthRowKind.CONTROL))
    }

    @Test fun missingPermissionAndBluetoothOffOverrideCachedConnections() {
        val connected = snapshot(mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now)),
            HealthControlEvidence(true, now, now))
        val denied = connectionHealthReport(peer, connected, platform.copy(bluetoothPermission = false), now)
        assertTrue(denied.permissionRequired)
        assertEquals(HealthStatus.PERMISSION_REQUIRED, denied.status(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.PERMISSION_REQUIRED, denied.status(HealthRowKind.CONTROL))
        assertEquals(HealthStatus.SERVICE_RESPONDING, denied.status(HealthRowKind.SERVICE))
        val off = connectionHealthReport(peer, connected, platform.copy(bluetoothEnabled = false), now)
        assertEquals(HealthStatus.BLUETOOTH_OFF, off.status(HealthRowKind.CALLS))
    }

    @Test fun unavailablePlatformAndStalePermissionChecksCannotBecomeDenialOrConnection() {
        val connected = snapshot(mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now)))
        val unknown = connectionHealthReport(peer, connected, null, now)
        assertFalse(unknown.permissionRequired)
        assertEquals(HealthStatus.UNKNOWN, unknown.status(HealthRowKind.MEDIA))
        val expired = connectionHealthReport(peer, connected,
            platform.copy(observedAt = now - SAMPLE_MAX_AGE_MS - 1, bluetoothPermission = false), now)
        assertFalse(expired.permissionRequired)
        assertEquals(HealthStatus.UNKNOWN, expired.status(HealthRowKind.MEDIA))
    }

    @Test fun staleServiceSnapshotCannotRevalidateCachedEvidence() {
        val connected = snapshot(mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now)),
            HealthControlEvidence(true, now, now)).copy(observedAt = now - SAMPLE_MAX_AGE_MS - 1)
        val value = connectionHealthReport(peer, connected, platform, now)
        assertEquals(HealthStatus.STALE, value.status(HealthRowKind.MEDIA))
        assertEquals(HealthStatus.STALE, value.status(HealthRowKind.CONTROL))
        assertEquals(HealthStatus.STALE, value.status(HealthRowKind.SERVICE))
    }

    @Test fun backgroundRestrictionsAreSeparateFromForegroundServiceResponsiveness() {
        val value = connectionHealthReport(peer, snapshot(), platform.copy(backgroundRestricted = true), now)
        assertEquals(HealthBackgroundPolicy.RESTRICTED, value.backgroundPolicy)
        assertEquals(HealthStatus.SERVICE_RESPONDING, value.status(HealthRowKind.SERVICE))
        assertEquals(HealthBackgroundPolicy.UNKNOWN, connectionHealthReport(peer, snapshot(),
            platform.copy(backgroundRestricted = null), now).backgroundPolicy)
        val optimized = platform.copy(batteryOptimizationExempt = false, backgroundRestricted = null)
        assertEquals(HealthBackgroundPolicy.OPTIMIZED,
            connectionHealthReport(null, null, optimized, now).backgroundPolicy)
        assertEquals(HealthBackgroundPolicy.RESTRICTED,
            connectionHealthReport(null, null, optimized.copy(backgroundRestricted = true), now).backgroundPolicy)
    }

    @Test fun noSelectedDeviceStillAllowsIndependentServiceObservation() {
        val value = connectionHealthReport(null, snapshot(), platform, now)
        assertEquals(HealthStatus.NO_DEVICE, value.status(HealthRowKind.CONTROL))
        assertEquals(HealthStatus.SERVICE_RESPONDING, value.status(HealthRowKind.SERVICE))
    }

    @Test fun futureOrNegativeSamplesCannotSupplyCurrentPlatformOrServiceStatus() {
        for (timestamp in listOf(-1L, now + 1)) {
            val observed = snapshot().copy(observedAt = timestamp)
            val unchecked = platform.copy(observedAt = timestamp, bluetoothPermission = false)
            val value = connectionHealthReport(peer, observed, unchecked, now)
            assertFalse(value.permissionRequired)
            assertNull(value.checkedAt)
            assertEquals(HealthStatus.UNKNOWN, value.status(HealthRowKind.CONTROL))
            assertEquals(ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.STALE, timestamp), value.row(HealthRowKind.SERVICE))
        }
    }

    @Test fun exactFreshnessBoundariesKeepTheOrderedRowsAndMetadata() {
        val sampleBoundary = now - SAMPLE_MAX_AGE_MS
        val evidenceBoundary = now - EVIDENCE_MAX_AGE_MS
        val observed = snapshot(mapOf(
            HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTING, evidenceBoundary),
            HealthAudioProfile.CALLS to HealthProfileEvidence(HealthProfileState.DISCONNECTING, evidenceBoundary - 1)),
            HealthControlEvidence(true, now, evidenceBoundary))
            .copy(peer = peer.lowercase(), observedAt = sampleBoundary)
        val expected = ConnectionHealthReport(peer, listOf(
            ConnectionHealthRow(HealthRowKind.MEDIA, HealthStatus.CONNECTING, evidenceBoundary, HealthProfileState.CONNECTING),
            ConnectionHealthRow(HealthRowKind.CALLS, HealthStatus.STALE, evidenceBoundary - 1, HealthProfileState.DISCONNECTING),
            ConnectionHealthRow(HealthRowKind.CONTROL, HealthStatus.RECEIVING_DATA, evidenceBoundary),
            ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.SERVICE_RESPONDING, sampleBoundary),
        ), HealthBackgroundPolicy.UNRESTRICTED, checkedAt = sampleBoundary)
        assertEquals(expected, connectionHealthReport(" $peer ", observed, platform.copy(observedAt = sampleBoundary), now))
    }

    @Test fun disconnectedControlUsesTheChangeTimeForStatusAndRetainsThePacketTime() {
        val expired = now - EVIDENCE_MAX_AGE_MS - 1
        val observations = listOf(
            HealthControlEvidence(false, now, expired) to HealthStatus.DISCONNECTED,
            HealthControlEvidence(false, expired, now) to HealthStatus.STALE,
            HealthControlEvidence(true, now, expired) to HealthStatus.STALE,
        )
        for ((evidence, status) in observations) {
            val value = connectionHealthReport(peer, snapshot(control = evidence), platform, now)
            assertEquals(ConnectionHealthRow(HealthRowKind.CONTROL, status, evidence.lastPacketAt), value.row(HealthRowKind.CONTROL))
        }
    }

    @Test fun startingAndStoppedServicesReportTheirStatusWithIndependentEvidenceFreshness() {
        val observed = snapshot(mapOf(
            HealthAudioProfile.CALLS to HealthProfileEvidence(HealthProfileState.DISCONNECTING, now)),
            HealthControlEvidence(true, now))
        val starting = connectionHealthReport(peer, observed.copy(service = HealthServiceState.STARTING), platform, now)
        assertEquals(HealthStatus.SERVICE_STARTING, starting.status(HealthRowKind.SERVICE))
        assertEquals(HealthStatus.DISCONNECTING, starting.status(HealthRowKind.CALLS))
        assertEquals(HealthStatus.WAITING_FOR_DATA, starting.status(HealthRowKind.CONTROL))

        val stopped = connectionHealthReport(peer, observed.copy(service = HealthServiceState.STOPPED), platform, now)
        assertEquals(ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.SERVICE_STOPPED, now), stopped.row(HealthRowKind.SERVICE))
        assertEquals(ConnectionHealthRow(HealthRowKind.CALLS, HealthStatus.STALE, now, HealthProfileState.DISCONNECTING),
            stopped.row(HealthRowKind.CALLS))
        assertEquals(ConnectionHealthRow(HealthRowKind.CONTROL, HealthStatus.STALE, now), stopped.row(HealthRowKind.CONTROL))
    }

    @Test fun prerequisitesMaskLinkRowsAndLeaveIndependentPlatformAndServiceMetadata() {
        val observed = snapshot(mapOf(HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, now)),
            HealthControlEvidence(true, now, now))
        val deniedAndOff = platform.copy(bluetoothPermission = false, bluetoothEnabled = false)
        val cases = listOf(
            Triple("invalid", deniedAndOff, HealthStatus.NO_DEVICE),
            Triple(peer, deniedAndOff, HealthStatus.PERMISSION_REQUIRED),
            Triple(peer, deniedAndOff.copy(bluetoothPermission = null), HealthStatus.BLUETOOTH_OFF),
        )
        for ((selection, sample, status) in cases) {
            val value = connectionHealthReport(selection, observed, sample, now)
            assertEquals(if (status == HealthStatus.NO_DEVICE) null else peer, value.peer)
            assertEquals(listOf(
                ConnectionHealthRow(HealthRowKind.MEDIA, status),
                ConnectionHealthRow(HealthRowKind.CALLS, status),
                ConnectionHealthRow(HealthRowKind.CONTROL, status),
                ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.SERVICE_RESPONDING, now),
            ), value.rows)
            assertEquals(sample.bluetoothPermission == false, value.permissionRequired)
            assertEquals(now, value.checkedAt)
        }
    }

    @Test fun extremeTimestampsAreRetainedInStaleRowsWithoutMakingThemFresh() {
        val reportTime = Long.MAX_VALUE - 1
        val observed = snapshot(mapOf(
            HealthAudioProfile.MEDIA to HealthProfileEvidence(HealthProfileState.CONNECTED, Long.MIN_VALUE),
            HealthAudioProfile.CALLS to HealthProfileEvidence(HealthProfileState.DISCONNECTED, Long.MAX_VALUE)),
            HealthControlEvidence(true, reportTime, 0L)).copy(observedAt = reportTime)
        val value = connectionHealthReport(peer, observed, platform.copy(observedAt = reportTime), reportTime)
        assertEquals(ConnectionHealthRow(HealthRowKind.MEDIA, HealthStatus.STALE, Long.MIN_VALUE, HealthProfileState.CONNECTED),
            value.row(HealthRowKind.MEDIA))
        assertEquals(ConnectionHealthRow(HealthRowKind.CALLS, HealthStatus.STALE, Long.MAX_VALUE, HealthProfileState.DISCONNECTED),
            value.row(HealthRowKind.CALLS))
        assertEquals(ConnectionHealthRow(HealthRowKind.CONTROL, HealthStatus.STALE, 0L), value.row(HealthRowKind.CONTROL))
        assertEquals(ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.SERVICE_RESPONDING, reportTime), value.row(HealthRowKind.SERVICE))
        assertEquals(reportTime, value.checkedAt)
    }
}
