package org.rhythmeta.rhymes

import kotlin.math.ceil
import kotlin.math.roundToLong

object ChuniPosterStats {
    /** Mean chart Rating over the section's slots (empty slots count as 0), half-up on hundredths. */
    fun sectionAverage(entries: List<BestPosterEntry>, slotCount: Int): Double {
        if (entries.isEmpty()) return 0.0
        val slots = slotCount.coerceAtLeast(1)
        val total = entries.sumOf { it.rating }
        val totalHundredths = (total * 100.0).roundToLong()
        return ((totalHundredths + slots / 2) / slots) / 100.0
    }

    fun sectionMetrics(entries: List<BestPosterEntry>): SectionMetrics? {
        if (entries.isEmpty()) return null
        return SectionMetrics(
            averageConstant = entries.sumOf { it.constant } / entries.size,
            averageScore = entries.sumOf { it.score } / entries.size.toDouble(),
        )
    }

    fun rankBuckets(entries: List<BestPosterEntry>): List<Bucket> = rankBucketsFor(entries) { it.rank }

    fun <T> rankBucketsFor(entries: List<T>, rankOf: (T) -> String?): List<Bucket> {
        val counts = entries.groupingBy(rankOf).eachCount()
        return RANK_ORDER.mapIndexedNotNull { index, rank ->
            counts[rank]?.let { count -> Bucket(rank, count, RANK_COLORS[index]) }
        }
    }

    fun constantBuckets(entries: List<BestPosterEntry>): List<Bucket> {
        if (entries.isEmpty()) return emptyList()
        val standard = CONSTANT_BANDS
            .map { band -> Bucket(band.key, entries.count { band.test(it.constant) }, band.color) }
            .filter { it.count > 0 }
        if (standard.size >= 2) return standard
        // A low-rated profile can sit entirely inside "< 13.5"; fall back to bands anchored
        // on its own ceiling so the bar still says something.
        val ceiling = ceil(entries.maxOf { it.constant }).toInt()
        val edges = intArrayOf(ceiling - 1, ceiling - 2, ceiling - 3)
        val bands = listOf(
            ConstantBand("${edges[0]}.0–${edges[0]}.9", { it >= edges[0] }, LOW_CONSTANT_COLORS[0]),
            ConstantBand("${edges[1]}.0–${edges[1]}.9", { it >= edges[1] && it < edges[0] }, LOW_CONSTANT_COLORS[1]),
            ConstantBand("${edges[2]}.0–${edges[2]}.9", { it >= edges[2] && it < edges[1] }, LOW_CONSTANT_COLORS[2]),
            ConstantBand("< ${edges[2]}.0", { it < edges[2] }, LOW_CONSTANT_COLORS[3]),
        )
        return bands
            .map { band -> Bucket(band.key, entries.count { band.test(it.constant) }, band.color) }
            .filter { it.count > 0 }
    }

    data class SectionMetrics(
        val averageConstant: Double,
        val averageScore: Double,
    )

    data class Bucket(val key: String, val count: Int, val color: Int)

    private val RANK_ORDER = chartRanks.map { it.name }

    private val RANK_COLORS = intArrayOf(
        0xFFC28A9E.toInt(), 0xFFC3A164.toInt(), 0xFFA08ABB.toInt(), 0xFF829FC0.toInt(), 0xFF74A79D.toInt(),
        0xFF94A57B.toInt(), 0xFFB39C83.toInt(), 0xFF9D99AD.toInt(), 0xFF879AA8.toInt(), 0xFFA3978F.toInt(),
        0xFF99929E.toInt(), 0xFF878592.toInt(), 0xFF7D8087.toInt(), 0xFF686C74.toInt(),
    )

    private val CONSTANT_BANDS = listOf(
        ConstantBand("15.5+", { it >= 15.5 }, 0xFFC08D7A.toInt()),
        ConstantBand("15.0–15.4", { it >= 15.0 && it < 15.5 }, 0xFFC2A469.toInt()),
        ConstantBand("14.5–14.9", { it >= 14.5 && it < 15.0 }, 0xFF9AA87E.toInt()),
        ConstantBand("14.0–14.4", { it >= 14.0 && it < 14.5 }, 0xFF7FA1A3.toInt()),
        ConstantBand("13.5–13.9", { it >= 13.5 && it < 14.0 }, 0xFF8A9BC0.toInt()),
        ConstantBand("< 13.5", { it < 13.5 }, 0xFF9D98AD.toInt()),
    )

    private val LOW_CONSTANT_COLORS = intArrayOf(0xFFC08D7A.toInt(), 0xFFC2A469.toInt(), 0xFF9AA87E.toInt(), 0xFF7FA1A3.toInt())

    private data class ConstantBand(val key: String, val test: (Double) -> Boolean, val color: Int)
}
