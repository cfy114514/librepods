package me.kavishdevar.librepods.presentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** A real themed tree with an optional font override and opt-in image capture. */
abstract class ComposeScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    protected lateinit var host: ActivityController<ComponentActivity>

    protected fun render(
        design: DesignSystem = DesignSystem.Material,
        fontScale: Float? = null,
        content: @Composable () -> Unit
    ) = renderRaw(fontScale) { LibrePodsTheme(design = Design(system = design), content = content) }

    protected fun renderRaw(fontScale: Float? = null, content: @Composable () -> Unit) {
        host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        host.get().setContent {
            val density = LocalDensity.current
            val override = fontScale?.let { Density(density.density, it) } ?: density
            CompositionLocalProvider(LocalDensity provides override, content = content)
        }
        compose.waitForIdle()
    }

    // This empty Compose rule hosts an Activity built by Robolectric. LaunchedEffect's
    // delay runs on the Android main looper, independently of the test frame clock.
    protected fun advanceUiBy(millis: Long) {
        var remaining = millis
        while (remaining > 0) {
            val step = minOf(remaining, 16L)
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(step, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(step, ignoreFrameDuration = true)
            remaining -= step
        }
        compose.waitForIdle()
    }

    protected fun row(label: Int) = compose.onNodeWithText(host.get().getString(label))

    protected fun snapshot(name: String) = compose.onRoot().saveSnapshot(name)

    @After fun close() {
        if (::host.isInitialized) host.pause().stop().destroy()
    }
}

internal fun SemanticsNodeInteraction.saveSnapshot(name: String) {
    val folder = System.getenv("LIBREPODS_SCREENSHOT_DIR") ?: return
    val bitmap = renderedSnapshot(name, redraw = {
        println("Drawing the window directly after two empty captures of $name on SDK ${Build.VERSION.SDK_INT}")
        drawWindowRegion()
    }) { captureToImage().asAndroidBitmap() }
    try {
        val file = File(folder, "$name-sdk${Build.VERSION.SDK_INT}.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally {
        bitmap.recycle()
    }
}

/** Draw the same cropped region of this window, including a dialog's own decor if present.
 * Robolectric's API 37 hardware renderer can return an empty PixelCopy twice in a row.
 * Do not switch the global PixelCopy mode or advance the screen's animations to work around it. */
internal fun SemanticsNodeInteraction.drawWindowRegion(): Bitmap {
    val node = fetchSemanticsNode()
    val decor = (node.root as ViewRootForTest).view.rootView
    val bounds = node.boundsInWindow
    val origin = IntArray(2).also { decor.getLocationInWindow(it) }
    val frame = Bitmap.createBitmap(
        bounds.width.roundToInt(), bounds.height.roundToInt(), Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(frame)
    try {
        canvas.translate(origin[0] - bounds.left, origin[1] - bounds.top)
        decor.draw(canvas)
        return frame
    } catch (failure: Throwable) {
        frame.recycle()
        throw failure
    } finally {
        canvas.setBitmap(null)
    }
}

/** Never publish an all-one-color screenshot, even if the semantics checks passed. */
internal fun renderedSnapshot(name: String, redraw: (() -> Bitmap)? = null, capture: () -> Bitmap): Bitmap {
    repeat(if (redraw == null) 2 else 3) { attempt ->
        if (attempt > 0) shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        val frame = if (attempt == 2) checkNotNull(redraw)() else capture()
        // Read a row at a time. Most screens have detail near the top.
        val row = IntArray(frame.width)
        val background = frame.getPixel(0, 0)
        for (y in 0 until frame.height) {
            frame.getPixels(row, 0, frame.width, 0, y, frame.width, 1)
            if (row.any { it != background }) return frame
        }
        frame.recycle()
    }
    error("Uniform screenshot after another draw: $name on SDK ${Build.VERSION.SDK_INT}")
}

/** Use on a single text node with a solid background, including its surrounding whitespace.
 * A semantics text match alone cannot catch black text drawn on a nearly black surface. */
internal fun SemanticsNodeInteraction.assertReadableText(label: String = "Text") {
    val pixels = captureToImage().toPixelMap()
    val counts = IntArray(256)
    for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
        val bin = (pixels[x, y].luminance() * 255).toInt().coerceIn(counts.indices)
        counts[bin]++
    }
    // Ignore single-pixel outliers and sample both the dark and light ends of the text image.
    fun end(indices: IntProgression): Double {
        var count = 0
        val minimum = (pixels.width * pixels.height / 200).coerceAtLeast(1)
        for (bin in indices) {
            count += counts[bin]
            if (count >= minimum) return bin / 255.0
        }
        error("No pixels in text capture")
    }
    val contrast = (end(counts.indices.reversed()) + 0.05) / (end(counts.indices) + 0.05)
    assertTrue("$label rendered contrast $contrast", contrast >= 4.5)
}
