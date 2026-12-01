package me.kavishdevar.librepods.services

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal class Watch(val ticket: AudioProfileOwnership.Ticket, val receiver: BroadcastReceiver?) {
    var closes = 0
    fun close() { closes++ }
}

/** Each scenario gets an independent service. Profile IDs retain their callback delivery order. */
internal open class AudioServiceHost(profileIds: List<Int>) : Context() {
    val profiles = profileIds.map(::BluetoothProfile)
    val audioProfileOwnership = AudioProfileOwnership(profileIds.toSet()).apply { select(PEER) }
    val serviceResources = CloseableResourceScope()
    val aacpManager = AacpState()
    val sharedPreferences = Preferences()
    val takeoverGeneration = AtomicLong()
    val manualConnectionGeneration = AtomicLong()
    var device: BluetoothDevice? = BluetoothDevice(PEER)
    val packageName = "regression"
    protected val profileActionCurrent = ThreadLocal<() -> Boolean>()
    protected val a2dpWatch = AtomicReference<Watch?>()

    protected fun isCurrentProfileAction() = profileActionCurrent.get()?.invoke() != false
    fun installWatch(ticket: AudioProfileOwnership.Ticket, receiver: BroadcastReceiver? = null) =
        Watch(ticket, receiver).also(a2dpWatch::set)
    fun currentWatch() = a2dpWatch.get()
}
