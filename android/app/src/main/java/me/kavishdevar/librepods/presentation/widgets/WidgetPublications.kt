package me.kavishdevar.librepods.presentation.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.widget.RemoteViews
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import me.kavishdevar.librepods.utils.KeyedWorkSession

/** One IO publisher for live and offline views, one pending request per provider. */
internal object WidgetPublications {
    enum class Kind(val provider: Class<out AppWidgetProvider>) {
        BATTERY(BatteryWidget::class.java), NOISE(NoiseControlWidget::class.java)
    }

    class Views(val valid: () -> Boolean = { true }, val render: (Int) -> RemoteViews)

    private class Request(val valid: () -> Boolean, val publish: () -> Unit, private val onFinished: () -> Unit) {
        private val finished = AtomicBoolean()
        fun finish() {
            if (finished.compareAndSet(false, true)) runCatching(onFinished)
                .onFailure { Log.w("WidgetPublications", "Widget completion failed", it) }
        }
    }
    private val worker = KeyedWorkSession<Kind, Request>(
        Kind.entries.toSet(), Dispatchers.IO,
        onError = { Log.w("WidgetPublications", "Widget publication failed", it) },
        onDiscard = { it.finish() }) { request ->
        try { if (request.valid()) request.publish() } finally { request.finish() }
    }

    fun offer(
        context: Context, kind: Kind, valid: () -> Boolean,
        prepare: () -> Views, onFinished: () -> Unit = {}
    ) {
        val request = Request(valid, { publish(context, kind, valid, prepare) }, onFinished)
        if (!worker.offerIf(kind, request, valid)) request.finish()
    }

    private fun publish(context: Context, kind: Kind, valid: () -> Boolean, prepare: () -> Views) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, kind.provider))
        if (ids.isEmpty() || !valid()) return
        val views = prepare()
        for (id in ids) {
            if (!valid() || !views.valid()) return
            val rendered = views.render(id)
            if (!valid() || !views.valid()) return
            if (kind == Kind.NOISE) {
                manager.updateAppWidget(ids, rendered)
                return
            }
            manager.updateAppWidget(id, rendered)
        }
    }
}
