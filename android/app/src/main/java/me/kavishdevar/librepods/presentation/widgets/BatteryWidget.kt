/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Bundle
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.material3.ExperimentalMaterial3Api
import java.text.DateFormat
import java.util.Date
import me.kavishdevar.librepods.MainActivity
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryHistorySnapshot
import me.kavishdevar.librepods.data.BatteryHistoryStore
import me.kavishdevar.librepods.data.displayBatteries

class BatteryWidget : RefreshableWidget(OfflineWidgetUpdates.Kind.BATTERY, ACTION_REFRESH) {
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        onUpdate(context, manager, intArrayOf(id))
    }

    private enum class Meter(val text: Int, val progress: Int, val charging: Int, val circle: Int, val nameRes: Int, val shortName: Int) {
        LEFT(R.id.left_battery_widget, R.id.left_battery_progress, R.id.left_charging_icon,
            R.id.left_battery_circle, R.string.left, R.string.battery_left_short),
        RIGHT(R.id.right_battery_widget, R.id.right_battery_progress, R.id.right_charging_icon,
            R.id.right_battery_circle, R.string.right, R.string.battery_right_short),
        CASE(R.id.case_battery_widget, R.id.case_battery_progress, R.id.case_charging_icon,
            R.id.case_battery_circle, R.string.case_alt, R.string.battery_case_short),
        PHONE(R.id.phone_battery_widget, R.id.phone_battery_progress, R.id.phone_charging_icon,
            R.id.phone_battery_circle, R.string.phone, R.string.battery_phone_short)
    }

    companion object {
        private const val ACTION_REFRESH = "me.kavishdevar.librepods.REFRESH_BATTERY_WIDGETS"
        internal fun requestRefresh(context: Context) {
            sendRefresh(context, BatteryWidget::class.java, ACTION_REFRESH)
        }
        @OptIn(ExperimentalMaterial3Api::class)
        internal fun createViews(
            context: Context, widgetId: Int, live: List<Battery> = emptyList(), liveAvailable: Boolean = false,
            history: BatteryHistorySnapshot = BatteryHistoryStore(context).snapshot()
        ): RemoteViews {
            val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val showPhone = settings.getBoolean("show_phone_battery_in_widget", true)
            val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
            val sizing = batteryWidgetSizing(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT), showPhone)
            val batteries = displayBatteries(settings.getString("mac_address", "") ?: "", live, liveAvailable, history,
                settings.getBoolean("show_battery_history", true), System.currentTimeMillis(),
                settings.getInt("battery_history_days", 7).coerceIn(1, 30) * 86_400_000L)
            val views = RemoteViews(context.packageName, R.layout.battery_widget)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.battery_widget, open)
            val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            fun size(id: Int, dp: Float) {
                views.setViewLayoutWidth(id, dp, TypedValue.COMPLEX_UNIT_DIP)
                views.setViewLayoutHeight(id, dp, TypedValue.COMPLEX_UNIT_DIP)
            }

            fun show(meter: Meter, level: Int?, charging: Boolean, observedAt: Long? = null) {
                val marker = if (observedAt != null) "*" else ""
                val bolt = if (sizing.compact && charging) "⚡" else ""
                val value = level?.let { "$it%$marker$bolt" } ?: "—"
                val label = if (sizing.compact) "${context.getString(meter.shortName)}\n$value" else value
                val name = context.getString(meter.nameRes)
                val description = if (observedAt == null) "$name: $value" else context.getString(
                    R.string.battery_historical_accessibility, name, level, dateFormat.format(Date(observedAt)))
                views.setTextViewText(meter.text, label)
                views.setTextViewTextSize(meter.text, TypedValue.COMPLEX_UNIT_SP, sizing.textSp)
                views.setContentDescription(meter.text, description)
                views.setProgressBar(meter.progress, 100, level ?: 0, false)
                views.showView(meter.charging, charging && !sizing.compact)
                size(meter.charging, if (sizing.circleDp < 90f) 16f else 20f)
            }
            batteries.forEachIndexed { index, battery ->
                show(Meter.entries[index], battery.level, battery.charging, if (battery.historical) battery.observedAt!! else null)
            }
            for (meter in Meter.entries) {
                views.showView(meter.circle, !sizing.compact)
                size(meter.circle, sizing.circleDp)
            }
            views.showView(R.id.phone_battery_widget_container, showPhone)
            if (showPhone) {
                val manager = context.getSystemService(BatteryManager::class.java)
                val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
                val charging = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_CHARGING
                show(Meter.PHONE, level, charging)
            }
            val oldestHistory = batteries.filter { it.historical }.mapNotNull { it.observedAt }.minOrNull()
            views.showView(R.id.battery_history_widget_caption, oldestHistory != null)
            if (oldestHistory != null) views.setTextViewText(R.id.battery_history_widget_caption,
                context.getString(R.string.battery_widget_history_caption, dateFormat.format(Date(oldestHistory))))
            return views
        }
    }
}
