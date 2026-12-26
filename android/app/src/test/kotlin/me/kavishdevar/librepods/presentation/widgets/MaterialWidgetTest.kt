package me.kavishdevar.librepods.presentation.widgets

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import java.io.File
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaterialWidgetTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val pair = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 5, "Studio", true, listOf(1, 3, 4, 2), 3)

    private fun render(views: RemoteViews): View = views.apply(context, FrameLayout(context))

    @Test fun styleIsOptionalAndAppliesToOfflineWidgets() {
        assertFalse(BatteryWidget.materialEnabled(context))
        for (material in listOf(true, false)) {
            BatteryWidget.setMaterial(context, material)
            val battery = render(batteryViews(context, emptyList(), null))
            assertEquals(material, battery.findViewById<ImageView>(R.id.left_widget_ring) != null)
            assertEquals("—", battery.findViewById<TextView>(R.id.left_battery_widget).text)
            assertEquals(View.GONE, battery.findViewById<View>(R.id.phone_battery_widget_container).visibility)
            assertTrue(battery.hasOnClickListeners())
            val noise = render(NoiseControlWidget.views(context, 7, null))
            assertTrue(noise.findViewById<View>(R.id.listening_offline).hasOnClickListeners())
        }
    }

    @Test fun historyAndMissingReadingsNeverShowAsChargingOrZeroPercent() {
        for (material in listOf(true, false)) {
            val readings = listOf(DisplayBattery(4, 0, charging = true), DisplayBattery(2, -1),
                DisplayBattery(8, 67, charging = true, historical = true, observedAt = 1))
            val widget = render(batteryViews(context, readings, DisplayBattery(0, 91), material))
            val left = widget.findViewById<TextView>(R.id.left_battery_widget)
            val case = widget.findViewById<TextView>(R.id.case_battery_widget)
            val charging = context.getString(R.string.widget_charging)
            assertEquals("0%", left.text)
            assertTrue(charging in left.contentDescription)
            assertEquals("—", widget.findViewById<TextView>(R.id.right_battery_widget).text)
            assertEquals("67%*", case.text)
            assertFalse(charging in case.contentDescription)
            assertEquals("91%", widget.findViewById<TextView>(R.id.phone_battery_widget).text)
            if (!material) assertEquals(View.GONE, widget.findViewById<View>(R.id.case_charging_icon).visibility)
        }
    }

    @Test fun headsetAndBudsCanReuseTheSameLauncherView() {
        for (material in listOf(false, true)) {
            val max = listOf(DisplayBattery(DisplayBattery.HEADSET, 66))
            val root = render(batteryViews(context, max, null, material))
            val level = root.findViewById<TextView>(R.id.left_battery_widget)
            assertEquals("66%", level.text)
            assertTrue(context.getString(R.string.headphones) in level.contentDescription)
            val right = root.findViewById<View>(R.id.right_battery_widget_container)
            assertEquals(View.GONE, right.visibility)
            val offline = listOf(DisplayBattery(DisplayBattery.HEADSET))
            batteryViews(context, offline, null, material).reapply(context, root)
            assertEquals("—", level.text)
            assertTrue(context.getString(R.string.headphones) in level.contentDescription)
            assertEquals(View.GONE, right.visibility)
            assertEquals(View.GONE, root.findViewById<View>(R.id.case_battery_widget_container).visibility)
            batteryViews(context, listOf(DisplayBattery(4, 7)), null, material).reapply(context, root)
            assertEquals(View.VISIBLE, right.visibility)
            assertEquals("7%", level.text)
            assertTrue(context.getString(R.string.left) in level.contentDescription)
        }
    }

    @Test fun switchingToMaterialPreservesTheSelectedModeAndCommands() {
        val root = render(NoiseControlWidget.views(context, 23, pair, false))
        val selected = root.findViewById<View>(R.id.widget_transparency_button)
        val label = root.findViewById<TextView>(R.id.widget_transparency_label)
        val description = selected.contentDescription
        for (material in listOf(true, false)) {
            NoiseControlWidget.views(context, 23, pair, material).reapply(context, root)
            assertTrue(selected.hasOnClickListeners())
            assertEquals(description, selected.contentDescription)
            assertEquals(context.getColor(if (material) R.color.widget_on_primary else R.color.white), label.currentTextColor)
        }
    }

    @Test fun lightHomeScreen() = drawWidgets("light")

    @Test @Config(qualifiers = "zh-rCN-w390dp-h840dp-night-xxhdpi")
    fun darkHomeScreen() = drawWidgets("dark")

    private fun drawWidgets(name: String) {
        val readings = listOf(DisplayBattery(4, 86), DisplayBattery(2, 61, charging = true),
            DisplayBattery(8, 32, historical = true))
        val widgets = listOf(
            batteryViews(context, readings, DisplayBattery(0, 72), true),
            NoiseControlWidget.views(context, 29, pair, true)
        )
        val density = context.resources.displayMetrics.density
        val width = (304 * density).toInt()
        val height = (82 * density).toInt()
        val gap = (8 * density).toInt()
        val bitmap = Bitmap.createBitmap(width, height * 2 + gap, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (widget in widgets) {
            val root = render(widget.forHost(context, 304, 82))
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
            root.findViewById<TextView>(R.id.widget_transparency_label)?.let { label ->
                assertTrue(label.width > 0 && label.height > 0)
                assertEquals(1, label.lineCount)
                assertTrue(label.layout.getLineVisibleEnd(0) > 0)
            }
            root.findViewById<TextView>(R.id.widget_anc_label)?.let { label ->
                assertEquals(0, label.layout.getEllipsisCount(0))
            }
            root.draw(canvas)
            canvas.translate(0f, (height + gap).toFloat())
        }
        System.getenv("LIBREPODS_SCREENSHOT_DIR")?.let { directory ->
            val file = File(directory, "widgets-$name-sdk${Build.VERSION.SDK_INT}.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        bitmap.recycle()
    }
}
