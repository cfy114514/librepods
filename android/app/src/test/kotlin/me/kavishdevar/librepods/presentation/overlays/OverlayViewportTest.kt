package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.ui.unit.Density
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import org.junit.Assert.*
import org.junit.Test

class OverlayViewportTest {
    @Test fun newInstallUsesTheSamePhysicalSizeAcrossScreenDensities() {
        val defaults = AppSettingsEntity().islandSettings
        val low = OverlayViewport(360, 740, 1f).island(defaults, true)
        val high = OverlayViewport(1440, 2960, 4f).island(defaults, true)
        assertTrue(low.expandedWidth <= 336f)
        assertTrue(low.expandedHeight in 64f..90f)
        assertEquals(low.expandedWidth, high.expandedWidth / 4f, 1f)
        assertEquals(low.expandedHeight, high.expandedHeight / 4f, 1f)
        assertEquals(low.compactWidth, high.compactWidth / 4f, 1f)
        assertEquals(low.compactHeight, high.compactHeight / 4f, 1f)
    }

    @Test fun automaticViewsRespectCutoutsTextAndBothPositionsAcrossFoldAndRotation() {
        val original = IslandSettings.adaptive().copy(
            expandedWidth = 511f, expandedHeight = 888f, compactWidth = 632f, compactHeight = 711f,
            offsetX = 9999f, offsetY = -99f
        )
        val cover = OverlayViewport(968, 2242, 3f, cutoutTop = 96)
        val sizes = listOf(
            cover,
            OverlayViewport(2242, 968, 3f, cutoutSide = 96),
            OverlayViewport(2156, 1856, 2.625f, cutoutTop = 92),
            OverlayViewport(840, 400, 2.5f, cutoutSide = 80, cutoutBottom = 60),
            OverlayViewport(526, 372, 2f, cutoutTop = 52, cutoutSide = 40)
        )
        for (viewport in sizes) for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            val display = viewport.copy(fontScale = scale)
            for (mask in 0..7) for (size in listOf(12f, 20f, 28f)) {
                val expanded = mask and 1 != 0
                val source = original.copy(fontSize = size, useMaterialStyle = mask and 2 != 0,
                    showListeningModeControl = mask and 4 != 0)
                val minimum = Density(display.density, scale).islandMinimum(source)
                val expected = if (expanded) minimum.expanded else minimum.compact
                val card = display.island(source, expanded)
                val width = if (expanded) card.expandedWidth else card.compactWidth
                val height = if (expanded) card.expandedHeight else card.compactHeight
                val room = (display.height - display.cutoutTop - display.cutoutBottom).toFloat()
                assertTrue(height in minOf(expected, room)..room)
                assertTrue((kotlin.math.abs(card.offsetX) + display.cutoutSide) * 2 + width <= display.width)
                assertEquals(display.cutoutTop.toFloat(), card.offsetY, 0f)
                val far = display.island(source.copy(offsetY = 9999f), expanded)
                assertEquals((display.height - display.cutoutBottom).toFloat(), height + far.offsetY, 0.01f)
            }
        }
        assertEquals(896f, cover.island(original, true).expandedWidth, 0f)
        assertEquals(511f, original.expandedWidth)
        assertEquals(632f, original.compactWidth)
        assertEquals(-99f, original.offsetY)
    }

    @Test fun changingOnlyTheFontSizeInvalidatesGeometryAndHeight() {
        val original = OverlayViewport(1080, 2100, 3f)
        val enlarged = original.copy(fontScale = 2f)
        val settings = IslandSettings.adaptive()
        assertNotEquals(original, enlarged)
        assertTrue(enlarged.island(settings, true).expandedHeight > original.island(settings, true).expandedHeight)
        val compactOnly = settings.copy(autoSizeExpanded = false)
        assertEquals(312f, enlarged.island(compactOnly, false).compactWidth, 0f)
        assertEquals(800f, enlarged.island(compactOnly, true).expandedWidth, 0f)
    }

    @Test fun phoneDefaultsKeepTheirOriginalGeometry() {
        val phone = OverlayViewport(1080, 2400, 3f)
        assertEquals(IslandSettings(), phone.island(IslandSettings(), true))
        assertEquals(IslandSettings(), phone.island(IslandSettings(), false))
        assertEquals(ProximityCardSettings(), phone.card(ProximityCardSettings()))
    }

    @Test fun rotationConstrainsWidthAndHeightWithoutRewritingPortraitSettings() {
        val saved = ProximityCardSettings(width = 2180f, height = 1300f, offsetY = 200f)
        val portrait = OverlayViewport(1080, 2400, 3f)
        val landscape = OverlayViewport(2400, 1080, 3f)
        assertEquals(1080f, portrait.card(saved).width, 0f)
        assertEquals(saved.copy(width = 1200f, height = 1080f, offsetY = 0f), landscape.card(saved))
        assertEquals(1300f, portrait.card(saved).height, 0f)
        assertEquals(200f, portrait.card(saved).offsetY, 0f)
    }

    @Test fun foldAndUnfoldKeepBothIslandStatesInsideTheCurrentDisplay() {
        val inner = OverlayViewport(2208, 1840, 2.5f)
        val cover = OverlayViewport(720, 1680, 3f)
        val saved = IslandSettings(expandedWidth = 1800f, compactWidth = 600f, offsetX = -700f)
        assertEquals(1000f, inner.island(saved, true).expandedWidth, 0f)
        assertEquals(-604f, inner.island(saved, true).offsetX, 0f)
        assertEquals(720f, cover.island(saved, true).expandedWidth, 0f)
        assertEquals(0f, cover.island(saved, true).offsetX, 0f)
        assertEquals(-60f, cover.island(saved, false).offsetX, 0f)
        assertEquals(60f, cover.island(saved.copy(offsetX = 700f), false).offsetX, 0f)
        assertEquals(1800f, saved.expandedWidth, 0f)
    }

    @Test fun zeroOrInvalidDimensionsNeverProduceAnOffscreenWindow() {
        val size = OverlayViewport(320, 400, 2f)
        for (material in listOf(false, true)) {
            val source = IslandSettings.adaptive().copy(useMaterialStyle = material, fontSize = Float.NaN)
            val fitted = size.island(source, true)
            assertTrue(fitted.expandedWidth in 1f..320f && fitted.expandedHeight in 1f..400f)
            assertTrue(fitted.offsetX.isFinite() && fitted.offsetY.isFinite())
        }
        val island = size.island(IslandSettings(expandedWidth = 0f, expandedHeight = 900f,
            offsetX = Float.NaN, offsetY = Float.POSITIVE_INFINITY), true)
        assertEquals(320f, island.expandedWidth, 0f)
        assertEquals(400f, island.expandedHeight, 0f)
        assertEquals(0f, island.offsetX, 0f)
        assertEquals(0f, island.offsetY, 0f)
        val card = size.card(ProximityCardSettings(width = Float.NaN, height = 0f))
        assertTrue(card.width in 1f..320f)
        assertTrue(card.height in 1f..400f)
    }
    @Test fun placementReservesTextControlsAndTheActiveHeightAtEveryEdge() {
        var cases = 0
        for (factor in listOf(1f, 1.5f, 2f, 2.625f, 3f, 4f)) {
            for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
                val density = Density(factor, scale)
                for ((w, h) in listOf(280 to 640, 540 to 260, 720 to 280, 960 to 840, 1280 to 780)) {
                    val display = OverlayViewport((w * factor).toInt(), (h * factor).toInt(), factor)
                    for (mask in 0..15) for (size in listOf(12f, 14f, 16f, 20f, 24f, 28f)) {
                        val expanded = mask and 1 != 0
                        val source = IslandSettings(useMaterialStyle = mask and 2 != 0,
                            showListeningModeControl = mask and 4 != 0, fontSize = size,
                            expandedHeight = 1f, compactHeight = 1f,
                            offsetX = if (mask and 8 == 0) -99999f else 99999f, offsetY = 99999f)
                        val minimum = density.islandMinimum(source)
                        val card = display.island(source, expanded, minimum)
                        val height = if (expanded) card.expandedHeight else card.compactHeight
                        val width = if (expanded) card.expandedWidth else card.compactWidth
                        val requested = if (expanded) minimum.expanded else minimum.compact
                        assertEquals(minOf(requested, display.height.toFloat()), height, 0.01f)
                        assertTrue(kotlin.math.abs(card.offsetX) * 2 + width <= display.width)
                        assertEquals(display.height.toFloat(), height + card.offsetY, 0.01f)
                        assertEquals(99999f, source.offsetY, 0f)
                        cases++
                    }
                }
            }
        }
        assertEquals(11_520, cases)
    }
}
