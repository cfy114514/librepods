package me.kavishdevar.librepods.presentation.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.services.LibrePodsService

internal fun listeningLabel(mode: Int?) = when (mode) {
    1 -> R.string.off
    2 -> R.string.noise_cancellation
    3 -> R.string.transparency
    4 -> R.string.adaptive
    else -> R.string.listening_mode
}

internal fun listeningIcon(mode: Int?) = when (mode) {
    1 -> R.drawable.ic_listening_off
    2 -> R.drawable.ic_noise_cancellation
    3 -> R.drawable.ic_transparency
    4 -> R.drawable.ic_adaptive
    else -> R.drawable.ic_airpods
}

class NoiseControlWidget : DeviceWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val service = (context.applicationContext as LibrePodsApplication).activeService.value
        if (service != null) service.updateWidgets()
        else ids.forEach { manager.updateAppWidget(it, views(context, it, null)) }
    }

    companion object {
        private val buttons = mapOf(
            1 to R.id.widget_off_button,
            3 to R.id.widget_transparency_button,
            4 to R.id.widget_adaptive_button,
            2 to R.id.widget_anc_button
        )

        private val icons = mapOf(
            1 to (R.id.widget_off_icon to R.id.widget_off_label),
            3 to (R.id.widget_transparency_icon to R.id.widget_transparency_label),
            4 to (R.id.widget_adaptive_icon to R.id.widget_adaptive_label),
            2 to (R.id.widget_anc_icon to R.id.widget_anc_label)
        )

        internal fun views(
            context: Context, widget: Int, target: ListeningTarget?,
            material: Boolean = BatteryWidget.materialEnabled(context)
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.listening_mode_widget)
            val surface = if (material) R.drawable.widget_material_background else R.drawable.bg_widget
            views.setInt(android.R.id.background, "setBackgroundResource", surface)
            val foreground = context.getColor(if (material) R.color.widget_on_surface else R.color.white)
            views.setTextColor(R.id.listening_offline, foreground)
            val modes = target?.modes.orEmpty()
            views.setViewVisibility(R.id.listening_buttons, if (modes.isEmpty()) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.listening_offline, if (modes.isEmpty()) View.VISIBLE else View.GONE)
            if (target == null || modes.isEmpty()) {
                views.setTextViewText(R.id.listening_offline, context.getString(
                    if (target == null) R.string.not_connected else R.string.listening_not_supported
                ))
                views.setOnClickPendingIntent(R.id.listening_offline, BatteryWidget.openApp(context))
                return views
            }
            for ((mode, button) in buttons) {
                views.setViewVisibility(button, if (mode in modes) View.VISIBLE else View.GONE)
                if (mode !in modes) continue
                val active = mode == target.current
                val (icon, label) = icons.getValue(mode)
                val tint = if (material && active) context.getColor(R.color.widget_on_primary) else foreground
                views.setInt(icon, "setColorFilter", tint)
                views.setTextColor(label, tint)
                val background = if (material) {
                    if (active) R.drawable.widget_material_selected else R.drawable.widget_material_button
                } else when (mode) {
                    modes.first() -> if (active) R.drawable.shape_widget_button_start_checked else R.drawable.shape_widget_button_start
                    modes.last() -> if (active) R.drawable.shape_widget_button_end_checked else R.drawable.shape_widget_button_end
                    else -> if (active) R.drawable.shape_widget_button_middle_checked else R.drawable.shape_widget_button_middle
                }
                views.setInt(button, "setBackgroundResource", background)
                views.setContentDescription(button, context.getString(
                    if (active) R.string.listening_widget_selected else R.string.listening_tile_description,
                    target.name, context.getString(listeningLabel(mode))
                ))
                val intent = Intent(context, LibrePodsService::class.java).apply {
                    action = LibrePodsIntents.ACTION_SET_ANC_MODE
                    // Android ignores extras when matching pending intents.
                    identifier = "listening/$widget/${target.address.value}/${target.sessionId}/$mode"
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
                    putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, target.address.value)
                    putExtra(LibrePodsIntents.Extras.SESSION, target.sessionId)
                    putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
                }
                views.setOnClickPendingIntent(button, PendingIntent.getForegroundService(
                    context, widget, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ))
            }
            return views
        }
    }
}
