package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.legacySettings
import org.junit.Assert.*
import org.junit.Test

class LegacySettingsTest {
    private val peer = "AA:BB:CC:DD:EE:01"
    private val values = mapOf(
        "mac_address" to peer.lowercase(),
        "automatic_ear_detection" to false,
        "left_long_press_action" to "CUSTOM_SHORTCUT",
        "right_long_press_action" to "DIGITAL_ASSISTANT"
    )

    @Test fun preserveOverlayPreferencesIndependently() {
        val settings = requireNotNull(legacySettings(peer, values + mapOf(
            "show_island_popup" to false,
            "show_bottom_sheet_popup" to true
        )))
        assertFalse(settings.showIslandPopup)
        assertTrue(settings.showBottomSheetPopup)
    }

    @Test fun requireAddressMatch() {
        assertNull(legacySettings("AA:BB:CC:DD:EE:02", values))
        assertNull(legacySettings(peer, values - "mac_address"))
    }

    @Test fun rejectInvalidTargets() {
        val result = requireNotNull(legacySettings(peer, values + ("left_long_press_shortcut" to "broken")))
        assertEquals(StemAction.CYCLE_listening_mode_MODES, result.leftLongPressAction)
        assertNull(result.leftShortcut)
        assertEquals(StemAction.DIGITAL_ASSISTANT, result.rightLongPressAction)
        assertFalse(result.earDetectionEnabled)
    }

    @Test fun importValidShortcut() {
        val encoded = requireNotNull(StemShortcutCodec.encode(StemShortcutTarget.App("org.example.test")))
        val result = requireNotNull(legacySettings(peer, values + ("left_long_press_shortcut" to encoded)))
        assertEquals(StemAction.CUSTOM_SHORTCUT, result.leftLongPressAction)
        assertEquals(encoded, result.leftShortcut)
    }
}
