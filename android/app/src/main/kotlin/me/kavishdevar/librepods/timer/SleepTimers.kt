package me.kavishdevar.librepods.timer

import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.batteryHistoryIdentity
import me.kavishdevar.librepods.utils.SleepTimerDeliveryAction
import me.kavishdevar.librepods.utils.SleepTimerRecord
import me.kavishdevar.librepods.utils.TimerClock

internal const val GRACE = 30_000L
internal const val MAX_MINUTES = 24 * 60

internal interface TimerStorage {
    fun load(): List<SleepTimerRecord>
    fun save(records: Collection<SleepTimerRecord>)
}

internal interface TimerAlarms {
    fun arm(token: String, delayMillis: Long)
    fun cancel(token: String)
}

internal fun SleepTimerRecord.timeLeft(now: TimerClock) =
    if (delivering) deliveryRemaining(now) else remaining(now)

/** Each address has one independently replaceable timer. An alarm knows only its opaque token. */
internal class SleepTimers(
    private val storage: TimerStorage,
    private val alarms: TimerAlarms,
    val clock: () -> TimerClock
) {
    private val lock = Mutex()
    private var loaded = false
    private val entries = MutableStateFlow<Map<String, SleepTimerRecord>>(emptyMap())
    val records = entries.asStateFlow()

    private suspend fun <T> transaction(action: () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded) {
                val recovered = storage.load().filter {
                    it.valid() && it.deliveryWall >= 0 && it.deliveryElapsed >= 0 &&
                        (it.deliveryWall > 0) == (it.deliveryElapsed > 0)
                }
                val counts = recovered.groupingBy { it.token }.eachCount()
                entries.value = recovered.filter { counts[it.token] == 1 }.associateBy { it.address }
                loaded = true
            }
            action()
        }
    }

    private fun replace(next: Map<String, SleepTimerRecord>) {
        val before = entries.value
        if (before == next) return
        storage.save(next.values)
        entries.value = next
        before.forEach { (address, old) ->
            if (old.token != next[address]?.token) runCatching { alarms.cancel(old.token) }
        }
    }

    suspend fun start(address: MacAddress, minutes: Int, mode: Int) = transaction {
        require(minutes in 1..MAX_MINUTES && mode in 1..4)
        val key = requireNotNull(batteryHistoryIdentity(address.value))
        val now = clock()
        val interval = minutes * 60_000L
        val timer = SleepTimerRecord(
            UUID.randomUUID().toString(), key, mode, now.wall + interval, now.elapsed + interval, now.boot
        )
        // Install before replacing. A failed alarm or disk write leaves the previous timer intact.
        alarms.arm(timer.token, interval)
        try {
            replace(entries.value + (key to timer))
        } catch (failure: Exception) {
            runCatching { alarms.cancel(timer.token) }
            throw failure
        }
    }

    suspend fun cancel(address: MacAddress, token: String? = null) = transaction {
        val record = entries.value[address.value.uppercase()] ?: return@transaction
        if (token == null || record.token == token) replace(entries.value - record.address)
    }

    /** Keep the original deadline when an inexact OS alarm is late. Never switch hours later. */
    private fun pending(record: SleepTimerRecord, now: TimerClock): SleepTimerRecord? {
        val late = if (record.boot >= 0 && record.boot == now.boot) now.elapsed - record.endElapsed
            else now.wall - record.endWall
        if (late !in 0 until GRACE) return null
        return record.beginDelivery(now, GRACE - late)
    }

    suspend fun restore(afterReboot: Boolean = false) = transaction {
        val now = clock()
        val next = entries.value.values.mapNotNull { old ->
            val restored = old.restoration(now, afterReboot) ?: return@mapNotNull null
            val timer = when {
                old.delivering -> old
                restored.fireImmediately -> pending(old, now)
                else -> restored.record
            }
            timer?.takeIf { it.timeLeft(now) in 1..(if (it.delivering) GRACE else MAX_MINUTES * 60_000L) }
        }.associateBy { it.address }
        replace(next)
        next.values.forEach { alarms.arm(it.token, it.timeLeft(now)) }
    }

    /** Called by both the in-service deadline and the OS. Duplicate alarms do not extend the grace period. */
    suspend fun fire(token: String): Boolean = transaction {
        val value = entries.value
        val timer = value.values.singleOrNull { it.token == token } ?: return@transaction false
        val now = clock()
        val next = when (timer.deliveryAction(now)) {
            SleepTimerDeliveryAction.CLEAR -> null
            SleepTimerDeliveryAction.EARLY -> timer
            SleepTimerDeliveryAction.BEGIN -> pending(timer, now)
            SleepTimerDeliveryAction.USE_PENDING -> timer
        }
        if (next == null) {
            replace(value - timer.address)
            false
        } else {
            replace(value + (next.address to next))
            alarms.arm(next.token, next.timeLeft(now))
            next.delivering
        }
    }

    /** Lock-free final check from inside the socket write lock. Never hold the timer mutex during I/O. */
    fun canDeliver(timer: SleepTimerRecord, address: MacAddress): Boolean =
        timer.delivering && timer.address.equals(address.value, ignoreCase = true) &&
            entries.value[timer.address] == timer && timer.deliveryRemaining(clock()) in 1..GRACE
}
