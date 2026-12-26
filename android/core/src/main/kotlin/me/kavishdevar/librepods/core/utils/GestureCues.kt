package me.kavishdevar.librepods.core.utils

/** A directional tick is replaceable. An accepted command silences both ticks. */
internal class GestureCues(
    private val play: (sample: Int, left: Float, right: Float) -> Int,
    private val stop: (stream: Int) -> Unit
) {
    var tick = 0
    var yes = 0
    var no = 0

    private val ready = mutableSetOf<Int>()
    private val pitch = Axis()
    private val yaw = Axis()

    private inner class Axis {
        var stream = 0
        var last = -200L
        var positive = -200L
        var negative = -200L

        fun silence() {
            if (stream > 0) stop(stream)
            stream = 0
        }
    }

    @Synchronized fun loaded(id: Int, status: Int) {
        if (id > 0 && status == 0) ready.add(id)
    }

    @Synchronized fun direction(vertical: Boolean, positive: Boolean, now: Long) {
        if (tick !in ready) return
        val axis = if (vertical) pitch else yaw
        val previous = if (positive) axis.positive else axis.negative
        if (now - axis.last < 150 || now - previous < 200) return
        axis.silence()
        val left = if (vertical || !positive) 1f else 0f
        val right = if (vertical || positive) 1f else 0f
        axis.stream = play(tick, left, right)
        if (axis.stream <= 0) return
        axis.last = now
        if (positive) axis.positive = now else axis.negative = now
    }

    @Synchronized fun confirmation(answer: Boolean) {
        pitch.silence()
        yaw.silence()
        val sample = if (answer) yes else no
        if (sample in ready) play(sample, 1f, 1f)
    }
}
