package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.devices.AppleMetadata
import org.junit.Assert.*
import org.junit.Test

class FirmwareVersionTest {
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
