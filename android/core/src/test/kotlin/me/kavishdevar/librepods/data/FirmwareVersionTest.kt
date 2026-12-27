package me.kavishdevar.librepods.data

import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import me.kavishdevar.librepods.core.devices.AppleMetadata
import org.junit.Assert.*
import org.junit.Test

class FirmwareVersionTest {
    @Test fun decimalFirmwareDoesNotTurnOnFeaturesFromLaterGenerations() {
        assertEquals(6, AppleMetadata(version3 = "6619472").firmwareMajor)
        assertEquals(8, AppleMetadata(version3 = "8454800").firmwareMajor)
        assertEquals(9, AppleMetadata(version3 = "9442752").firmwareMajor)
        assertEquals(9, AppleMetadata(version3 = "9441861").firmwareMajor)
    }

    @Test fun partialOrUnrecognizedReportsCannotUnlockCustomEq() {
        for (invalid in listOf("944275", "9442752junk", "9442752\u0000", "9A", "9A00", "9A12extra",
            "9999999", "99999999", "09A348", "9.10rc", "999", "0", "0Z0", "9A-10", "+9442752", "99A500",
            "９４４２７５２", "9A348\n9A350", "9A348x99", "  ", "90.3388000000000000.1786")) {
            assertNull(invalid, AppleMetadata(version3 = invalid).firmwareMajor)
        }
    }

    @Test fun resolveBuildNamesWithoutChangingTheSavedIdentity() {
        for ((raw, name) in listOf(
            "6619472" to "6F21", "8394304" to "8A356", "8454768" to "8B39",
            "8454800" to "8B41", "9441861" to "9A292e", "9442752" to "9A348",
            "9442784" to "9A350", "9503393" to "9B42a"
        )) {
            val device = AppleMetadata(version3 = raw)
            assertEquals(raw, name, device.firmwareVersion)
            assertEquals(name, device.copy(version3 = " $name ").firmwareVersion)
            assertEquals(name, device.copy(version3 = " $raw ").firmwareVersion)
            val bytes = Cbor.encodeToByteArray(device)
            val text = bytes.decodeToString()
            assertTrue(text.contains(raw))
            assertFalse(text.contains(name))
            assertFalse(text.contains("firmware"))
            val loaded = Cbor.decodeFromByteArray<AppleMetadata>(bytes)
            assertEquals(raw, loaded.version3)
            assertEquals(name, loaded.firmwareVersion)
        }
        assertEquals("6.8.8", AppleMetadata(version3 = "6.8.8").firmwareVersion)
    }

    @Test fun parseFirmwarePrefix() {
        assertEquals(8, AppleMetadata(version3 = "8A100").firmwareMajor)
        assertEquals(10, AppleMetadata(version3 = " 10B123").firmwareMajor)
    }

    @Test fun malformedFirmwareDoesNotCrashSettings() {
        for (version in listOf("", "unknown", "99999999999999999")) {
            assertNull(AppleMetadata(version3 = version).firmwareMajor)
        }
    }
}
