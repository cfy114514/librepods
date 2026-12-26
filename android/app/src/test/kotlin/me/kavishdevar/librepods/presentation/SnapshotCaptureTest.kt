package me.kavishdevar.librepods.presentation

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnapshotCaptureTest {
    private fun frame(color: Int = Color.WHITE) =
        Bitmap.createBitmap(64, 93, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test fun emptyFirstWindowIsRetiredAndTheActualFrameIsSaved() {
        val window = frame()
        val visible = frame().apply { setPixel(width - 1, height - 1, Color.BLUE) }
        var draws = 0
        val result = renderedSnapshot("first") { if (draws++ == 0) window else visible }
        assertTrue(window.isRecycled)
        assertSame(visible, result)
        assertFalse(result.isRecycled)
        assertEquals(2, draws)
        result.recycle()
    }

    @Test fun aRealFrameNeedsNoExtraDraw() {
        var draws = 0
        val result = renderedSnapshot("first") {
            draws++
            frame().apply { setPixel(0, 0, Color.BLACK) }
        }
        assertEquals(1, draws)
        result.recycle()
    }

    @Test fun blankScreensFailWithThePageNameAndDoNotLeakBitmaps() {
        val attempts = mutableListOf<Bitmap>()
        val error = assertThrows(IllegalStateException::class.java) {
            renderedSnapshot("head-media") {
                frame(if (attempts.isEmpty()) Color.TRANSPARENT else Color.DKGRAY).also { attempts.add(it) }
            }
        }
        assertTrue(error.message.orEmpty().contains("head-media"))
        assertEquals(2, attempts.size)
        assertTrue(attempts.all { it.isRecycled })
    }

    @Test fun anIndependentRedrawMustAlsoContainVisibleDetail() {
        val retry = frame()
        val error = assertThrows(IllegalStateException::class.java) {
            renderedSnapshot("missing", redraw = { retry }) { frame() }
        }
        assertTrue(error.message.orEmpty().contains("missing"))
        assertTrue(retry.isRecycled)
    }
}
