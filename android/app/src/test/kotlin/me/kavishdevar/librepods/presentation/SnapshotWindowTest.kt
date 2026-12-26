package me.kavishdevar.librepods.presentation

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.graphics.Color as UiColor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w380dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnapshotWindowTest : ComposeScreenTest() {
    @Test fun directRedrawUsesTheSelectedRegion() = verifyCrop(dialog = false)

    @Test fun directRedrawUsesTheDialogWindow() = verifyCrop(dialog = true)

    private fun verifyCrop(dialog: Boolean) {
        renderRaw {
            Box(Modifier.fillMaxSize().background(UiColor.Green), contentAlignment = Alignment.Center) {
                if (dialog) Dialog(onDismissRequest = {}) { Swatch() } else Swatch()
            }
        }
        val node = compose.onNodeWithTag("swatch")
        val empty = mutableListOf<Bitmap>()
        val image = renderedSnapshot("swatch", redraw = { node.drawWindowRegion() }) {
            Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888).also { empty.add(it) }
        }
        try {
            assertEquals(2, empty.size)
            assertTrue(empty.all { it.isRecycled })
            assertEquals(100, image.width)
            assertEquals(60, image.height)
            assertEquals(Color.BLUE, image.getPixel(20, 20))
            assertEquals(Color.RED, image.getPixel(80, 20))
        } finally {
            image.recycle()
        }
    }

    @androidx.compose.runtime.Composable
    private fun Swatch() {
        Row(Modifier.testTag("swatch")) {
            Box(Modifier.size(25.dp, 30.dp).background(UiColor.Blue))
            Box(Modifier.size(25.dp, 30.dp).background(UiColor.Red))
        }
    }
}
