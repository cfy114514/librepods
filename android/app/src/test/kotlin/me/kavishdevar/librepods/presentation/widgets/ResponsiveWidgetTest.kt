package me.kavishdevar.librepods.presentation.widgets

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.os.Parcel
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

// Ask the Robolectric framework to select the RemoteViews as a launcher would on resize.
internal fun RemoteViews.forHost(context: Context, width: Int, height: Int) =
    RemoteViews::class.java.getMethod("getRemoteViewsToApply", Context::class.java, SizeF::class.java)
        .invoke(this, context, SizeF(width.toFloat(), height.toFloat())) as RemoteViews

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ResponsiveWidgetTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val target = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 6, "Studio", true, listOf(1, 3, 4, 2), 3)
    private val buds = listOf(DisplayBattery(4, 100), DisplayBattery(2, 61, charging = true),
        DisplayBattery(8, 100, historical = true))
    private val phone = DisplayBattery(0, 90, charging = true)
    private val modes = mapOf(1 to R.id.widget_off_button, 3 to R.id.widget_transparency_button,
        4 to R.id.widget_adaptive_button, 2 to R.id.widget_anc_button)
    private val labels = listOf(R.id.left_battery_widget, R.id.right_battery_widget, R.id.case_battery_widget,
        R.id.phone_battery_widget)

    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).roundToInt()

    private fun RemoteViews.render(width: Int, height: Int, reuse: View? = null): View {
        val selected = forHost(context, width, height)
        val root = if (reuse != null) reuse.also { selected.reapply(context, it) }
            else selected.apply(context, FrameLayout(context))
        root.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(height), View.MeasureSpec.EXACTLY))
        root.layout(0, 0, dp(width), dp(height))
        return root
    }

    private fun View.topInRoot(): Int = top + ((parent as? View)?.topInRoot() ?: 0)

    @Test fun aSquareActuallyUsesTwoRowsForBothWidgets() {
        for (material in listOf(false, true)) {
            val battery = batteryViews(context, buds, phone, material).render(132, 120)
            val left = battery.findViewById<View>(R.id.left_battery_widget)
            val case = battery.findViewById<View>(R.id.case_battery_widget)
            assertTrue("case should be in second row", case.topInRoot() - left.topInRoot() >= dp(48))
            val noise = NoiseControlWidget.views(context, 12, target, material).render(132, 120)
            val off = noise.findViewById<View>(R.id.widget_off_button)
            val anc = noise.findViewById<View>(R.id.widget_anc_button)
            assertTrue("ANC should be in second row", anc.topInRoot() - off.topInRoot() >= dp(48))
            assertTrue("room for thumb", off.height >= dp(48) && off.width >= dp(48))
        }
    }

    @Test fun compactLayoutFitsAllReadingsEvenWhenTheCaseIsHistorical() {
        for (material in listOf(false, true)) {
            val battery = batteryViews(context, buds, phone, material).render(116, 44)
            for (id in labels) {
                val label = battery.findViewById<TextView>(id)
                assertTrue("clipped ${label.text}", label.topInRoot() + label.height <= battery.height &&
                    label.layout.height <= label.height && label.layout.getLineEnd(0) == label.text.length &&
                    label.paint.measureText(label.text.toString()) <= label.width - label.paddingLeft - label.paddingRight + 1)
            }
            val noise = NoiseControlWidget.views(context, 12, target, material).render(116, 44)
            assertEquals(View.GONE, noise.findViewById<View>(R.id.widget_transparency_label).visibility)
            assertTrue(noise.findViewById<View>(R.id.widget_transparency_button).contentDescription.contains("Studio"))
        }
    }

    @Test @Config(qualifiers = "de-rDE-w320dp-h640dp-mdpi", fontScale = 2f)
    fun resizingAtEachBreakpointDoesNotClipLabelsOrResurrectThePhone() {
        val sizes = WidgetLayout.entries.flatMap { size ->
            listOf(size.width to size.height, (size.width - 1) to (size.height - 1))
        }
        for (material in listOf(false, true)) {
            val enabled = batteryViews(context, buds, phone, material)
            val disabled = batteryViews(context, buds, null, material)
            for ((w, h) in sizes) {
                val root = enabled.render(w, h)
                for (id in labels) {
                    val label = root.findViewById<TextView>(id)
                    val key = "material=$material, ${w}x$h, ${label.text}"
                    assertTrue(key, label.layout.height <= label.height)
                    assertTrue(key, label.topInRoot() + label.height <= root.height)
                    assertEquals(key, label.text.length, label.layout.getLineEnd(0))
                    assertEquals(key, 0, label.layout.getEllipsisCount(0))
                    val gauge = (label.parent as android.view.ViewGroup).getChildAt(0)
                    assertTrue(key, gauge.width <= (label.parent as View).width)
                    assertTrue(key, gauge.topInRoot() >= 0 && gauge.topInRoot() + gauge.height <= label.topInRoot())
                }
                disabled.render(w, h, root)
                assertEquals(View.GONE, root.findViewById<View>(R.id.phone_battery_widget_container).visibility)
                val noise = NoiseControlWidget.views(context, 23, target, material).render(w, h)
                for (id in modes.values) {
                    val button = noise.findViewById<View>(id)
                    assertTrue("missing touch area", button.width >= dp(24) && button.height >= dp(32))
                    assertTrue(button.contentDescription.isNotBlank())
                }
            }
        }
    }

    @Test fun headphonesUseTheAvailableHeightWithoutAnEmptyCaseRow() {
        val headset = listOf(DisplayBattery(DisplayBattery.HEADSET, 75))
        for (material in listOf(false, true)) {
            val root = batteryViews(context, headset, null, material).render(136, 120)
            assertEquals(View.GONE, root.findViewById<View>(R.id.case_battery_widget_container).visibility)
            val headphones = root.findViewById<View>(R.id.left_battery_widget_container)
            assertEquals(root.width, headphones.width)
            assertEquals(root.height, headphones.height)
            val level = root.findViewById<TextView>(R.id.left_battery_widget)
            assertEquals("75%", level.text)
            assertTrue(level.topInRoot() > root.height / 2)
            batteryViews(context, headset, phone, material).render(136, 120, root)
            assertEquals(root.width / 2, headphones.width)
        }
    }

    @Test fun reapplyingOffAndAdaptiveChangesDoesNotLeakOldSessionCommands() {
        for ((w, h) in listOf(124 to 56, 136 to 124, 200 to 136, 288 to 84)) {
            var root: View? = null
            for ((i, available) in listOf(listOf(1, 3, 4, 2), listOf(3, 4, 2), listOf(1, 3, 2), listOf(3, 2)).withIndex()) {
                val device = target.copy(sessionId = i + 1L, modes = available)
                root = NoiseControlWidget.views(context, 10, device, i % 2 == 0).render(w, h, root)
                for ((mode, id) in modes) {
                    val button = root.findViewById<View>(id)
                    assertEquals(mode in available, button.visibility == View.VISIBLE)
                    assertEquals(mode in available, button.hasOnClickListeners())
                    if (mode in available) {
                        assertTrue(button.performClick())
                        val intent = checkNotNull(shadowOf(context as Application).nextStartedService)
                        assertEquals(device.sessionId, intent.getLongExtra(LibrePodsIntents.Extras.SESSION, -1))
                        assertEquals(mode, intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1))
                    }
                }
            }
        }
    }

    @Test fun offlineReapplyClearsActionsAndLabelsFromThePreviousPair() {
        val connected = NoiseControlWidget.views(context, 10, target).render(260, 80)
        val offline = NoiseControlWidget.offline(context).render(260, 80, connected)
        for (id in modes.values) {
            val button = offline.findViewById<View>(id)
            assertFalse(button.hasOnClickListeners())
            assertTrue(button.contentDescription.isNullOrEmpty())
        }
        val other = target.copy(name = "Other", modes = listOf(2), sessionId = 9)
        val active = NoiseControlWidget.views(context, 10, other).render(260, 80, offline)
        assertFalse(active.findViewById<View>(R.id.listening_offline).hasOnClickListeners())
        assertTrue(active.findViewById<View>(R.id.widget_anc_button).hasOnClickListeners())
    }

    @Test fun reusingTheSameLayoutClearsHiddenPhoneAndEarbudReadings() {
        for (material in listOf(false, true)) {
            val root = batteryViews(context, buds, phone, material).render(260, 80)
            val headset = listOf(DisplayBattery(DisplayBattery.HEADSET, 75))
            batteryViews(context, headset, null, material).render(260, 80, root)
            for (id in labels.drop(1)) {
                val old = root.findViewById<TextView>(id)
                assertTrue(old.contentDescription.isNullOrEmpty())
                assertEquals("—", old.text.toString())
            }
            if (material) {
                assertNull(root.findViewById<android.widget.ImageView>(R.id.phone_widget_ring).drawable)
            } else {
                assertEquals(0, root.findViewById<android.widget.ProgressBar>(R.id.phone_battery_progress).progress)
                assertEquals(View.GONE, root.findViewById<View>(R.id.phone_charging_icon).visibility)
            }
            batteryViews(context, buds, phone, material).render(260, 80, root)
            assertEquals("90%", root.findViewById<TextView>(R.id.phone_battery_widget).text.toString())
        }
    }

    @Test fun allSizesShareOneSetOfRingBitmapsOnTheWire() {
        val views = batteryViews(context, buds, phone, true)
        val parcel = Parcel.obtain()
        try {
            views.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val copy = RemoteViews.CREATOR.createFromParcel(parcel)
            val memory = (RemoteViews::class.java.getMethod("estimateMemoryUsage").invoke(copy) as Number).toLong()
            assertTrue("transmitted $memory bytes", memory in 1L..4L * dp(40) * dp(40) * 4)
            for ((w, h) in listOf(112 to 48, 140 to 140, 260 to 80)) {
                val root = copy.render(w, h)
                assertEquals("100%*", root.findViewById<TextView>(R.id.case_battery_widget).text)
                assertTrue(root.hasOnClickListeners())
            }
        } finally {
            parcel.recycle()
        }
    }

    @Test @Config(qualifiers = "w390dp-h840dp-xxxhdpi")
    fun launcherAndControlsDoNotDecodeUpscaledModeArtwork() {
        val bytes = listOf(R.drawable.ic_noise_cancellation, R.drawable.ic_adaptive, R.drawable.ic_transparency)
            .sumOf { resource ->
                val bitmap = BitmapFactory.decodeResource(context.resources, resource)
                bitmap.allocationByteCount.also { bitmap.recycle() }
            }
        assertTrue("Decoded $bytes bytes for three 200px icons", bytes in 1..3 * 200 * 200 * 4)
    }

    @Test fun launcherExamples() = examples("day")

    @Test @Config(qualifiers = "zh-rCN-w390dp-h840dp-night-xxhdpi")
    fun darkExamples() = examples("night")

    @Test @Config(qualifiers = "ar-rEG-ldrtl-w390dp-h840dp-night-xxhdpi", fontScale = 2f)
    fun rtlExamples() = examples("rtl")

    private fun examples(name: String) {
        val examples = listOf(116 to 44, 144 to 60, 138 to 116, 186 to 142, 238 to 75, 308 to 128)
        val bitmap = Bitmap.createBitmap(dp(1264), dp(examples.sumOf { it.second + 10 }), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xff898a92.toInt())
        for ((w, h) in examples) {
            canvas.save()
            for (material in listOf(false, true)) {
                val views = listOf(batteryViews(context, buds, phone, material),
                    NoiseControlWidget.views(context, 11, target, material))
                for (item in views) {
                    val root = item.render(w, h)
                    root.draw(canvas)
                    canvas.translate(dp(w + 6).toFloat(), 0f)
                }
            }
            canvas.restore()
            canvas.translate(0f, dp(h + 10).toFloat())
        }
        System.getenv("LIBREPODS_SCREENSHOT_DIR")?.let { directory ->
            val file = File(directory, "widget-sizes-$name-sdk${Build.VERSION.SDK_INT}.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        bitmap.recycle()
    }
}
