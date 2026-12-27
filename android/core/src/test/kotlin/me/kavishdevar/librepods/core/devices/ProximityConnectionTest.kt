package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.ProximityTrigger.INCOMING_CALL
import me.kavishdevar.librepods.core.devices.ProximityTrigger.MEDIA_ALREADY_PLAYING
import me.kavishdevar.librepods.core.devices.ProximityTrigger.MEDIA_STARTED
import org.junit.Assert.*
import org.junit.Test

class ProximityConnectionTest {
    private val callStates = listOf(AccessoryState.Call, AccessoryState.Ringing, AccessoryState.HangingUp)
    private val defaults = AppleSettings()

    @Test fun singleAndDualHostCallsRemainProtectedWithoutTreatingUnknownFlagsAsPlayback() {
        val reports = mapOf(
            0x00 to AccessoryState.Disconnected,
            0x04 to AccessoryState.Idle,
            0x05 to AccessoryState.Music,
            0x06 to AccessoryState.Call,
            0x07 to AccessoryState.Ringing,
            0x09 to AccessoryState.HangingUp,
            0x0a to AccessoryState.Call,
            0x0b to AccessoryState.Ringing
        )
        for (raw in 0..255) {
            val state = AccessoryState.fromProximity(raw.toByte())
            assertEquals("status $raw", reports[raw] ?: AccessoryState.Unknown, state)
            if (raw >= 8) {
                for (trigger in ProximityTrigger.entries) {
                    assertFalse("status $raw, $trigger", defaults.allowsProximityConnection(trigger, state))
                }
            }
        }
    }

    @Test fun defaultPolicyKeepsExistingPhoneAndMediaRules() {
        for (state in AccessoryState.entries) {
            val phone = state in setOf(AccessoryState.Disconnected, AccessoryState.Idle, AccessoryState.Music)
            val media = state in setOf(AccessoryState.Disconnected, AccessoryState.Idle)
            assertEquals(state.name, phone, defaults.allowsProximityConnection(INCOMING_CALL, state))
            assertEquals(state.name, media, defaults.allowsProximityConnection(MEDIA_STARTED, state))
            assertEquals(state.name, media, defaults.allowsProximityConnection(MEDIA_ALREADY_PLAYING, state))
        }
    }

    @Test fun phoneAndMediaAreIndependentAndBackgroundPlaybackNeverInterrupts() {
        for (phone in listOf(false, true)) for (media in listOf(false, true)) {
            val settings = defaults.copy(
                connectOnPhoneWhenAccessoryCall = phone, connectOnMediaWhenAccessoryCall = media
            )
            for (state in callStates) {
                assertEquals(phone, settings.allowsProximityConnection(INCOMING_CALL, state))
                assertEquals(media, settings.allowsProximityConnection(MEDIA_STARTED, state))
                assertFalse(settings.allowsProximityConnection(MEDIA_ALREADY_PLAYING, state))
            }
            for (trigger in ProximityTrigger.entries) {
                assertFalse(settings.allowsProximityConnection(trigger, AccessoryState.Unknown))
            }
        }
    }

    @Test fun ambiguousTargetsNeverDependOnScanOrderAndRecheckingObservesRevocation() {
        val first = "A" to AccessoryState.Call
        val other = "B" to AccessoryState.Idle
        val settings = mutableMapOf(
            "A" to defaults.copy(connectOnPhoneWhenAccessoryCall = true), "B" to defaults
        )
        val candidates = listOf(first, other)
        assertNull(candidates.singleProximityTarget(INCOMING_CALL, settings::getValue))
        assertNull(candidates.reversed().singleProximityTarget(INCOMING_CALL, settings::getValue))
        assertEquals("A", listOf(first).singleProximityTarget(INCOMING_CALL, settings::getValue))
        settings["A"] = defaults
        assertNull(listOf(first).singleProximityTarget(INCOMING_CALL, settings::getValue))
        assertEquals("B", candidates.singleProximityTarget(INCOMING_CALL, settings::getValue))
    }

    @Test fun legacyCallImportRequiresBothTheCallFlagAndAnExplicitTrigger() {
        val address = "AA:BB:CC:DD:EE:01"
        for (call in listOf<Any?>(null, false, true, "true")) {
            for (phone in listOf(false, true)) for (media in listOf(false, true)) {
                val values = mapOf(
                    "mac_address" to address,
                    "takeover_when_call" to call,
                    "takeover_when_ringing_call" to phone,
                    "takeover_when_media_start" to media
                )
                val settings = requireNotNull(legacySettings(address, values))
                assertEquals(phone && call == true, settings.connectOnPhoneWhenAccessoryCall)
                assertEquals(media && call == true, settings.connectOnMediaWhenAccessoryCall)
                assertNull(legacySettings("AA:BB:CC:DD:EE:02", values))
            }
        }
    }
}
