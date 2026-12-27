package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.drawWindowRegion
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StyledListSurfaceTest : ComposeScreenTest() {
    @Test fun appleLabelsInheritTheirSurroundings() = checkLabels(DesignSystem.Apple)

    @Test fun materialHeadingsInheritTheirSurroundings() = checkLabels(DesignSystem.Material)

    @Test fun explicitLabelBackgroundStillPaintsThePaddedArea() =
        checkLabels(DesignSystem.Apple, Color.Yellow)

    private fun checkLabels(system: DesignSystem, background: Color = Color.Unspecified) {
        val page = Color(0xffaaccee)
        render(system) {
            Column(Modifier.fillMaxWidth().background(page)) {
                StyledList(title = "Title", description = "Note", surfaceColor = background) {
                    styledListItem(contentText = "Setting")
                }
            }
        }
        val frame = compose.onRoot().drawWindowRegion()
        try {
            fun checkLine(label: String) {
                val y = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center.y.toInt()
                // Compare the margin beside the text and the unused end of the line.
                val expected = if (background == Color.Unspecified) page else background
                assertEquals("Beside $label", expected.toArgb(), frame.getPixel(4, y))
                assertEquals("Beyond $label", page.toArgb(), frame.getPixel(frame.width - 4, y))
            }
            checkLine("Title")
            if (system == DesignSystem.Apple) checkLine("Note")
        } finally {
            frame.recycle()
        }
    }
}
