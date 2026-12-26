package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.devices.CameraGesture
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

    @Test fun aLegacyCameraPackageCanBeSuggestedButSendingKeysIsAlwaysOptIn() {
        val saved = values + mapOf("camera_action" to "SINGLE_PRESS", "custom_camera_package" to " net.sourceforge.opencamera ")
        val imported = requireNotNull(legacySettings(peer, saved))
        assertEquals("net.sourceforge.opencamera", imported.cameraPackage)
        assertEquals(CameraGesture.OFF, imported.cameraGesture)
        assertNull(legacySettings(peer, saved + ("custom_camera_package" to "not a package"))!!.cameraPackage)
    }

    @Test fun preserveOverlayPreferencesIndependently() {
        val settings = requireNotNull(legacySettings(peer, values + mapOf(
            "show_island_popup" to false,
            "show_bottom_sheet_popup" to true
        )))
        assertFalse(settings.showIslandPopup)
        assertTrue(settings.showBottomSheetPopup)
    }

    @Test fun honorBothLegacyTakeoverGatesAndVolumeBounds() {
        val old = requireNotNull(legacySettings(peer, values + mapOf(
            "takeover_when_media_start" to true, "takeover_when_idle" to true,
            "takeover_when_disconnected" to false, "takeover_when_music" to true,
            "conversational_awareness_pause_music" to true,
            "conversational_awareness_both_pods_only" to true,
            "relative_conversational_awareness_volume" to false,
            "conversational_awareness_volume" to 12
        )))
        assertFalse(old.alwaysConnectWhenAccessoryDisconnected)
        assertTrue(old.connectOnMediaWhenAccessoryIdle)
        assertTrue(old.connectOnMediaWhenAccessoryMusic)
        assertFalse(old.connectOnMediaWhenAccessoryDisconnected)
        assertFalse(old.connectOnPhoneWhenAccessoryIdle)
        assertFalse(old.connectOnPhoneWhenAccessoryMusic)
        assertTrue(old.conversationAwarenessPauseMusicEnabled)
        assertTrue(old.conversationAwarenessBothBudsOnly)
        assertFalse(old.relativeConversationAwarenessVolumeEnabled)
        assertEquals(12f, old.conversationAwarenessVolume)
        assertEquals(12f, old.conversationAwarenessReducedVolume)
    }

    @Test fun noImplicitTakeoverOrInvalidVolumeOnImport() {
        val old = requireNotNull(legacySettings(peer, values + ("conversational_awareness_volume" to "loud")))
        assertEquals(43f, old.conversationAwarenessVolume)
        assertFalse(old.conversationAwarenessBothBudsOnly)
        assertFalse(old.alwaysConnectWhenAccessoryDisconnected)
        assertFalse(old.connectOnMediaWhenAccessoryIdle)
        assertFalse(old.connectOnPhoneWhenAccessoryDisconnected)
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
