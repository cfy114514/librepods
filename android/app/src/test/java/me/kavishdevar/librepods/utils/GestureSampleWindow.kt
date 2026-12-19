package me.kavishdevar.librepods.utils

import kotlin.math.abs
import kotlin.math.pow

/** Bounded primitive history. The owning GestureDetector serializes access. */
internal class GestureSampleWindow(private val capacity: Int) {
    init { require(capacity > 0) }
    private val values = DoubleArray(capacity)
    private var start = 0
    var size = 0
        private set

    fun add(value: Double) {
        if (size == capacity) {
            values[start] = value
            start = (start + 1) % capacity
        } else {
            values[(start + size) % capacity] = value
            size++
        }
    }

    operator fun get(index: Int): Double {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException(index.toString())
        return values[(start + index) % capacity]
    }

    fun clear() { start = 0; size = 0 }
    fun isEmpty(): Boolean = size == 0

    fun recent(count: Int): List<Double> {
        require(count >= 0) { "Requested element count $count is less than zero." }
        val retained = minOf(count, size)
        return List(retained) { this[size - retained + it] }
    }

    fun averageLast(count: Int = size): Double = meanLast(count) { it }

    fun absoluteAverageLast(count: Int): Double = meanLast(count, ::abs)

    internal inline fun meanLast(count: Int = size, transform: (Double) -> Double): Double {
        require(count >= 0)
        val n = minOf(count, size)
        if (n == 0) return Double.NaN
        var sum = 0.0
        for (index in size - n until size) sum += transform(this[index])
        return sum / n
    }

    fun varianceLast(count: Int): Double {
        require(count >= 0)
        val n = minOf(count, size)
        if (n <= 1) return 0.0
        val mean = averageLast(n)
        return meanLast(n) {
            val difference = it - mean
            difference * difference
        }
    }

    fun normalizedVariance(mean: Double): Double = meanLast(size) { (it / mean - 1.0).pow(2) }
}
