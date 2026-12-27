package me.kavishdevar.librepods.presentation.design

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontVariation
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RobotoFlexTypographyTest : ComposeScreenTest() {
    @Test fun expressiveTitleAddsInkWithoutChangingTheTextWidth() {
        val ungraded = FontFamily(
            Font(R.font.roboto_flex, variationSettings = FontVariation.Settings(FontVariation.weight(800)))
        )
        lateinit var straight: Typeface
        lateinit var title: Typeface
        render {
            val resolver = LocalFontFamilyResolver.current
            fun resolve(family: FontFamily?) =
                resolver.resolve(family, fontSynthesis = FontSynthesis.None).value as Typeface
            straight = resolve(ungraded)
            title = resolve(MaterialTheme.typography.titleLarge.fontFamily)
        }
        val reference = draw(straight)
        val graded = draw(title)
        assertEquals(reference.first, graded.first, 1f)
        assertTrue("Reference $reference, title $graded", graded.second > reference.second)
    }

    private fun draw(face: Typeface): Pair<Float, Long> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = 72f
        }
        val text = "LibrePods"
        val image = Bitmap.createBitmap(500, 96, Bitmap.Config.ARGB_8888)
        Canvas(image).drawText(text, 6f, 76f, paint)
        val argb = IntArray(image.width * image.height)
        image.getPixels(argb, 0, image.width, 0, 0, image.width, image.height)
        image.recycle()
        return paint.measureText(text) to argb.sumOf { (it ushr 24).toLong() }
    }
}
