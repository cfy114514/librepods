package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w720dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListValueLayoutTest : ComposeScreenTest() {
    private fun bounds(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)
        .assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    @Test fun removingIconsRestoresBothMarginsAndShowingThemDoesNotShiftTheRow() {
        var decorated by mutableStateOf(false)
        val initialPositions = mutableSetOf<Float>()
        render(DesignSystem.Apple) {
            StyledList {
                styledListItem(
                    contentText = "Volume", supportingText = "Half",
                    leadingContent = if (decorated) ({ Text("L") }) else null,
                    trailingContent = if (decorated) ({
                        Text("R", Modifier.onGloballyPositioned { initialPositions.add(it.boundsInRoot().right) })
                    }) else null
                )
                styledListItem(contentText = "Next")
            }
        }
        val label = bounds("Volume")
        val setting = bounds("Half")
        compose.runOnIdle { decorated = true }
        assertTrue(bounds("L").right < bounds("Volume").left)
        assertTrue(bounds("R").left >= bounds("Half").right)
        compose.runOnIdle { decorated = false }
        assertEquals(label, bounds("Volume"))
        assertEquals(setting, bounds("Half"))
        assertEquals("A row should not settle into place on a second layout", 1, initialPositions.size)
    }

    @Test fun aLongValueNeverPushesTheLabelUnderTheValueOrTheArrow() {
        val label = "Device name"
        val full = "Workshop headphones · left and right"
        var width by mutableStateOf(272)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var value by mutableStateOf(full)
        var presses = 0
        render(DesignSystem.Apple, fontScale = 1.7f) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.width(width.dp)) {
                    StyledList {
                        styledListItem(contentText = label, supportingText = value, onClick = { presses++ },
                            trailingContent = { Text("+") })
                    }
                }
            }
        }
        for (layout in LayoutDirection.entries) {
            compose.runOnIdle {
                direction = layout
                value = full
                width = 272
            }
            snapshot("list-long-$layout")
            val title = bounds(label)
            val report = bounds(value)
            val action = bounds("+")
            assertTrue("Label $title should precede value $report", title.bottom < report.top)
            if (layout == LayoutDirection.Ltr) {
                assertEquals(title.left, report.left, 1f)
                assertTrue(report.right <= action.left)
            } else {
                assertEquals(title.right, report.right, 1f)
                assertTrue(report.left >= action.right)
            }
            compose.runOnIdle { value = "Max" }
            compose.runOnIdle { width = 640 }
            val wideLabel = bounds(label)
            val wideValue = bounds(value)
            assertTrue(abs(wideLabel.center.y - wideValue.center.y) <= 1f)
            if (layout == LayoutDirection.Ltr) assertTrue(wideLabel.right < wideValue.left)
            else assertTrue(wideLabel.left > wideValue.right)
            compose.onNodeWithText(label).performClick()
        }
        assertEquals(2, presses)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-hdpi")
    fun unbrokenValuesAndLargeLabelsHaveSeparateLinesInAStandaloneRow() {
        val value = "90.3388000000000000.1786"
        render(DesignSystem.Apple, fontScale = 2f) {
            StyledListItem(contentText = "版本 1", supportingText = value)
        }
        val title = bounds("版本 1")
        val number = bounds(value)
        assertTrue("Label $title, value $number", title.bottom < number.top)
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }
}
