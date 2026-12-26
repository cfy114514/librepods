package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceWindowTest {
    @Test fun narrowOrShortWindowsStaySinglePaneAndExtraLargeScreensStayBounded() {
        assertNull(deviceWindow(759.dp, 880.dp, true).navigation)
        assertNull(deviceWindow(900.dp, 390.dp, true).navigation)
        assertNull(deviceWindow(800.dp, 780.dp, true, fontScale = 2f).navigation)
        assertNull(deviceWindow(1100.dp, 830.dp, false).navigation)
        assertNotNull(deviceWindow(760.dp, 600.dp, true).navigation)
        val desktop = deviceWindow(2400.dp, 1100.dp, true)
        assertEquals(840.dp, desktop.content.width)
        assertEquals(580.dp, desktop.navigation!!.left)
    }

    @Test fun hingesUseWindowCoordinatesAndSplitOnlyWhenBothPanesAreUsable() {
        val gap = FoldGap(true, 408.dp, 434.dp)
        val plan = deviceWindow(890.dp, 800.dp, true, gap = gap)
        assertEquals(408.dp, plan.navigation!!.width)
        assertEquals(434.dp, plan.content.left)
        val mirrored = deviceWindow(890.dp, 800.dp, true, rtl = true, gap = gap)
        assertEquals(plan.content, mirrored.navigation)
        assertEquals(plan.navigation, mirrored.content)
        val narrow = deviceWindow(580.dp, 850.dp, true, gap = gap)
        assertNull(narrow.navigation)
        assertEquals(408.dp, narrow.content.width)
        val tabletop = deviceWindow(900.dp, 800.dp, true, gap = FoldGap(false, 360.dp, 376.dp))
        assertTrue(tabletop.tabletop)
        assertEquals(376.dp, tabletop.content.top)
        assertEquals(360.dp, tabletop.navigation!!.height)
    }

    @Test fun zeroWidthSeparatorsAreRespectedButOutdatedCoordinatesAreIgnored() {
        val flat = deviceWindow(850.dp, 640.dp, true)
        assertEquals(flat, deviceWindow(850.dp, 640.dp, true, gap = FoldGap(true, 940.dp, 940.dp)))
        assertEquals(flat, deviceWindow(850.dp, 640.dp, true, gap = FoldGap(false, 290.dp, 270.dp)))
        val folded = deviceWindow(850.dp, 640.dp, true, gap = FoldGap(true, 425.dp, 425.dp))
        assertEquals(425.dp, folded.content.left)
        assertEquals(425.dp, folded.navigation!!.width)
    }

    @Test fun resizingNeverOverlapsNavigationOrPutsControlsOnAHinge() {
        var checked = 0
        for (w in 280..1880 step 40) for (h in listOf(260, 320, 440, 580, 740, 1000, 1400)) {
            val width = w.dp
            val height = h.dp
            val gaps = buildList {
                add(null)
                for (vertical in listOf(false, true)) {
                    val extent = if (vertical) width else height
                    for (fraction in listOf(0.28f, 0.50f, 0.65f)) {
                        add(FoldGap(vertical, extent * fraction, extent * fraction + 16.dp))
                    }
                }
            }
            for (gap in gaps) for (rtl in listOf(false, true)) for (allow in listOf(false, true)) {
                for (scale in listOf(1f, 1.5f, 2f)) {
                    val window = deviceWindow(width, height, allow, rtl, scale, gap)
                    val content = window.content
                    val navigation = window.navigation
                    if (!allow) assertNull(navigation)
                    if (navigation != null) {
                        assertTrue(navigation.left + navigation.width <= content.left + .01.dp ||
                            content.left + content.width <= navigation.left + .01.dp ||
                            navigation.top + navigation.height <= content.top + .01.dp)
                    }
                    for (pane in listOfNotNull(content, navigation)) {
                        assertTrue(pane.width > 0.dp && pane.height > 0.dp)
                        assertTrue(pane.left >= 0.dp && pane.top >= 0.dp)
                        assertTrue(pane.left + pane.width <= width + .01.dp)
                        assertTrue(pane.top + pane.height <= height + .01.dp)
                        if (gap != null) {
                            val start = if (gap.vertical) pane.left else pane.top
                            val size = if (gap.vertical) pane.width else pane.height
                            assertTrue(start >= gap.end || start + size <= gap.start + .01.dp)
                        }
                    }
                    checked++
                }
            }
        }
        assertEquals(24_108, checked)
    }
}
