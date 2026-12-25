package me.kavishdevar.librepods.presentation.overlays

import kotlinx.serialization.encodeToByteArray
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.database.Converters
import org.junit.Assert.*
import org.junit.Test

class OverlaySettingsTest {
    @Test fun existingCborSettingsKeepTheirOriginalPresentation() {
        val island = Converters.cbor.encodeToByteArray(mapOf("enableExpanded" to false))
        val card = Converters.cbor.encodeToByteArray(mapOf("useVideo" to true))
        assertEquals(IslandSettings(enableExpanded = false), Converters.bytesToIslandSettings(island))
        assertEquals(ProximityCardSettings(useVideo = true), Converters.bytesToProximityCardSettings(card))
        assertFalse(IslandSettings().useMaterialStyle)
        assertFalse(ProximityCardSettings().useMaterialStyle)
    }

    @Test fun materialPresentationRoundTripsWithoutDeletingOriginalChoices() {
        val island = IslandSettings(useMaterialStyle = true, keepCompactVisible = true, expandedBorderRadius = 32f)
        val card = ProximityCardSettings(useMaterialStyle = true, useVideo = true, showConnectButton = false)
        assertEquals(island, Converters.bytesToIslandSettings(Converters.islandSettingsToByte(island)))
        assertEquals(card, Converters.bytesToProximityCardSettings(Converters.proximityCardSettingsToByte(card)))
    }
}
