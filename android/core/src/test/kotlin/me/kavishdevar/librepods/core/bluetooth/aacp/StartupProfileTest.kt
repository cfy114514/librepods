package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Capability
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import org.junit.Assert.*
import org.junit.Test

class StartupProfileTest {
    private val identity = AppleMetadata(model = AirPodsModel.AIRPODS_PRO_3, modelNumber = "A3063", version3 = "9A348")
    private fun packet(vararg parts: Int, level: Int = 76) = BatteryInfoPacket.parse(
        parts.fold(byteArrayOf(4, 0, 4, 0, 4, 0, parts.size.toByte())) { bytes, part ->
            bytes + byteArrayOf(part.toByte(), 1, level.toByte(), 2, 1)
        }
    )

    private val buds = packet(4, 2, 8)

    private fun StartupReports.reports(
        metadata: AppleMetadata = identity, readings: BatteryInfoPacket = buds, mask: Int = 63
    ) {
        if (mask and 1 != 0) identify(metadata)
        if (mask and 2 != 0) battery(readings)
        if (mask and 4 != 0) opcodes.add(6)
        if (mask and 8 != 0) commands.add(ControlCommandIdentifier.LISTENING_MODE)
        if (mask and 16 != 0) commands.add(ControlCommandIdentifier.MIC_MODE)
        if (mask and 32 != 0) capabilities.add(Capability.SELECTIVE_SPEECH_LISTENING)
    }

    private fun StartupProfile.open(block: StartupReports.() -> Unit = { reports() }): StartupReports {
        begin()
        return checkNotNull(collecting).apply(block)
    }

    private fun StartupProfile.confirm(
        metadata: AppleMetadata = identity, readings: BatteryInfoPacket = buds
    ) {
        val reports = open { reports(metadata, readings) }
        assertTrue(needsRetry(true))
        retrySubscribed()
        reports.battery(readings)
        finishRetry(true)
        assertNull(collecting)
    }

    private fun learned() = StartupProfile().apply { repeat(2) { confirm() } }

    @Test fun tenHealthyOpeningsNeedTwoConfirmationsThenEightSinglePasses() {
        val profile = StartupProfile()
        repeat(2) { profile.confirm() }
        repeat(8) {
            profile.open { reports(identity.copy(name = "Renamed $it"), packet(2, 8, 4, level = 70 - it)) }
            assertFalse(profile.needsRetry(true))
            assertNull(profile.collecting)
        }
        profile.confirm()
        profile.open()
        assertFalse(profile.needsRetry(true))
    }

    @Test fun noCombinationOfMissingOrMalformedReportsCanSkipAfterLearning() {
        for (mask in 0..63) for (write in listOf(false, true)) for (bad in listOf(false, true)) {
            val profile = learned()
            profile.open {
                reports(mask = mask)
                if (bad) invalid()
            }
            val skip = mask == 63 && write && !bad
            assertEquals("mask=$mask write=$write bad=$bad", !skip, profile.needsRetry(write))
        }
    }

    @Test fun identityAndBatteryMustBeRealCompleteAndFromThisSocket() {
        for (partial in listOf(
            identity.copy(model = AirPodsModel.UNKNOWN), identity.copy(modelNumber = ""),
            identity.copy(version3 = " "), identity.copy(version3 = "9A350"),
            identity.copy(version1 = "changed"), identity.copy(modelNumber = "A3184")
        )) {
            val p = learned()
            p.open { reports(partial) }
            assertTrue(p.needsRetry(true))
        }
        for (report in listOf(packet(2), packet(4, 8), packet(2, 4, 8, level = 255), packet(1))) {
            val p = learned()
            p.open { reports(readings = report) }
            assertTrue(p.needsRetry(true))
        }
        val p = learned()
        p.open {
            reports()
            identify(identity.copy(version3 = "9A349"))
            identify(identity)
        }
        assertTrue(p.needsRetry(true))
    }

    @Test fun retryMustReceiveAFreshCompleteBatteryAfterSuccessfulSubscription() {
        for (failure in 0..6) {
            val profile = StartupProfile()
            repeat(3) {
                val current = profile.open()
                assertTrue(profile.needsRetry(true))
                current.battery(buds) // Before the second subscription.
                if (failure != 0) profile.retrySubscribed()
                when (failure) {
                    0, 1 -> Unit
                    2 -> current.battery(packet(2))
                    3 -> current.battery(packet(1, level = 255))
                    4 -> current.invalid()
                    5 -> current.battery(buds)
                    6 -> profile.close()
                }
                profile.finishRetry(failure != 5)
            }
            profile.open()
            assertTrue(profile.needsRetry(true))
        }
    }

    @Test fun partialReportsCannotShrinkRequirementsEvenIfRepeatedIndefinitely() {
        val profile = learned()
        repeat(12) {
            val current = profile.open { reports(mask = 31) }
            assertTrue(profile.needsRetry(true))
            profile.retrySubscribed()
            current.battery(buds)
            profile.finishRetry(true)
        }
        repeat(2) { profile.confirm() }
        profile.open()
        assertFalse(profile.needsRetry(true))
    }

    @Test fun newRevisionStartsOverAndDoesNotAffectOtherDevices() {
        val profile = learned()
        val second = learned()
        val updated = identity.copy(version3 = "9A349")
        repeat(2) { profile.confirm(updated) }
        profile.open { reports(updated) }
        assertFalse(profile.needsRetry(true))
        profile.open()
        assertTrue(profile.needsRetry(true))
        second.open()
        assertFalse(second.needsRetry(true))
        val fresh = StartupProfile()
        fresh.open()
        assertTrue(fresh.needsRetry(true))
    }

    @Test fun aCancelledLearningWindowBreaksTheChainOfMatchingSessions() {
        val p = StartupProfile()
        p.confirm()
        val old = p.open()
        assertTrue(p.needsRetry(true))
        p.close()
        old.battery(buds)
        p.finishRetry(true)
        repeat(2) { p.confirm() }
        p.open()
        assertFalse(p.needsRetry(true))
    }

    @Test fun aCommandThatOnlyArrivesDuringRecoveryBecomesRequired() {
        val p = StartupProfile()
        repeat(4) {
            val current = p.open()
            assertTrue(p.needsRetry(true))
            p.retrySubscribed()
            current.commands.add(ControlCommandIdentifier.EAR_DETECTION_CONFIG)
            current.battery(buds)
            p.finishRetry(true)
        }
        p.open()
        assertTrue(p.needsRetry(true))
    }

    @Test fun headsetAndCapabilityOnlyReportsCanLearnWithoutUsingAnEarbudTemplate() {
        val p = StartupProfile()
        val headset = packet(1)
        val max = identity.copy(modelNumber = "A3184", model = AirPodsModel.fromModelNumber("A3184"))
        repeat(2) {
            val current = p.open { reports(max, headset, 35) }
            assertTrue(p.needsRetry(true))
            p.retrySubscribed()
            current.battery(headset)
            p.finishRetry(true)
        }
        p.open { reports(max, headset, 35) }
        assertFalse(p.needsRetry(true))
        p.open {
            reports(max, headset, 35)
            battery(buds)
        }
        assertTrue(p.needsRetry(true))
    }

    @Test fun stableHistoryHasABoundedNumberOfSkipsBetweenFullChecks() {
        val profile = StartupProfile()
        val runs = buildList {
            repeat(1_000) {
                val current = profile.open()
                if (profile.needsRetry(true)) {
                    add(it + 1)
                    profile.retrySubscribed()
                    current.battery(buds)
                    profile.finishRetry(true)
                }
            }
        }
        assertEquals(listOf(1, 2) + (11..1000 step 9), runs)
        assertEquals(5_560, 5 * (1_000 + runs.size))
    }
}
