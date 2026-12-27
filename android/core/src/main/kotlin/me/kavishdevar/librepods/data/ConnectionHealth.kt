package me.kavishdevar.librepods.data

/** Evidence is deliberately separate from audio routing and from connection policy. */
enum class HealthAudioProfile { MEDIA, CALLS }
enum class HealthProfileState { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING }
enum class HealthServiceState { STARTING, STARTED, STOPPED }

internal const val RECONNECT_WINDOW_MS = 120_000L

data class HealthProfileEvidence(val state: HealthProfileState, val observedAt: Long)
data class HealthControlEvidence(
    val connected: Boolean,
    val changedAt: Long,
    val lastPacketAt: Long? = null,
)

/** Process-local, monotonic timestamps. Never persist these across a reboot. */
data class ConnectionHealthSnapshot(
    val peer: String?,
    val selectionGeneration: Long,
    val service: HealthServiceState,
    val observedAt: Long,
    val profiles: Map<HealthAudioProfile, HealthProfileEvidence> = emptyMap(),
    val control: HealthControlEvidence? = null,
    /** First loss of the last three completed reconnects for each link, if still recent. */
    val repeatedSince: Map<HealthRowKind, Long> = emptyMap(),
)

data class HealthPlatformEvidence(
    val observedAt: Long,
    val bluetoothPermission: Boolean? = null,
    val bluetoothEnabled: Boolean? = null,
    val batteryOptimizationExempt: Boolean? = null,
    val backgroundRestricted: Boolean? = null,
)

enum class HealthRowKind { MEDIA, CALLS, CONTROL, SERVICE }
enum class HealthStatus {
    NO_DEVICE, PERMISSION_REQUIRED, BLUETOOTH_OFF, UNKNOWN, STALE,
    DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING,
    WAITING_FOR_DATA, RECEIVING_DATA, SERVICE_RESPONDING, SERVICE_STARTING, SERVICE_STOPPED,
}
enum class HealthBackgroundPolicy { UNKNOWN, RESTRICTED, OPTIMIZED, UNRESTRICTED }

data class ConnectionHealthRow(
    val kind: HealthRowKind,
    val status: HealthStatus,
    val observedAt: Long? = null,
    val lastProfileState: HealthProfileState? = null,
    val repeatedReconnects: Boolean = false,
)

data class ConnectionHealthReport(
    val peer: String?,
    val rows: List<ConnectionHealthRow>,
    val backgroundPolicy: HealthBackgroundPolicy = HealthBackgroundPolicy.UNKNOWN,
    val permissionRequired: Boolean = false,
    val checkedAt: Long? = null,
)

internal fun connectionHealthIdentity(address: String?): String? = batteryHistoryIdentity(address)

/** An absent or expired observation never becomes a disconnection, or a healthy connection. */
fun connectionHealthReport(
    selectedPeer: String?,
    snapshot: ConnectionHealthSnapshot?,
    platform: HealthPlatformEvidence?,
    now: Long,
): ConnectionHealthReport {
    val peer = connectionHealthIdentity(selectedPeer)
    // Layout previews and the initial settings card only need the empty report.
    if (snapshot == null && platform == null) {
        val deviceStatus = if (peer == null) HealthStatus.NO_DEVICE else HealthStatus.UNKNOWN
        return ConnectionHealthReport(peer, HealthRowKind.entries.map { kind ->
            ConnectionHealthRow(kind, if (kind == HealthRowKind.SERVICE) HealthStatus.UNKNOWN else deviceStatus)
        })
    }
    val owned = snapshot?.takeIf { peer != null && connectionHealthIdentity(it.peer) == peer }
    val media = owned?.profiles?.get(HealthAudioProfile.MEDIA)
    val calls = owned?.profiles?.get(HealthAudioProfile.CALLS)
    val control = owned?.control
    val platformFlags = platform?.bluetoothPermission.evidenceCode() or
        (platform?.bluetoothEnabled.evidenceCode() shl 2) or
        (platform?.batteryOptimizationExempt.evidenceCode() shl 4) or
        (platform?.backgroundRestricted.evidenceCode() shl 6)
    val summary = NativeConnectionHealth.summarize(
        now, peer != null,
        snapshot?.service?.ordinal ?: -1, snapshot?.observedAt ?: -1L,
        platformFlags, platform?.observedAt ?: -1L,
        media?.state?.ordinal ?: -1, media?.observedAt ?: -1L,
        calls?.state?.ordinal ?: -1, calls?.observedAt ?: -1L,
        control?.connected.evidenceCode(), control?.changedAt ?: -1L,
        control?.lastPacketAt != null, control?.lastPacketAt ?: -1L,
    )
    val showEvidence = summary and NativeConnectionHealth.EVIDENCE_VISIBLE != 0
    fun status(kind: HealthRowKind) = HealthStatus.entries[(summary ushr (4 * kind.ordinal)) and 0xf]
    fun repeated(kind: HealthRowKind, lastChange: Long?): Boolean {
        val first = owned?.repeatedSince?.get(kind) ?: return false
        // The UI clock can advance while the view still holds the previous sample.
        if (!showEvidence || owned.service != HealthServiceState.STARTED || lastChange == null ||
            first < 0 || first > lastChange || lastChange > owned.observedAt || owned.observedAt > now ||
            now - first > RECONNECT_WINDOW_MS) return false
        return when (status(kind)) {
            HealthStatus.CONNECTED, HealthStatus.DISCONNECTED, HealthStatus.CONNECTING,
            HealthStatus.DISCONNECTING, HealthStatus.WAITING_FOR_DATA, HealthStatus.RECEIVING_DATA -> true
            else -> false
        }
    }
    fun profileRow(kind: HealthRowKind, evidence: HealthProfileEvidence?): ConnectionHealthRow {
        val shown = evidence.takeIf { showEvidence }
        return ConnectionHealthRow(kind, status(kind), shown?.observedAt, shown?.state,
            repeated(kind, shown?.observedAt))
    }
    return ConnectionHealthReport(peer,
        listOf(profileRow(HealthRowKind.MEDIA, media), profileRow(HealthRowKind.CALLS, calls),
            ConnectionHealthRow(HealthRowKind.CONTROL, status(HealthRowKind.CONTROL),
                if (showEvidence) control?.lastPacketAt ?: control?.changedAt else null,
                repeatedReconnects = repeated(HealthRowKind.CONTROL, control?.changedAt)),
            ConnectionHealthRow(HealthRowKind.SERVICE, status(HealthRowKind.SERVICE), snapshot?.observedAt)),
        HealthBackgroundPolicy.entries[(summary ushr 16) and 3],
        summary and NativeConnectionHealth.PERMISSION_REQUIRED != 0,
        if (summary and NativeConnectionHealth.PLATFORM_FRESH != 0) platform?.observedAt else null)
}

private fun Boolean?.evidenceCode(): Int = when (this) {
    null -> 0
    false -> 1
    true -> 2
}

internal object NativeConnectionHealth {
    init { System.loadLibrary("librepods_core") }

    const val PLATFORM_FRESH = 1 shl 18
    const val EVIDENCE_VISIBLE = 1 shl 19
    const val PERMISSION_REQUIRED = 1 shl 20

    /** Four row statuses in order, then background policy and the three flags above. */
    external fun summarize(
        now: Long, hasPeer: Boolean,
        serviceState: Int, serviceAt: Long,
        platformFlags: Int, platformAt: Long,
        mediaState: Int, mediaAt: Long,
        callsState: Int, callsAt: Long,
        controlConnected: Int, controlAt: Long,
        hasPacket: Boolean, packetAt: Long,
    ): Int
}
