package org.rhythmeta.rhymes

import kotlin.math.floor

object MaiRating {
    private val coefficients = listOf(
        0.0 to 0.0, 10.0 to 1.6, 20.0 to 3.2, 30.0 to 4.8, 40.0 to 6.4,
        50.0 to 8.0, 60.0 to 9.6, 70.0 to 11.2, 75.0 to 12.0, 79.9999 to 12.8,
        80.0 to 13.6, 90.0 to 15.2, 94.0 to 16.8, 96.9999 to 17.6, 97.0 to 20.0,
        98.0 to 20.3, 98.9999 to 20.6, 99.0 to 20.8, 99.5 to 21.1,
        99.9999 to 21.4, 100.0 to 21.6, 100.4999 to 22.2, 100.5 to 22.4,
    )
    fun coefficient(achievement: Double): Double = coefficients.lastOrNull { achievement >= it.first }?.second ?: 0.0
    fun isAp(fc: String?): Boolean = when (fc?.trim()?.lowercase()) {
        "ap", "ap+", "app" -> true
        else -> false
    }

    fun calculate(internalLevel: Double, achievement: Double, fc: String? = null, afterCircle: Boolean = false): Int {
        if (internalLevel <= 0.0 || achievement <= 0.0) return 0
        val base = floor(internalLevel * coefficient(achievement) / 100.0 * minOf(achievement, 100.5) + 0.000001).toInt()
        return base + if (afterCircle && isAp(fc)) 1 else 0
    }
}
