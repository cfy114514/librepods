package me.kavishdevar.librepods.presentation.design

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w370dp-h910dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeContrastTest : ComposeScreenTest() {
    @Test fun theThemeSetsTheDefaultForegroundAndSurfacesKeepTheirOwnForeground() {
        val themes = DesignSystem.entries.flatMap { design ->
            ColorStyle.entries.flatMap { color ->
                listOf(false, true).map { dark -> Design(system = design, colorStyle = color) to dark }
            }
        }
        renderRaw {
            Column {
                for ((design, dark) in themes) {
                    LibrePodsTheme(darkTheme = dark, design = design) {
                        val colors = MaterialTheme.colorScheme
                        val name = "${design.system} ${design.colorStyle} $dark"
                        assertEquals(name, colors.onSurface, LocalContentColor.current)
                        Text(name, Modifier.background(colors.surface).padding(3.dp))
                        Surface(color = colors.primary) {
                            assertEquals(name, colors.onPrimary, LocalContentColor.current)
                            Text("Action $name", Modifier.padding(3.dp))
                        }
                    }
                }
            }
        }
        for ((design, dark) in themes) {
            val name = "${design.system} ${design.colorStyle} $dark"
            compose.onNodeWithText(name).assertReadableText(name)
            compose.onNodeWithText("Action $name").assertReadableText("Action $name")
        }
    }
}
