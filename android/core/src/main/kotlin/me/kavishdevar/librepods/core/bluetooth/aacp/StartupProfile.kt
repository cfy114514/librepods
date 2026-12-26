package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Capability
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus

/** Owned by one AACPManager. All transitions run under the socket lifecycle lock.
 * Only replies decoded on this socket count. Never consult cached metadata or battery levels.
 */
internal class StartupProfile {
    private var expected: StartupCoverage? = null
    private var confirmations = 0
    private var skips = 0
    private var first: StartupCoverage? = null
    private var subscribedAgain = false
    var collecting: StartupReports? = null
        private set

    fun begin() {
        close()
        collecting = StartupReports()
    }

    fun close() {
        if (collecting != null) resetConfidence()
        release()
    }

    private fun release() {
        subscribedAgain = false
        first = null
        collecting = null
    }

    // Grow a known revision's requirements even if the retry is interrupted.
    private fun include(sample: StartupCoverage) {
        val previous = expected
        if (sample == previous) return
        val merged = if (previous?.revision == sample.revision) previous.merge(sample) else sample
        if (merged != previous) {
            expected = merged
            resetConfidence()
        }
    }

    private fun resetConfidence() {
        confirmations = 0
        skips = 0
    }

    fun needsRetry(written: Boolean): Boolean {
        val sample = collecting?.snapshot()?.takeIf { written }
        if (sample == null) {
            resetConfidence()
            release()
            return true
        }
        include(sample)
        if (sample != expected) resetConfidence()
        if (confirmations >= 2 && skips < 8) {
            skips++
            release()
            return false
        }
        first = sample
        return true
    }

    fun retrySubscribed() {
        if (first == null) return
        subscribedAgain = true
        collecting?.afterSubscription()
    }

    fun finishRetry(written: Boolean) {
        val start = first ?: return
        val full = collecting?.snapshot()?.takeIf { written && subscribedAgain }
        release()
        if (full != null) include(full)
        if (full == start && full == expected) {
            confirmations = minOf(2, confirmations + 1)
            skips = 0
        } else resetConfidence()
    }
}

internal data class StartupRevision(val model: String, val versions: List<String>)

internal data class StartupCoverage(
    val revision: StartupRevision,
    val opcodes: Set<Byte>,
    val commands: Set<ControlCommandIdentifier>,
    val capabilities: Set<Capability>,
    val batteries: Set<BatteryComponent>
) {
    fun merge(other: StartupCoverage) = copy(
        opcodes = opcodes + other.opcodes,
        commands = commands + other.commands,
        capabilities = capabilities + other.capabilities,
        batteries = batteries + other.batteries
    )
}

/** Transient, bounded by protocol identifiers. No names, serial numbers or raw payloads. */
internal class StartupReports {
    private var revision: StartupRevision? = null
    private var valid = true
    private var freshBattery = false
    private val batteries = mutableSetOf<BatteryComponent>()
    val opcodes = mutableSetOf<Byte>()
    val commands = mutableSetOf<ControlCommandIdentifier>()
    val capabilities = mutableSetOf<Capability>()

    fun invalid() {
        valid = false
    }

    fun identify(info: AppleMetadata) {
        val versions = listOf(info.version1, info.version2, info.version3)
        val current = StartupRevision(info.modelNumber, versions)
        if (info.model == AirPodsModel.UNKNOWN || info.modelNumber.isBlank() || versions.all { it.isBlank() } ||
            (revision != null && revision != current)) invalid()
        revision = current
    }

    fun afterSubscription() {
        freshBattery = false
    }

    fun battery(report: BatteryInfoPacket) {
        if (report.batteries.any { it.level !in 0..100 || it.status == BatteryStatus.UNKNOWN }) invalid()
        report.batteries.mapTo(batteries) { it.component }
        if (BatteryComponent.HEADSET in batteries && batteries.size > 1) invalid()
        if (report.isCompleteReport) freshBattery = true
    }

    fun snapshot(): StartupCoverage? {
        val current = revision ?: return null
        if (!valid || !freshBattery || (commands.isEmpty() && capabilities.isEmpty())) return null
        return StartupCoverage(current, opcodes.toSet(), commands.toSet(), capabilities.toSet(), batteries.toSet())
    }
}
