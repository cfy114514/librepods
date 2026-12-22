package me.kavishdevar.librepods.timer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.utils.SleepTimerRecord

internal fun CoroutineScope.observeTimer(
    timers: SleepTimers,
    device: AppleDevice,
    targets: StateFlow<Map<MacAddress, ListeningTarget>>,
    current: () -> Boolean
) = launch {
    val address = device.macAddress
    timers.records.map { it[address.value.uppercase()] }.distinctUntilChanged().collectLatest { timer ->
        if (timer == null) return@collectLatest
        runTimerTask {
            if (!timer.delivering) {
                delay(timer.timeLeft(timers.clock()))
                timers.fire(timer.token)
            } else {
                timers.deliver(timer, address, targets) { target, valid ->
                    if (!current() || device.metadata.value.model == AirPodsModel.UNKNOWN ||
                        device.aacp.sessionId != target.sessionId) false
                    else if (timer.mode == target.current) valid()
                    else device.aacp.selectListeningMode(timer.mode, target.sessionId) { current() && valid() }
                }
            }
        }
    }
}

internal suspend fun SleepTimers.deliver(
    timer: SleepTimerRecord,
    address: MacAddress,
    targets: StateFlow<Map<MacAddress, ListeningTarget>>,
    send: (ListeningTarget, () -> Boolean) -> Boolean
) {
    val job = currentCoroutineContext()
    fun valid() = job.isActive && canDeliver(timer, address)
    if (!valid()) {
        if (timer.delivering && timer.timeLeft(clock()) == 0L) cancel(address, timer.token)
        return
    }
    val sent = withTimeoutOrNull(timer.timeLeft(clock())) {
        while (valid()) {
            // The paired address is authoritative, even if another pair is playing media.
            val available = targets.first { map ->
                val target = map[address]
                target?.current != null && target.address == address && timer.mode in target.modes
            }
            val target = available.getValue(address)
            if (valid() && send(target) { valid() && targets.value[address]?.sessionId == target.sessionId }) {
                return@withTimeoutOrNull true
            }
            if (!valid()) break
            delay(1_000)
        }
        false
    }
    if (sent == true || !canDeliver(timer, address)) cancel(address, timer.token)
}
