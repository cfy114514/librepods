package me.kavishdevar.librepods.presentation.widgets

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.view.View
import android.widget.TextView
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class OfflineWidgetsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = AppWidgetManager.getInstance(app)
    private val host = shadowOf(manager)
    private val batteries = intArrayOf(42, 101)
    private val modeId = 243

    private fun publishConnected() {
        val phone = DisplayBattery(0, 91, charging = true)
        val buds = listOf(DisplayBattery(4, 52))
        batteries.forEach { host.bindAppWidgetId(it, ComponentName(app, BatteryWidget::class.java)) }
        manager.updateAppWidget(batteries, batteryViews(app, buds, phone))
        host.bindAppWidgetId(modeId, ComponentName(app, NoiseControlWidget::class.java))
        val target = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 3, "Studio", true, listOf(3, 2), 2)
        manager.updateAppWidget(modeId, NoiseControlWidget.views(app, modeId, target))
        for (id in batteries) {
            val view = host.getViewFor(id)
            assertEquals(View.VISIBLE, view.findViewById<View>(R.id.phone_battery_widget_container).visibility)
            assertEquals("91%", view.findViewById<TextView>(R.id.phone_battery_widget).text.toString())
        }
        assertEquals(View.VISIBLE, host.getViewFor(modeId).findViewById<View>(R.id.listening_buttons).visibility)
    }

    @Test fun hidingPhoneWithTheServiceStoppedUpdatesEveryLauncherCopy() {
        BatteryWidget.showPhone(app, true)
        publishConnected()
        BatteryWidget.showPhone(app, false)
        assertFalse(BatteryWidget.phoneEnabled(app))
        for (id in batteries) {
            val view = host.getViewFor(id)
            assertEquals(View.GONE, view.findViewById<View>(R.id.phone_battery_widget_container).visibility)
        }
    }

    @Test fun offlineAppearanceChangesReplaceOldControlsAndReadingsTogether() {
        publishConnected()
        BatteryWidget.setMaterial(app, true)
        assertTrue(BatteryWidget.materialEnabled(app))
        for (id in batteries) {
            val view = host.getViewFor(id)
            assertNotNull(view.findViewById<View>(R.id.left_widget_ring))
            assertEquals("—", view.findViewById<TextView>(R.id.left_battery_widget).text.toString())
            assertEquals(View.GONE, view.findViewById<View>(R.id.phone_battery_widget_container).visibility)
        }
        val controls = host.getViewFor(modeId)
        assertEquals(View.GONE, controls.findViewById<View>(R.id.listening_buttons).visibility)
        assertTrue(controls.findViewById<View>(R.id.listening_offline).hasOnClickListeners())
    }
}
