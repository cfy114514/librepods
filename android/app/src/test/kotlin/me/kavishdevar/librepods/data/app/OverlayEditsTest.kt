package me.kavishdevar.librepods.data.app

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayEditsTest {
    private val base = IslandSettings(useMaterialStyle = true, enableExpanded = false)
    private val compact = base.copy(
        compactBackgroundAlpha = 0.76f, compactUseMonochrome = true, compactOpenAppOnTap = false,
        keepCompactVisible = true, compactBatteryStyle = OverlayBatteryStyle.NONE, compactBorderWidth = 3f,
        compactBorderRadius = 4f
    )
    private val expanded = base.copy(
        expandedBackgroundAlpha = 0.5f, expandedUseMonochrome = true, expandedOpenAppOnTap = true,
        showListeningModeControl = true, expandedBatteryStyle = OverlayBatteryStyle.TEXT, expandedBorderWidth = 4f,
        expandedBorderRadius = 5f, fontSize = 19f
    )

    @Test fun compactAndExpandedAppearanceResetsLeaveGlobalFlagsAndGeometryAlone() {
        val both = compact.withExpandedAppearance(expanded)
        assertEquals(both, expanded.withCompactAppearance(compact))
        val edits = both.copy(compactHeight = 32f, expandedWidth = 144f, offsetX = -42f)
        assertEquals(expanded.copy(compactHeight = 32f, expandedWidth = 144f, offsetX = -42f),
            edits.withCompactAppearance(IslandSettings()))
        assertEquals(compact.copy(compactHeight = 32f, expandedWidth = 144f, offsetX = -42f),
            edits.withExpandedAppearance(IslandSettings()))
    }

    @Test fun geometryRestoresSharedOffsetsAndOnlyTheActiveIslandsSize() {
        val edits = compact.copy(offsetX = 93f, offsetY = 21f, compactHeight = 79f,
            compactWidth = 214f, expandedHeight = 323f, expandedWidth = 350f)
        assertEquals(compact.copy(compactHeight = 79f, compactWidth = 214f),
            edits.withExpandedGeometry(IslandSettings()))
        assertEquals(compact.copy(expandedHeight = 323f, expandedWidth = 350f),
            edits.withCompactGeometry(IslandSettings()))
        assertEquals(compact.copy(autoSizeExpanded = true, compactHeight = 79f, compactWidth = 214f),
            edits.withExpandedGeometry(IslandSettings.adaptive()))
        assertEquals(compact.copy(autoSizeCompact = true, expandedHeight = 323f, expandedWidth = 350f),
            edits.withCompactGeometry(IslandSettings.adaptive()))
    }

    @Test fun editingTheCardDoesNotRollBackAnIncomingChangeInTheOtherPage() {
        val defaults = ProximityCardSettings()
        val geometry = defaults.copy(width = 123f, height = 45f, offsetY = 1f, centerOnTablet = false)
        val look = defaults.copy(
            backgroundAlpha = 0.33f, showCloseButton = false, showConnectButton = false,
            useVideo = true, requireBothBudsInCase = false, borderWidth = 0.45f,
            borderRadius = 4f, useMaterialStyle = true
        )
        val edits = geometry.withCardAppearance(look)
        assertEquals(edits, look.withCardGeometry(geometry))
        assertEquals(look, edits.withCardGeometry(defaults))
        assertEquals(geometry, edits.withCardAppearance(defaults))
        assertEquals(defaults, edits.withCardAppearance(defaults).withCardGeometry(defaults))
    }
}
