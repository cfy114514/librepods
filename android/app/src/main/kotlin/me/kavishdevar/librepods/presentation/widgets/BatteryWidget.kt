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

import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R

abstract class DeviceWidget : AppWidgetProvider() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                (context.applicationContext as LibrePodsApplication).widgetConfigRepository.delete(appWidgetIds.toList())
            } finally {
                result.finish()
            }
        }
    }
}

class BatteryWidget : DeviceWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as LibrePodsApplication
        val service = app.activeService.value
        if (service != null) service.updateWidgets() else {
            val views = RemoteViews(context.packageName, R.layout.battery_widget)
            views.setOnClickPendingIntent(R.id.battery_widget, openApp(context))
            manager.updateAppWidget(ids, views)
        }
    }

    companion object {
        fun openApp(context: Context) = android.app.PendingIntent.getActivity(
            context, 0, android.content.Intent(context,
                me.kavishdevar.librepods.presentation.activities.MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }
}
