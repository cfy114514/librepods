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

import androidx.core.content.edit
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.LibrePodsApplication

abstract class DeviceWidget : AppWidgetProvider() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        persist(context) { app -> app.widgetConfigRepository.delete(appWidgetIds.toList()) }
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        persist(context) { app ->
            val manager = AppWidgetManager.getInstance(app)
            // A replay may arrive after the source rows have been moved. The database move is
            // atomic for the entire batch, even if the launcher saw only the first completion.
            val alreadyMoved = newWidgetIds.any {
                manager.getAppWidgetOptions(it).getBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED)
            }
            if (!alreadyMoved) app.widgetConfigRepository.restore(oldWidgetIds.toList(), newWidgetIds.toList())
            for (id in newWidgetIds) {
                manager.updateAppWidgetOptions(id, Bundle().apply {
                    putBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED, true)
                })
            }
            app.activeService.value?.updateWidgets()
        }
    }

    private fun persist(context: Context, operation: suspend (LibrePodsApplication) -> Unit) {
        val result = goAsync()
        val app = context.applicationContext as LibrePodsApplication
        // Enter the repository mutex before AppWidgetProvider dispatches the following onUpdate.
        CoroutineScope(Dispatchers.IO).launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                withTimeout(8_000) { operation(app) }
            } catch (e: Exception) {
                Log.w("DeviceWidget", "Could not persist widget configuration", e)
            } finally {
                result?.finish()
            }
        }
    }
}

class BatteryWidget : DeviceWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as LibrePodsApplication
        val service = app.activeService.value
        if (service != null) service.updateWidgets() else {
            val views = batteryViews(context, emptyList(), null)
            manager.updateAppWidget(ids, views)
        }
    }

    companion object {
        private const val PHONE_BATTERY = "show_phone_battery_in_widget"

        private const val MATERIAL_WIDGETS = "material_widgets"

        internal fun materialEnabled(context: Context): Boolean =
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(MATERIAL_WIDGETS, false)

        internal fun setMaterial(context: Context, enabled: Boolean) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .edit { putBoolean(MATERIAL_WIDGETS, enabled) }
            refresh(context.applicationContext)
        }

        fun phoneEnabled(context: Context): Boolean =
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(PHONE_BATTERY, false)

        fun showPhone(context: Context, visible: Boolean) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .edit { putBoolean(PHONE_BATTERY, visible) }
            refresh(context.applicationContext)
        }

        private fun refresh(app: Context) {
            if (app !is LibrePodsApplication) return showOffline(app)
            app.activeService.value?.updateWidgets() ?: app.widgetPublisher.redrawOffline()
        }

        /** A launcher can retain RemoteViews long after the service has stopped. */
        internal fun showOffline(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidget::class.java))
                if (ids.isNotEmpty()) manager.updateAppWidget(ids, batteryViews(context, emptyList(), null))
                val controls = manager.getAppWidgetIds(ComponentName(context, NoiseControlWidget::class.java))
                if (controls.isNotEmpty()) manager.updateAppWidget(controls, NoiseControlWidget.offline(context))
            } catch (e: RuntimeException) {
                Log.w("DeviceWidget", "Could not reset launcher widgets", e)
            }
        }

        fun openApp(context: Context) = android.app.PendingIntent.getActivity(
            context, 0, android.content.Intent(context,
                me.kavishdevar.librepods.presentation.activities.MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }
}
