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
import android.content.Context
import android.content.Intent
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.cachedListeningModes
import me.kavishdevar.librepods.services.ServiceManager

class NoiseControlWidget : RefreshableWidget(WidgetPublications.Kind.NOISE, ACTION_REFRESH) {
    companion object {
        private const val ACTION_REFRESH = "me.kavishdevar.librepods.REFRESH_NOISE_WIDGETS"
        internal fun requestRefresh(context: Context) {
            sendRefresh(context, NoiseControlWidget::class.java, ACTION_REFRESH)
        }
        private val buttons = listOf(
            1 to R.id.widget_off_button,
            3 to R.id.widget_transparency_button,
            4 to R.id.widget_adaptive_button,
            2 to R.id.widget_anc_button
        )
        @JvmOverloads
        fun createViews(context: Context, modes: List<Int> = cachedListeningModes(context), selectedMode: Int? = null): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.noise_control_widget)

            buttons.forEachIndexed { requestCode, (mode, id) ->
                val intent = Intent(context, NoiseControlWidget::class.java)
                    .setAction("ACTION_SET_ANC_MODE").putExtra("ANC_MODE", mode)
                val pending = PendingIntent.getBroadcast(
                    context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(id, pending)
                val index = modes.indexOf(mode)
                views.showView(id, index >= 0)
                if (index >= 0 && selectedMode != null) {
                    val checked = selectedMode == mode
                    val shape = when (index) {
                        0 -> if (checked) R.drawable.widget_button_checked_shape_start else R.drawable.widget_button_shape_start
                        modes.lastIndex -> if (checked) R.drawable.widget_button_checked_shape_end else R.drawable.widget_button_shape_end
                        else -> if (checked) R.drawable.widget_button_checked_shape_middle else R.drawable.widget_button_shape_middle
                    }
                    views.setInt(id, "setBackgroundResource", shape)
                    views.setViewLayoutMargin(id, RemoteViews.MARGIN_START, if (index == 0) 12f else 2f, TypedValue.COMPLEX_UNIT_DIP)
                    views.setViewLayoutMargin(id, RemoteViews.MARGIN_END, if (index == modes.lastIndex) 12f else 2f, TypedValue.COMPLEX_UNIT_DIP)
                }
            }
            views.showView(R.id.widget_noise_status, modes.isEmpty())
            return views
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == "ACTION_SET_ANC_MODE") {
            val mode = intent.getIntExtra("ANC_MODE", 1)
            if (mode !in 1..4) return
            Log.d("NoiseControlWidget", "Setting ANC mode to $mode")
            val service = ServiceManager.getService()

            if (service == null) {
                Log.w("NoiseControlWidget", "Service unavailable")
                return
            }

            WidgetListeningCommands.request(service, mode) { goAsync() }
        }
    }
}
