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

    @Test fun oldPixelSizesRemainManualAndEachViewCanOptInSeparately() {
        val settings = IslandSettings(expandedWidth = 1102f, compactHeight = 70f)
        val old = Converters.cbor.encodeToByteArray(mapOf("expandedWidth" to 1102f, "compactHeight" to 70f))
        assertEquals(settings, Converters.bytesToIslandSettings(old))
        for (mask in 0..3) {
            val edited = settings.copy(autoSizeCompact = mask and 1 != 0, autoSizeExpanded = mask and 2 != 0)
            val read = Converters.bytesToIslandSettings(Converters.islandSettingsToByte(edited))
            assertEquals(edited, read)
            assertEquals(settings, read.copy(autoSizeExpanded = false, autoSizeCompact = false))
        }
    }

    @Test fun materialPresentationRoundTripsWithoutDeletingOriginalChoices() {
        val island = IslandSettings(useMaterialStyle = true, keepCompactVisible = true, expandedBorderRadius = 32f)
        val card = ProximityCardSettings(useMaterialStyle = true, useVideo = true, showConnectButton = false)
        assertEquals(island, Converters.bytesToIslandSettings(Converters.islandSettingsToByte(island)))
        assertEquals(card, Converters.bytesToProximityCardSettings(Converters.proximityCardSettingsToByte(card)))
    }
}
