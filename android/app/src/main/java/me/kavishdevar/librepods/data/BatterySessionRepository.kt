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
            val first = batteries.firstOrNull { it.component == component } ?: return false
            val last = observations.lastOrNull()
            val decision = NativeBatterySessionReceipt.reduce(
                lastReceivedAt ?: -1, level ?: -1, last?.receivedAtElapsedMs ?: -1, last?.level ?: -1,
                received, first.level, first.status, batteries.count { it.component == component } > 1,
                BATTERY_SESSION_MAX_GAP_MS, BATTERY_SESSION_SAMPLE_INTERVAL_MS
            )
            state = when (decision and NativeBatterySessionReceipt.STATE_MASK) {
                NativeBatterySessionReceipt.DISCHARGING -> BatterySessionPartState.DISCHARGING
                NativeBatterySessionReceipt.CHARGING -> BatterySessionPartState.CHARGING
                NativeBatterySessionReceipt.UNAVAILABLE -> BatterySessionPartState.UNAVAILABLE
                else -> return false
            }
            lastReceivedAt = received
            level = first.level.takeUnless { state == BatterySessionPartState.UNAVAILABLE }
            if (decision and NativeBatterySessionReceipt.RESET_HISTORY != 0) observations.clear()
            if (decision and NativeBatterySessionReceipt.APPEND_SAMPLE != 0) {
                observations.addLast(BatterySessionObservation(received, first.level))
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

private object NativeBatterySessionReceipt {
    init { System.loadLibrary("librepods_core") }

    const val STATE_MASK = 3
    const val DISCHARGING = 1
    const val CHARGING = 2
    const val UNAVAILABLE = 3
    const val RESET_HISTORY = 1 shl 2
    const val APPEND_SAMPLE = 1 shl 3

    /** Low bits are the receipt state, followed by flags to reset and append observations. */
    external fun reduce(
        previousReceipt: Long, previousLevel: Int, observationAt: Long, observationLevel: Int,
        received: Long, level: Int, status: Int, duplicate: Boolean, maxGap: Long, sampleInterval: Long
    ): Int
}
