package me.kavishdevar.librepods.data

import java.io.Closeable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One service lease and one opaque connection own the receive-only series. All mutations and
 * publications share one lock. The supplied monotonic clock must be nonblocking; there is no IO,
 * worker, timer, persistence or application callback. Closing an old handle cannot affect its heir.
 */
internal class BatterySessionRepository(private val elapsedRealtime: () -> Long) {
    private class Side(val component: Int, private var state: BatterySessionPartState) {
        private val observations = ArrayDeque<BatterySessionObservation>()
        private var lastReceivedAt: Long? = null
        private var level: Int? = null

        fun snapshot() = BatterySessionSeries(component, observations.toList(), state, lastReceivedAt, level)

        fun prune(now: Long) {
            while (observations.isNotEmpty() &&
                (observations.size > BATTERY_SESSION_MAX_OBSERVATIONS ||
                    now - observations.first().receivedAtElapsedMs > BATTERY_SESSION_WINDOW_MS)) {
                observations.removeFirst()
            }
        }

        fun record(batteries: List<Battery>, received: Long): Boolean {
            val previousTime = lastReceivedAt
            if (previousTime != null && received <= previousTime) return false
            // Omission leaves the side alone. Duplicates invalidate it, even if one looks valid.
            val first = batteries.firstOrNull { it.component == component } ?: return false
            val battery = first.takeIf { it.isAvailableReading() && batteries.count { it.component == component } == 1 }
            val previousLevel = level
            lastReceivedAt = received
            level = battery?.level
            if (battery == null || battery.status != BatteryStatus.NOT_CHARGING) {
                observations.clear()
                state = if (battery == null) BatterySessionPartState.UNAVAILABLE else BatterySessionPartState.CHARGING
                return true
            }
            if (previousTime != null && received - previousTime > BATTERY_SESSION_MAX_GAP_MS ||
                previousLevel != null && battery.level !in (previousLevel - 10)..previousLevel) observations.clear()
            state = BatterySessionPartState.DISCHARGING
            val last = observations.lastOrNull()
            if (last == null || last.level != battery.level ||
                received - last.receivedAtElapsedMs >= BATTERY_SESSION_SAMPLE_INTERVAL_MS) {
                observations.addLast(BatterySessionObservation(received, battery.level))
            }
            return true
        }
    }

    private val lock = Any()
    private val state = MutableStateFlow(BatterySessionSnapshot())
    val snapshots: StateFlow<BatterySessionSnapshot> = state.asStateFlow()
    private var owner: Lease? = null
    private var connection: Connection? = null
    private var address = ""
    private var startedAt = 0L
    private var lastClock: Long? = null
    private var lastPacketAt: Long? = null
    private var sides = freshSides()

    private fun freshSides(state: BatterySessionPartState = BatterySessionPartState.WAITING) =
        listOf(Side(BatteryComponent.LEFT, state), Side(BatteryComponent.RIGHT, state))

    internal class Lease internal constructor(private val repository: BatterySessionRepository) : Closeable {
        fun connect(address: String): Connection? = repository.connect(this, address)
        override fun close() { repository.release(this) }
    }

    internal class Connection internal constructor(
        private val repository: BatterySessionRepository, private val owner: Lease
    ) : Closeable {
        /** Call only for fresh raw receive-path readings from this handle's original connection. */
        fun recordReceived(batteries: List<Battery>, receivedAtElapsedMs: Long): Boolean =
            repository.record(owner, this, batteries, receivedAtElapsedMs)
        override fun close() { repository.release(owner, this) }
    }

    fun claim(): Lease = synchronized(lock) {
        val lease = Lease(this)
        owner = lease
        clear()
        publish()
        lease
    }

    private fun connect(expectedOwner: Lease, peer: String): Connection? = synchronized(lock) {
        if (owner !== expectedOwner) return null
        clear()
        val identity = batteryHistoryIdentity(peer)
        val now = elapsedRealtime()
        if (identity == null || now < 0) {
            publish()
            return null
        }
        address = identity
        startedAt = now
        lastClock = now
        val next = Connection(this, expectedOwner)
        connection = next
        publish()
        next
    }

    private fun record(expectedOwner: Lease, expectedConnection: Connection, batteries: List<Battery>,
        received: Long): Boolean = synchronized(lock) {
        if (owner !== expectedOwner || connection !== expectedConnection) return false
        val now = elapsedRealtime()
        val previousClock = lastClock
        if (now < 0 || (previousClock != null && now < previousClock)) {
            // An elapsed-clock discontinuity cannot share a regression window with old points.
            sides = freshSides(BatterySessionPartState.CLOCK_CHANGED)
            startedAt = now.coerceAtLeast(0)
            lastClock = now
            lastPacketAt = null
            publish()
            return false
        }
        lastClock = now
        if (received < startedAt || received > now || now - received > BATTERY_SESSION_MAX_DELIVERY_AGE_MS ||
            lastPacketAt?.let { received < it } == true) return false

        var accepted = false
        for (side in sides) {
            if (side.record(batteries, received)) accepted = true
            side.prune(now)
        }
        if (accepted) lastPacketAt = received
        publish()
        accepted
    }

    private fun release(expectedOwner: Lease, expectedConnection: Connection? = null): Unit = synchronized(lock) {
        if (owner !== expectedOwner || (expectedConnection != null && connection !== expectedConnection)) return
        if (expectedConnection == null) owner = null
        connection = null
        publish()
    }

    private fun clear() {
        connection = null
        address = ""
        lastClock = null
        lastPacketAt = null
        sides = freshSides()
    }

    private fun publish() {
        val (left, right) = sides
        state.value = BatterySessionSnapshot(address, connection != null, left.snapshot(), right.snapshot())
    }
}
