package org.rhythmeta.rhymes

import kotlin.math.roundToInt

/** Re:Fresh technical rating. Platinum contributes to a separate frame. */
object OngekiRating {
    // Level 6 is rainbow five stars, with the same rating as five stars.
    private val platinumThresholds = listOf(0, 94, 95, 96, 97, 98, 99)
    fun platinumLevel(score: Int, maximum: Int): Int = if (maximum <= 0) 0 else
        platinumThresholds.indexOfLast { score * 100L >= maximum.toLong() * it }.coerceAtLeast(0)

    fun platinumMinimum(maximum: Int, level: Int) =
        platinumThresholds.getOrNull(level)?.let { ((maximum * it.toLong() + 99) / 100).toInt() }

    // Integer thousandths, including the five-star cap at rainbow.
    internal fun platinumMillis(play: Play, maximum: Int): Int {
        val score = (play.result as? ResultValue.Ongeki)?.platinum ?: return 0
        if (score !in 0..maximum) return 0
        return platinumMillis(play.constant, platinumLevel(score, maximum))
    }

    internal fun platinumMillis(constant: Double, level: Int): Int {
        val tenths = (constant * 10).roundToInt()
        return level.coerceIn(0, 5) * tenths * tenths / 100
    }

    const val MAX = 1_010_000
    val ranks = listOf(
        "SSS+" to 1_007_500, "SSS" to 1_000_000, "SS" to 990_000, "S" to 970_000,
        "AAA" to 940_000, "AA" to 900_000, "A" to 850_000, "BBB" to 800_000,
        "BB" to 750_000, "B" to 700_000, "C" to 500_000, "D" to 0,
    ).map { (name, threshold) -> ChartRank(name, 0.0, threshold) }
    val table = listOf(ChartRank("MAX", 0.0, MAX)) + ranks

    // Interpolate in thousandths, truncating the increase from each lower endpoint.
    fun technical(constant: Double, score: Int, combo: String?, fullBell: Boolean): Double =
        technicalMillis(constant, score, combo, fullBell) / 1000.0

    internal fun technicalMillis(constant: Double, score: Int, combo: String?, fullBell: Boolean): Int {
        if (constant <= 0) return 0
        val level = (constant * 1000).roundToInt()
        val base = when {
            score >= MAX -> level + 2000
            score >= 1_007_500 -> level + 1750 + (score - 1_007_500) / 10
            score >= 1_000_000 -> level + 1250 + (score - 1_000_000) / 15
            score >= 990_000 -> level + 750 + (score - 990_000) / 20
            score >= 970_000 -> level + (score - 970_000) * 3 / 80
            score >= 900_000 -> level - 4000 + (score - 900_000) * 2 / 35
            score >= 800_000 -> level - 6000 + (score - 800_000) / 50
            score >= 500_000 -> ((level - 6000L) * (score - 500_000) / 300_000).toInt()
            else -> 0
        }
        val rank = when {
            score >= 1_007_500 -> 300
            score >= 1_000_000 -> 200
            score >= 990_000 -> 100
            else -> 0
        }
        val lamp = when {
            score == MAX -> 350
            combo == "AB" || combo == "AB+" -> 300
            combo == "FC" -> 100
            else -> 0
        }
        val bell = if (fullBell || score == MAX) 50 else 0
        return base.coerceAtLeast(0) + rank + lamp + bell
    }
}
