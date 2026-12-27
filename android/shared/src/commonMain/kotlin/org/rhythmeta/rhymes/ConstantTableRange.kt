package org.rhythmeta.rhymes

import kotlin.math.abs
import kotlin.math.roundToInt

/** Prefix counts at each slider tick. Count every chart, including multiple charts of one song. */
internal class ConstantTableRange(levels: List<Double>, private val lastTick: Int, catalogLimit: Int? = null) {
    private val below = IntArray(lastTick + 1)
    private val through = IntArray(lastTick + 1)
    val maximumCharts: Int

    init {
        val sorted = levels.filter(Double::isFinite).sorted()
        val tolerance = LEVEL_EPSILON
        for (tick in 10..lastTick) {
            val level = tick / 10.0
            var first = below[tick - 1]
            while (first < sorted.size && sorted[first] < level - tolerance) first++
            var end = first
            while (end < sorted.size && sorted[end] <= level + tolerance) end++
            below[tick] = first
            through[tick] = end
        }
        // Eleven consecutive tenths include both endpoints, e.g. 14.0 through 15.0.
        maximumCharts = catalogLimit ?: (10..(lastTick - 10)).maxOf { through[it + 10] - below[it] }
    }

    /** A restored selection keeps its lower bound. A drag keeps the moving endpoint. */
    fun adjust(
        currentRange: ClosedFloatingPointRange<Double>,
        minLevel: Double,
        maxLevel: Double,
    ): ClosedFloatingPointRange<Double> {
        if (!minLevel.isFinite() || !maxLevel.isFinite()) return currentRange
        val first = minLevel.toTenths()
        val second = maxLevel.toTenths()
        var lower = minOf(first, second)
        var upper = maxOf(first, second)
        val lowerChange = lower - currentRange.start.toTenths()
        val upperChange = upper - currentRange.endInclusive.toTenths()
        val keepLower = abs(lowerChange) >= abs(upperChange)
        while (lower < upper && through[upper] - below[lower] > maximumCharts) {
            if (keepLower) upper-- else lower++
        }
        return lower / 10.0..upper / 10.0
    }

    private fun Double.toTenths(): Int = (coerceIn(1.0, lastTick / 10.0) * 10.0).roundToInt()
}
