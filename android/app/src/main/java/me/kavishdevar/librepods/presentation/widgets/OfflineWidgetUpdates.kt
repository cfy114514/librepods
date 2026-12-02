package me.kavishdevar.librepods.presentation.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import me.kavishdevar.librepods.data.BatteryHistoryStore
import me.kavishdevar.librepods.presentation.widgets.WidgetPublications.Kind
import me.kavishdevar.librepods.services.ServiceManager
import me.kavishdevar.librepods.utils.CoalescedRequests
import me.kavishdevar.librepods.utils.CoalescedWorkSession

internal object OfflineWidgetUpdates {
    private data class Input(val context: Context, val serviceVersion: Long)
    private val lock = Any()
    private val requests = CoalescedRequests<Kind, Input>(Kind.entries.toSet())
    private val pins = mutableMapOf<Kind, WidgetBroadcast<CoalescedRequests.Ticket<Kind>>>()
    private val worker = CoalescedWorkSession(Dispatchers.IO,
        onError = { Log.w("OfflineWidgets", "Widget refresh failed", it) }, work = ::publish)

    fun request(context: Context, kind: Kind, acquire: () -> BroadcastReceiver.PendingResult?) {
        val state = ServiceManager.captureState()
        state.service?.let {
            if (kind == Kind.BATTERY) it.updateBatteryWidget() else it.updateNoiseControlWidget()
            return
        }
        val offered: CoalescedRequests.Offer<Kind>
        val pin: WidgetBroadcast<CoalescedRequests.Ticket<Kind>>
        synchronized(lock) {
            offered = requests.offer(kind, Input(context.applicationContext, state.version))
            pin = if (offered.created) {
                WidgetBroadcast(offered.ticket, ::retire, "OfflineWidgets", "Could not finish widget broadcast").also { pins[kind] = it }
            } else pins.getValue(kind)
        }
        if (offered.created) {
            try { pin.attach(acquire()) }
            catch (error: Exception) { retire(offered.ticket); throw error }
        }
        worker.request()
    }

    private fun retire(ticket: CoalescedRequests.Ticket<Kind>) {
        val pin = synchronized(lock) {
            if (!requests.expire(ticket)) return
            pins.remove(ticket.key)?.takeIf { it.ticket == ticket }
        }
        pin?.close()
    }

    private fun publish() {
        for (kind in Kind.entries) {
            val work = synchronized(lock) { requests.take(kind) } ?: continue
            try {
                val context = work.value.context
                val valid = { requests.isCurrent(work) && ServiceManager.isCurrentIdle(work.value.serviceVersion) }
                WidgetPublications.offer(context, kind, valid, prepare = {
                    when (kind) {
                        Kind.BATTERY -> BatteryWidget.prepareViews(context, BatteryHistoryStore(context).loadedSnapshot())
                        Kind.NOISE -> WidgetPublications.Views { NoiseControlWidget.createViews(context, emptyList()) }
                    }
                }, onFinished = { complete(work) })
            } catch (error: Exception) {
                Log.w("OfflineWidgets", "Could not queue widget", error)
                complete(work)
            }
        }
    }

    private fun complete(work: CoalescedRequests.Work<Kind, Input>) {
        val pin = synchronized(lock) {
            if (requests.finished(work)) pins.remove(work.ticket.key)?.takeIf { it.ticket == work.ticket } else null
        }
        pin?.close()
        // Requests may have arrived while the process publisher was busy after the
        // coalescing worker already consumed its signal. Re-check retained dirty batches.
        worker.request()
    }
}

