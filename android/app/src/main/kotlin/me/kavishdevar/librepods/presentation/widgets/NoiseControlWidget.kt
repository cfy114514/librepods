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
        else if (ids.isNotEmpty()) manager.updateAppWidget(ids, offline(context))
    }

    companion object {
        private data class Button(val mode: Int, val container: Int, val icon: Int, val label: Int)

        private val buttons = listOf(
            Button(1, R.id.widget_off_button, R.id.widget_off_icon, R.id.widget_off_label),
            Button(3, R.id.widget_transparency_button, R.id.widget_transparency_icon, R.id.widget_transparency_label),
            Button(4, R.id.widget_adaptive_button, R.id.widget_adaptive_icon, R.id.widget_adaptive_label),
            Button(2, R.id.widget_anc_button, R.id.widget_anc_icon, R.id.widget_anc_label)
        )

        private fun command(context: Context, widget: Int, target: ListeningTarget, mode: Int): PendingIntent {
            val intent = Intent(context, LibrePodsService::class.java).apply {
                action = LibrePodsIntents.ACTION_SET_ANC_MODE
                // Android ignores extras when matching pending intents.
                identifier = "listening/$widget/${target.address.value}/${target.sessionId}/$mode"
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
                putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, target.address.value)
                putExtra(LibrePodsIntents.Extras.SESSION, target.sessionId)
                putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
            }
            return PendingIntent.getForegroundService(
                context, widget, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        internal fun offline(context: Context) =
            views(context, AppWidgetManager.INVALID_APPWIDGET_ID, null)

        internal fun views(
            context: Context, widget: Int, target: ListeningTarget?,
            material: Boolean = BatteryWidget.materialEnabled(context)
        ): RemoteViews {
            val surface = if (material) R.drawable.widget_material_background else R.drawable.bg_widget
            val foreground = context.getColor(if (material) R.color.widget_on_surface else R.color.white)
            if (target == null || target.modes.isEmpty()) {
                return RemoteViews(context.packageName, R.layout.listening_mode_widget).apply {
                    setInt(android.R.id.background, "setBackgroundResource", surface)
                    setTextColor(R.id.listening_offline, foreground)
                    setViewVisibility(R.id.listening_buttons, View.GONE)
                    for (button in buttons) {
                        setOnClickPendingIntent(button.container, null)
                        setContentDescription(button.container, null)
                    }
                    setViewVisibility(R.id.listening_offline, View.VISIBLE)
                    setTextViewText(R.id.listening_offline, context.getString(
                        if (target == null) R.string.not_connected else R.string.listening_not_supported
                    ))
                    setOnClickPendingIntent(R.id.listening_offline, BatteryWidget.openApp(context))
                }
            }
            // Creating a PendingIntent crosses into system_server. Share it across every size.
            val actions = target.modes.associateWith { command(context, widget, target, it) }
            val names = target.modes.associateWith { mode ->
                context.getString(
                    if (mode == target.current) R.string.listening_widget_selected else R.string.listening_tile_description,
                    target.name, context.getString(listeningLabel(mode))
                )
            }
            val selected = if (material) R.drawable.widget_material_selected else R.drawable.widget_classic_selected
            val normal = if (material) R.drawable.widget_material_button else R.drawable.widget_classic_button
            val selectedColor = if (material) context.getColor(R.color.widget_on_primary) else foreground
            return widgetLayouts { size ->
                val layout = if (size.twoRows) R.layout.listening_mode_widget_grid else R.layout.listening_mode_widget
                val columns = if (size.twoRows) 2 else target.modes.size
                val labels = size.height >= 52 && size.width / columns >= 54
                val iconSize = when {
                    size == WidgetLayout.LARGE -> 30
                    size == WidgetLayout.COMPACT -> 18
                    else -> 22
                }
                RemoteViews(context.packageName, layout).apply {
                    setInt(android.R.id.background, "setBackgroundResource", surface)
                    setViewVisibility(R.id.listening_buttons, View.VISIBLE)
                    setViewVisibility(R.id.listening_offline, View.GONE)
                    setOnClickPendingIntent(R.id.listening_offline, null)
                    for ((mode, button, icon, label) in buttons) {
                        val action = actions[mode]
                        setViewVisibility(button, if (action != null) View.VISIBLE else View.GONE)
                        setOnClickPendingIntent(button, action)
                        setContentDescription(button, names[mode])
                        if (action == null) continue
                        val active = mode == target.current
                        val tint = if (active) selectedColor else foreground
                        square(icon, iconSize)
                        setInt(icon, "setColorFilter", tint)
                        setTextColor(label, tint)
                        setViewVisibility(label, if (labels) View.VISIBLE else View.GONE)
                        setInt(button, "setBackgroundResource", if (active) selected else normal)
                    }
                }
            }
        }
    }
}
