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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.services.LibrePodsService
import kotlin.io.encoding.ExperimentalEncodingApi

class NoiseControlWidget : DeviceWidget() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.listening_mode_widget)

            for ((button, mode) in listOf(
                R.id.widget_off_button to 1,
                R.id.widget_transparency_button to 3,
                R.id.widget_adaptive_button to 4,
                R.id.widget_anc_button to 2
            )) {
                val intent = Intent(context, LibrePodsService::class.java).apply {
                    action = LibrePodsIntents.ACTION_SET_ANC_MODE
                    // PendingIntent identity ignores extras. Keep each device and button independent.
                    identifier = "listening/$appWidgetId/$mode"
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
                }
                views.setOnClickPendingIntent(button, PendingIntent.getForegroundService(
                    context, appWidgetId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ))
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
