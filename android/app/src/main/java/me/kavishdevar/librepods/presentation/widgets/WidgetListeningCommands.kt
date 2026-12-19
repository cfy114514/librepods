package me.kavishdevar.librepods.presentation.widgets

import android.content.BroadcastReceiver
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.services.AirPodsService
import me.kavishdevar.librepods.utils.CommandCompletionBatch

/** One goAsync result for a burst, released on completion or before the normal receiver deadline. */
internal object WidgetListeningCommands {
    private val lock = Any()
    private val batches = CommandCompletionBatch()
    private var pin: WidgetBroadcast<Long>? = null

    fun request(service: AirPodsService, mode: Int, acquire: () -> BroadcastReceiver.PendingResult?) {
        if (!service.canRequestListeningMode(mode)) return
        val offered: CommandCompletionBatch.Offer
        val ownedPin: WidgetBroadcast<Long>
        synchronized(lock) {
            offered = batches.offer()
            ownedPin = if (offered.created) {
                WidgetBroadcast(offered.ticket.batch, ::expire, "WidgetCommands", "Broadcast completion failed").also { pin = it }
            } else requireNotNull(pin)
        }
        if (offered.created) {
            try { ownedPin.attach(acquire()) }
            catch (error: Exception) { expire(offered.ticket.batch); throw error }
        }
        service.enqueueInteractiveCommand(AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
            byteArrayOf(mode.toByte()), valid = { batches.isCurrent(offered.ticket) },
            onComplete = { complete(offered.ticket) })
    }

    private fun complete(ticket: CommandCompletionBatch.Ticket) {
        val old = synchronized(lock) {
            if (!batches.complete(ticket)) return
            pin.also { pin = null }
        }
        old?.close()
    }
    private fun expire(batch: Long) {
        val old = synchronized(lock) {
            if (!batches.expire(batch)) return
            pin.also { pin = null }
        }
        old?.close()
    }
}
