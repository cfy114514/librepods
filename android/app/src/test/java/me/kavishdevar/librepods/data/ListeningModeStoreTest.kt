package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class ListeningModeStoreTest {
    private val selected = "AA:BB:CC:DD:EE:FF"
    private val other = "11:22:33:44:55:66"
    private fun values(model: String, owner: String = selected, off: Boolean = false) = mapOf(
        "mac_address" to selected, "airpods_model_address" to selected,
        "airpods_model_number" to model, OFF_LISTENING_MODE_OWNER to owner,
        "off_listening_mode" to off
    )
    @Test fun knownOwnerPreservesEnabledAndDisabledValuesWithCanonicalAddresses() {
        assertFalse(cachedOffListeningMode(values("A2084", owner = selected.lowercase())))
        assertTrue(cachedOffListeningMode(values("A2084", off = true) + ("mac_address" to selected.lowercase())))
    }
    @Test fun missingUnknownAndOtherPeerOwnersDoNotReuseTheirOption() {
        for (owner in listOf("", "invalid", other)) assertTrue(cachedOffListeningMode(values("A2084", owner)))
        val snapshot = values("A2084")
        assertTrue(cachedOffListeningMode(snapshot + ("mac_address" to "")))
        assertTrue(cachedOffListeningMode(snapshot + ("off_listening_mode" to null)))
    }
    @Test fun bothAirPodsFiveVariantsUseOnlyTheirOwnedOption() {
        for (model in listOf("A3531", "A3439")) {
            assertEquals(listOf(3, 4, 2), cachedListeningModes(values(model)))
            assertEquals(listOf(1, 3, 4, 2), cachedListeningModes(values(model, other)))
            assertEquals(listOf(1, 3, 4, 2), cachedListeningModes(values(model, off = true)))
        }
    }
    @Test fun snapshotRequiresModelOwnershipEvenWhenOffOptionBelongsToPeer() {
        assertTrue(cachedListeningModes(values("A3531") + ("airpods_model_address" to other)).isEmpty())
        assertTrue(cachedListeningModes(values("unknown")).isEmpty())
    }
    @Test fun missingOrWrongTypedLegacyValuesCannotHideOffOnNewPeers() {
        assertTrue(cachedOffListeningMode(values("A3531") - OFF_LISTENING_MODE_OWNER))
        assertTrue(cachedOffListeningMode(values("A3531") + ("off_listening_mode" to "false")))
        assertTrue(cachedOffListeningMode(emptyMap<String, Any>()))
    }

    @Test fun liveReplyPrecedesTheCacheAndDoesNotAuthorizeAnotherPeersModel() {
        val cached = values("A3531")
        assertEquals(listOf(1, 3, 4, 2), cachedListeningModes(cached, deviceValue = byteArrayOf(1, 0)))
        assertEquals(listOf(3, 4, 2), cachedListeningModes(cached, deviceValue = byteArrayOf()))
        assertEquals(listOf(3, 4, 2), cachedListeningModes(cached, allowOff = false, deviceValue = byteArrayOf(1)))
        assertFalse(cachedOffListeningMode(values("A3531", other), byteArrayOf(-1, 1)))
        val otherModel = cached + ("airpods_model_address" to other)
        assertTrue(cachedOffListeningMode(otherModel, byteArrayOf(1)))
        assertTrue(cachedListeningModes(otherModel, deviceValue = byteArrayOf(1)).isEmpty())
    }

    @Test fun ownedOptionsRequireCanonicalAddressesEvenWhenTheRawOwnersAreEqual() {
        val cached = values("A2084", "\u00a0${selected.lowercase()}\u00a0")
        assertEquals(listOf(3, 2), cachedListeningModes(cached))
        val malformed = "AA:BB:CC:DD:EE:FG"
        val invalid = cached + mapOf("mac_address" to malformed, "airpods_model_address" to malformed,
            OFF_LISTENING_MODE_OWNER to malformed)
        assertTrue(cachedOffListeningMode(invalid))
        assertTrue(cachedListeningModes(invalid).isEmpty())
    }
}
