package me.kavishdevar.librepods.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootlessSupportTest {
    @Test
    fun android16PixelBuildsRequireTheRecognizedPrefix() {
        assertTrue(supportsDirectBluetooth(36, "Google", "CP1A.260305.001"))
        assertFalse(supportsDirectBluetooth(36, "Google", "BP4A.251205.001"))
        assertFalse(supportsDirectBluetooth(36, "Google", "test-CP1A"))
        assertFalse(supportsDirectBluetooth(36, "other", "CP1A.260305.001"))
        assertFalse(supportsDirectBluetooth(35, "Google", "CP1A.260305.001"))
    }

    @Test
    fun android16FamilyIsCaseInsensitiveAndKeepsTheMinimumVersion() {
        for (brand in listOf("OnePlus", "OPPO", "realme", "RealMe")) {
            assertTrue(brand, supportsDirectBluetooth(36, brand, "other"))
            assertFalse(brand, supportsDirectBluetooth(35, brand, "other"))
        }
        assertFalse(supportsDirectBluetooth(36, "OnePlus-compatible", "other"))
    }

    @Test
    fun android17AndLaterDoNotNeedASpecificManufacturerOrBuild() {
        for (sdk in 37..38) {
            for (brand in listOf("Google", "OPPO", "other", "")) {
                assertTrue("$sdk $brand", supportsDirectBluetooth(sdk, brand, ""))
            }
        }
    }
}
