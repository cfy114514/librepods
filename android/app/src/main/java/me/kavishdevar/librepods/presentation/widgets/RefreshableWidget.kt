package me.kavishdevar.librepods.presentation.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import me.kavishdevar.librepods.services.ServiceManager

abstract class RefreshableWidget internal constructor(
    private val kind: OfflineWidgetUpdates.Kind, private val refreshAction: String
) : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == refreshAction) onUpdate(context, AppWidgetManager.getInstance(context), intArrayOf())
        else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val service = ServiceManager.getService()
        when {
            service == null -> OfflineWidgetUpdates.request(context, kind) { goAsync() }
            kind == OfflineWidgetUpdates.Kind.BATTERY -> service.updateBatteryWidget()
            else -> service.updateNoiseControlWidget()
        }
    }
}

internal fun sendRefresh(context: Context, provider: Class<out AppWidgetProvider>, action: String) {
    context.sendBroadcast(Intent(context, provider).setAction(action))
}

internal fun RemoteViews.showView(id: Int, visible: Boolean) {
    setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
}
