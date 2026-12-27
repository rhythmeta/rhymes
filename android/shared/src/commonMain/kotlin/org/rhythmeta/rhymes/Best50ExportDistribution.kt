package org.rhythmeta.rhymes

data class Best50ExportBucket(
    /** A rank or a DX star count ("0" through "6"). */
    val key: String,
    val count: Int,
    val proportion: Float,
)

data class Best50ExportDistribution(
    val total: Int,
    val buckets: List<Best50ExportBucket>,
)

data class Best50ExportDistributions(
    val ranks: Best50ExportDistribution,
    val dxStars: Best50ExportDistribution,
)

/** Presentation aggregates for the exported selection, independent of B15/B35 calculation. */
object Best50ExportDistributionCalculator {
    val rankOrder = chartRanks.map { it.name }
    private val starOrder = dxThresholds.indices.map(Int::toString)

    fun calculate(entries: List<BestPosterEntry>): Best50ExportDistributions {
        val rankCounts = entries.groupingBy { it.rank }.eachCount()
        // Zero is the repository's sentinel for unrecorded DX data and is excluded.
        // A recorded score below 85% remains a real zero-star result.
        val validDxEntries = entries.filter { entry ->
            entry.dxScore > 0 && entry.maxDxScore > 0 && entry.dxScore <= entry.maxDxScore
        }
        val starCounts = validDxEntries.groupingBy { entry ->
            dxStars(entry.dxScore, entry.maxDxScore).toString()
        }.eachCount()

        return Best50ExportDistributions(
            ranks = distribution(entries.size, rankOrder, rankCounts),
            dxStars = distribution(validDxEntries.size, starOrder, starCounts),
        )
    }

    private fun distribution(
        total: Int,
        order: List<String>,
        counts: Map<String, Int>,
    ): Best50ExportDistribution = Best50ExportDistribution(
        total = total,
        buckets = order.mapNotNull { key ->
            val count = counts[key] ?: return@mapNotNull null
            Best50ExportBucket(key = key, count = count, proportion = count.toFloat() / total)
        },
    )
}
