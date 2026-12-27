package me.kavishdevar.librepods.presentation.widgets

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.graphics.Rect
import android.os.Parcel
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

/**
 * Exercise the installed resources through Android's real host and parcel boundary.
 * No launcher binding, special permission, connected accessory or command dispatch.
 */
class WidgetHostDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun onMain(block: () -> Unit) {
        val result = FutureTask<Unit> { block() }
        instrumentation.runOnMainSync(result)
        result.get()
    }

    private fun host(provider: Class<*>): AppWidgetHostView {
        val info = AppWidgetManager.getInstance(context).installedProviders.single {
            it.provider == ComponentName(context, provider)
        }
        assertEquals(AppWidgetProviderInfo.RESIZE_BOTH, info.resizeMode)
        assertTrue(info.minResizeWidth < info.minWidth)
        return AppWidgetHostView(context).apply { setAppWidget(-42, info) }
    }

    private fun RemoteViews.delivered(): RemoteViews {
        val parcel = Parcel.obtain()
        return try {
            writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            RemoteViews.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    private fun AppWidgetHostView.fit(widthDp: Int, heightDp: Int) {
        val density = resources.displayMetrics.density
        val w = (widthDp * density).roundToInt() + paddingLeft + paddingRight
        val h = (heightDp * density).roundToInt() + paddingTop + paddingBottom
        // The host can replace a child during layout. Give it a second measure pass.
        repeat(2) {
            measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            layout(0, 0, w, h)
        }
    }

    private fun AppWidgetHostView.bounds(id: Int): Rect {
        val child = checkNotNull(findViewById<View>(id)) { "Missing widget child ${resources.getResourceName(id)}" }
        val rect = Rect()
        child.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(child, rect)
        assertFalse(rect.isEmpty)
        assertTrue("$rect in ${width}x$height", Rect(0, 0, width, height).contains(rect))
        return rect
    }

    @Test fun resizeDeliveredBatteryWidgetAndHidePhoneOnTheSameHost() = onMain {
        val buds = listOf(DisplayBattery(4, 85), DisplayBattery(2, 40, charging = true),
            DisplayBattery(8, 100, historical = true))
        val host = host(BatteryWidget::class.java)
        for (material in listOf(true, false)) {
            host.fit(132, 54)
            host.updateAppWidget(batteryViews(context, buds, DisplayBattery(0, 68), material).delivered())
            host.fit(132, 54)
            assertEquals(host.bounds(R.id.left_battery_widget).top, host.bounds(R.id.case_battery_widget).top)
            host.fit(140, 116)
            assertTrue(host.bounds(R.id.left_battery_widget).bottom < host.bounds(R.id.case_battery_widget).top)
            assertEquals("100%*", host.findViewById<TextView>(R.id.case_battery_widget).text.toString())
            host.bounds(R.id.phone_battery_widget)
            host.updateAppWidget(batteryViews(context, buds, null, material).delivered())
            host.fit(140, 116)
            assertEquals(View.GONE, host.findViewById<View>(R.id.phone_battery_widget_container).visibility)
            val old = host.findViewById<TextView>(R.id.phone_battery_widget)
            assertTrue(old.contentDescription.isNullOrEmpty())
            assertEquals("—", old.text.toString())
            host.fit(288, 80)
            assertEquals(host.bounds(R.id.left_battery_widget).top, host.bounds(R.id.case_battery_widget).top)
        }
    }

    @Test fun hostReflowsControlsAndDiscardsUnavailableActions() = onMain {
        val target = ListeningTarget(MacAddress("02:00:00:00:00:01"), 7, "Studio", true, listOf(1, 3, 4, 2), 2)
        val host = host(NoiseControlWidget::class.java)
        host.fit(280, 80)
        host.updateAppWidget(NoiseControlWidget.views(context, -42, target, true).delivered())
        host.fit(280, 80)
        assertEquals(host.bounds(R.id.widget_off_button).top, host.bounds(R.id.widget_anc_button).top)
        host.fit(144, 116)
        assertTrue(host.bounds(R.id.widget_off_button).bottom <= host.bounds(R.id.widget_anc_button).top)
        val narrower = target.copy(modes = listOf(3, 2), sessionId = 8)
        host.updateAppWidget(NoiseControlWidget.views(context, -42, narrower, false).delivered())
        host.fit(144, 116)
        val off = host.findViewById<View>(R.id.widget_off_button)
        assertEquals(View.GONE, off.visibility)
        assertFalse(off.hasOnClickListeners())
        assertTrue(off.contentDescription.isNullOrEmpty())
        assertTrue(host.findViewById<View>(R.id.widget_anc_button).hasOnClickListeners())
        host.updateAppWidget(NoiseControlWidget.views(context, -42, null).delivered())
        host.fit(116, 48)
        host.bounds(R.id.listening_offline)
        assertEquals(View.GONE, host.findViewById<View>(R.id.listening_buttons).visibility)
        val old = host.findViewById<View>(R.id.widget_anc_button)
        assertFalse(old.hasOnClickListeners())
        assertTrue(old.contentDescription.isNullOrEmpty())
        host.updateAppWidget(NoiseControlWidget.views(context, -42, target, true).delivered())
        host.fit(280, 80)
        assertTrue(host.findViewById<View>(R.id.widget_anc_button).hasOnClickListeners())
        assertFalse(host.findViewById<View>(R.id.listening_offline).hasOnClickListeners())
    }
}
