package me.kavishdevar.librepods.data

import java.io.Closeable
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs

/**
 * One service lease and one opaque connection own the receive-only series. All mutations and
 * publications share one lock. The supplied monotonic clock must be nonblocking; there is no IO,
 * worker, timer, persistence or application callback. Closing an old handle cannot affect its heir.
 */
internal class BatterySessionRepository(private val elapsedRealtime: () -> Long) {
    private class Side(val component: Int, private var state: BatterySessionPartState) {
        private val observations = ArrayDeque<BatterySessionObservation>()
        private var points: List<BatterySessionObservation>? = emptyList()
        var lastReceivedAt: Long? = null
            private set
        var level: Int? = null
            private set
        val lastObservation get() = observations.lastOrNull()

        fun snapshot(): BatterySessionSeries {
            // An unchanged level may refresh the timestamp without appending a point. Never expose
            // the mutable deque or copy a four-hour window for a timestamp-only update.
            val stable = points ?: Collections.unmodifiableList(observations.toList()).also { points = it }
            return BatterySessionSeries(component, stable, state, lastReceivedAt, level)
        }

        fun prune(now: Long) {
            while (observations.isNotEmpty() &&
                (observations.size > BATTERY_SESSION_MAX_OBSERVATIONS ||
                    now - observations.first().receivedAtElapsedMs > BATTERY_SESSION_WINDOW_MS)) {
                observations.removeFirst()
                points = null
            }
        }

        fun applyDecision(first: Battery?, received: Long, decision: Int): Boolean {
            if (first == null) return false
            state = when (decision and NativeBatterySessionReceipt.STATE_MASK) {
                NativeBatterySessionReceipt.DISCHARGING -> BatterySessionPartState.DISCHARGING
                NativeBatterySessionReceipt.CHARGING -> BatterySessionPartState.CHARGING
                NativeBatterySessionReceipt.UNAVAILABLE -> BatterySessionPartState.UNAVAILABLE
                else -> return false
            }
            lastReceivedAt = received
            level = first.level.takeUnless { state == BatterySessionPartState.UNAVAILABLE }
            if (decision and NativeBatterySessionReceipt.RESET_HISTORY != 0) {
                observations.clear()
                points = emptyList()
            }
            if (decision and NativeBatterySessionReceipt.APPEND_SAMPLE != 0) {
                observations.addLast(BatterySessionObservation(received, first.level))
                points = null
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
    private var headset: Side? = null
    private var expectsBuds = false

    private fun freshSides(state: BatterySessionPartState = BatterySessionPartState.WAITING) =
        listOf(Side(BatteryComponent.LEFT, state), Side(BatteryComponent.RIGHT, state))

    internal class Lease internal constructor(private val repository: BatterySessionRepository) : Closeable {
        fun connect(address: String, model: AirPodsModel = AirPodsModel.UNKNOWN): Connection? =
            repository.connect(this, address, model)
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

    private fun connect(expectedOwner: Lease, peer: String, model: AirPodsModel): Connection? = synchronized(lock) {
        if (owner !== expectedOwner) return null
        clear()
        val identity = batteryHistoryIdentity(peer)
        val now = elapsedRealtime()
        if (identity == null || now < 0) {
            publish()
            return null
        }
        address = identity
        val spec = AirPodsSpecs.getSpec(model)
        expectsBuds = spec.hasSeparateEarbuds
        if (spec.isHeadset) headset = Side(BatteryComponent.HEADSET, BatterySessionPartState.WAITING)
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
            if (headset != null) headset = Side(BatteryComponent.HEADSET, BatterySessionPartState.CLOCK_CHANGED)
            startedAt = now.coerceAtLeast(0)
            lastClock = now
            lastPacketAt = null
            publish()
            return false
        }
        lastClock = now
        if (received < startedAt || received > now || now - received > BATTERY_SESSION_MAX_DELIVERY_AGE_MS ||
            lastPacketAt?.let { received < it } == true) return false

        var leftReading: Battery? = null
        var rightReading: Battery? = null
        var headsetReading: Battery? = null
        var leftCount = 0
        var rightCount = 0
        var headsetCount = 0
        for (battery in batteries) {
            when (battery.component) {
                BatteryComponent.LEFT -> {
                    if (leftReading == null) leftReading = battery
                    leftCount = minOf(leftCount + 1, 2)
                }
                BatteryComponent.RIGHT -> {
                    if (rightReading == null) rightReading = battery
                    rightCount = minOf(rightCount + 1, 2)
                }
                BatteryComponent.HEADSET -> {
                    headsetReading = battery
                    headsetCount++
                }
            }
        }
        if (headsetReading != null) {
            // A complete single-battery report may precede model identification. Never
            // change an established session's form factor or mix it with a case report.
            if (expectsBuds || headsetCount != batteries.size) return false
            val side = headset ?: Side(BatteryComponent.HEADSET, BatterySessionPartState.WAITING)
                .also { headset = it }
            val sample = side.lastObservation
            val decision = NativeBatterySessionReceipt.reduce(
                side.lastReceivedAt ?: -1, side.level ?: -1, sample?.receivedAtElapsedMs ?: -1, sample?.level ?: -1,
                received, headsetReading.level, headsetReading.status, headsetCount > 1,
                BATTERY_SESSION_MAX_GAP_MS, BATTERY_SESSION_SAMPLE_INTERVAL_MS
            )
            val accepted = side.applyDecision(headsetReading, received, decision)
            side.prune(now)
            if (accepted) lastPacketAt = received
            publish()
            return accepted
        }
        if (headset != null) return false
        val (left, right) = sides
        val leftSample = left.lastObservation
        val rightSample = right.lastObservation
        val decisions = if (leftCount == 0 && rightCount == 0) 0 else NativeBatterySessionReceipt.reduceBoth(
            received, BATTERY_SESSION_MAX_GAP_MS, BATTERY_SESSION_SAMPLE_INTERVAL_MS,
            left.lastReceivedAt ?: -1, left.level ?: -1, leftSample?.receivedAtElapsedMs ?: -1, leftSample?.level ?: -1,
            leftCount, leftReading?.level ?: -1, leftReading?.status ?: -1,
            right.lastReceivedAt ?: -1, right.level ?: -1, rightSample?.receivedAtElapsedMs ?: -1, rightSample?.level ?: -1,
            rightCount, rightReading?.level ?: -1, rightReading?.status ?: -1
        )
        val leftAccepted = left.applyDecision(leftReading, received, decisions and NativeBatterySessionReceipt.LEFT_MASK)
        left.prune(now)
        val rightAccepted = right.applyDecision(rightReading, received, decisions ushr NativeBatterySessionReceipt.SIDE_BITS)
        right.prune(now)
        val accepted = leftAccepted || rightAccepted
        if (accepted) {
            expectsBuds = true
            lastPacketAt = received
        }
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
        headset = null
        expectsBuds = false
    }

    private fun publish() {
        val (left, right) = sides
        state.value = BatterySessionSnapshot(address, connection != null, left.snapshot(), right.snapshot(), headset?.snapshot())
    }
}

internal object NativeBatterySessionReceipt {
    init { System.loadLibrary("librepods_core") }

    const val STATE_MASK = 3
    const val DISCHARGING = 1
    const val CHARGING = 2
    const val UNAVAILABLE = 3
    const val RESET_HISTORY = 1 shl 2
    const val APPEND_SAMPLE = 1 shl 3
    const val SIDE_BITS = 4
    const val LEFT_MASK = (1 shl SIDE_BITS) - 1

    /** A single sensor uses the same native gap, charging and sample rules as a bud. */
    external fun reduce(
        lastReceipt: Long, previousLevel: Int, sampleAt: Long, sampleLevel: Int,
        received: Long, level: Int, status: Int, duplicate: Boolean, maxGap: Long, interval: Long
    ): Int

    /** Left then right receipt decisions. Each count is capped at two to mark duplicates. */
    external fun reduceBoth(
        received: Long, maxGap: Long, sampleInterval: Long,
        leftReceipt: Long, leftLevel: Int, leftSampleAt: Long, leftSampleLevel: Int,
        leftCount: Int, leftReceivedLevel: Int, leftReceivedStatus: Int,
        rightReceipt: Long, rightLevel: Int, rightSampleAt: Long, rightSampleLevel: Int,
        rightCount: Int, rightReceivedLevel: Int, rightReceivedStatus: Int
    ): Int
}
