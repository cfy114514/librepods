package me.kavishdevar.librepods.presentation.widgets

import android.app.Application
import android.appwidget.AppWidgetManager
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import org.robolectric.Shadows.shadowOf
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class WidgetRenderingTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val target = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 3, "Studio", true, listOf(3, 2), 2)

    private fun render(views: RemoteViews): View = views.apply(context, FrameLayout(context))

    @Test fun applyConnectedWidgetWithOnlySupportedModes() {
        val root = render(NoiseControlWidget.views(context, 12, target))
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_off_button).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_adaptive_button).visibility)
        val anc = root.findViewById<View>(R.id.widget_anc_button)
        assertEquals(View.VISIBLE, anc.visibility)
        assertEquals(context.getString(R.string.listening_widget_selected, "Studio",
            context.getString(R.string.noise_cancellation)), anc.contentDescription)
        assertTrue(anc.hasOnClickListeners())
    }

    @Test fun clicksAreBoundToWidgetAddressModeAndSession() {
        val second = target.copy(address = MacAddress("AA:BB:CC:DD:EE:02"), sessionId = 9L)
        val original = render(NoiseControlWidget.views(context, 12, target))
        val updated = render(NoiseControlWidget.views(context, 12, second))
        val another = render(NoiseControlWidget.views(context, 22, second))

        fun checkClick(view: View, id: Int, widget: Int, device: ListeningTarget, mode: Int) {
            assertTrue(view.findViewById<View>(id).performClick())
            val intent = checkNotNull(shadowOf(context as Application).nextStartedService)
            assertEquals(LibrePodsIntents.ACTION_SET_ANC_MODE, intent.action)
            assertEquals(widget, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
            assertEquals(device.address.value, intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS))
            assertEquals(device.sessionId, intent.getLongExtra(LibrePodsIntents.Extras.SESSION, -1))
            assertEquals(mode, intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1))
        }
        checkClick(original, R.id.widget_anc_button, 12, target, 2)
        checkClick(updated, R.id.widget_transparency_button, 12, second, 3)
        checkClick(another, R.id.widget_anc_button, 22, second, 2)
    }

    @Test fun disconnectedWidgetOpensAppInsteadOfSendingCommands() {
        val root = render(NoiseControlWidget.views(context, 27, null))
        assertEquals(View.GONE, root.findViewById<View>(R.id.listening_buttons).visibility)
        val offline = root.findViewById<TextView>(R.id.listening_offline)
        assertEquals(View.VISIBLE, offline.visibility)
        assertTrue(offline.hasOnClickListeners())
    }

    @Test fun batteryWidgetInflatesWithoutAssumingCharge() {
        val root = render(RemoteViews(context.packageName, R.layout.battery_widget))
        for (id in listOf(R.id.left_battery_widget, R.id.right_battery_widget, R.id.case_battery_widget)) {
            assertEquals("—", root.findViewById<TextView>(id).text.toString())
        }
        assertEquals(View.GONE, root.findViewById<View>(R.id.phone_battery_widget_container).visibility)
    }
}
