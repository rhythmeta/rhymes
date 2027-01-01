package org.rhythmeta.rhymes

import kotlin.math.roundToLong
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ChartFit(
    val diff: String? = null, @SerialName("fit_diff") val fitDifficulty: Double? = null,
    val avg: Double? = null, val cnt: Double? = null,
)

data class ConstantChange(val version: String, val value: Double, val change: Double?)

fun CatalogChart.changes(versions: VersionIndex, game: Game = Game.MAIMAI): List<ConstantChange> {
    if (constants.size < 2) return emptyList()
    val order = versions.options(game).asReversed().withIndex().associate { it.value to it.index }
    val history = constants.mapNotNull { (raw, value) ->
        val name = raw.trim()
        if (name.isEmpty() || !value.isFinite()) return@mapNotNull null
        val version = if (name in order) name else versions.canonical(game, name)
        version to value
    }.sortedWith(compareBy({ order[it.first] ?: Int.MAX_VALUE }, { it.first.lowercase() }))
    val changes = mutableListOf<ConstantChange>()
    for ((version, value) in history) {
        val previous = changes.lastOrNull()?.value
        if (value == previous) continue
        val delta = previous?.let { ((value - it) * 10).roundToLong() / 10.0 }
        changes += ConstantChange(versions.badge(game, version), value, delta)
    }
    return if (changes.size < 2) emptyList() else changes.asReversed()
}

data class NoteShare(val name: String, val count: Int, val weight: Int) {
    val weighted get() = count * weight
}

fun NoteCounts.breakdown(game: Game) = buildList {
    fun note(label: String, count: Int?, weight: Int) {
        if (count != null && count > 0) add(NoteShare(label, count, weight))
    }
    if (game == Game.ONGEKI) {
        // OGKR T_TOTAL counts judged notes only. Bells are counted separately.
        if (tap != null && hold != null && side != null && sideHold != null && flick != null &&
            tap + hold + side + sideHold + flick == total) {
            add(NoteShare("TAP", tap, 1))
            add(NoteShare("HOLD", hold, 1))
            add(NoteShare("SIDE", side, 1))
            add(NoteShare("SIDE HOLD", sideHold, 1))
            add(NoteShare("FLICK", flick, 1))
        } else {
            total?.takeIf { it >= 0 }?.let { add(NoteShare("TOTAL", it, 1)) }
        }
        bell?.takeIf { it >= 0 }?.let { add(NoteShare("BELL", it, 0)) }
        return@buildList
    }
    note("TAP", tap, 1)
    note("HOLD", hold, 2)
    note("SLIDE", slide, 3)
    if (game == Game.MAIMAI) {
        note("TOUCH", touch, 1)
        note("BREAK", breakCount, 5)
    } else {
        note("AIR", air, 1)
        note("FLICK", flick, 1)
    }
}

data class ChartRank(val name: String, val achievement: Double, val score: Int) {
    fun threshold(game: Game) = if (game == Game.MAIMAI) achievement else score.toDouble()
    fun rating(game: Game, level: Double) = when (game) {
        Game.MAIMAI -> MaiRating.calculate(level, achievement).toDouble()
        Game.CHUNITHM -> calculateSingleRating(level, score)
        Game.ONGEKI -> OngekiRating.technical(level, score, null, false)
    }
}

val chartRanks = listOf(
    ChartRank("SSS+", 100.5, 1009000), ChartRank("SSS", 100.0, 1007500),
    ChartRank("SS+", 99.5, 1005000), ChartRank("SS", 99.0, 1000000),
    ChartRank("S+", 98.0, 990000), ChartRank("S", 97.0, 975000),
    ChartRank("AAA", 94.0, 950000), ChartRank("AA", 90.0, 925000),
    ChartRank("A", 80.0, 900000), ChartRank("BBB", 75.0, 800000),
    ChartRank("BB", 70.0, 700000), ChartRank("B", 60.0, 600000),
    ChartRank("C", 50.0, 500000), ChartRank("D", 0.0, 0),
)

val ResultValue.rank get() = (if (this is ResultValue.Ongeki) OngekiRating.ranks else chartRanks).first {
    when (this) {
        is ResultValue.Mai -> achievement >= it.achievement
        is ResultValue.Chuni -> score >= it.score
        is ResultValue.Ongeki -> score >= it.score
    }
}

fun NoteCounts.tolerance(game: Game, rank: ChartRank): List<Int> {
    if (game == Game.MAIMAI) {
        val weight = breakdown(game).sumOf { it.weighted }
        val budget = ((101.0 - rank.achievement) * 10).roundToLong() * weight
        return listOf(200, 500, 1000).map { (budget / it).coerceAtMost((tap ?: 0).toLong()).toInt() }
    }
    val size = total?.takeIf { it > 0 } ?: return emptyList()
    if (game == Game.ONGEKI) {
        // Each limit spends the entire loss budget independently. Life and
        // the number of bullets on the chart are not part of the score formula.
        val loss = (OngekiRating.MAX - rank.score).coerceAtLeast(0)
        fun limit(count: Int, penalty: Int) =
            (loss.toLong() * count / penalty).coerceAtMost(count.toLong()).toInt()
        return listOf(limit(size, 95_000), limit(size, 380_000), limit(size, 950_000),
            bell?.takeIf { it >= 0 }?.let { limit(it, 60_000) } ?: -1, loss / 10)
    }
    val budget = (1010000L - rank.score) * size
    return listOf(10000, 510000, 1010000).map { (budget / it).coerceAtMost(size.toLong()).toInt() }
}

internal val dxThresholds = listOf(0, 85, 90, 93, 95, 97, 99)

fun dxMinimum(maximum: Int, stars: Int) = dxThresholds.getOrNull(stars)?.let { (maximum * it + 99) / 100 }

fun dxStars(score: Int, maximum: Int): Int = if (maximum <= 0) 0 else
    dxThresholds.indexOfLast { score * 100L >= maximum.toLong() * it }

data class OverPower(val earned: Double, val maximum: Double)

fun overPower(constant: Double, score: Int, combo: String?): OverPower {
    val points = overPowerPoints(constant, score, combo)
    return OverPower(points.earned, points.maximum)
}

internal fun overPowerPoints(constant: Double, score: Int, combo: String?): OverPowerPoints {
    val base = (constant * 10).roundToLong() * 100
    val maximum = base + 3000
    val units = when {
        score == 1010000 -> maximum
        score >= 1007500 -> base + 2000 + (score - 1007500) * 3 / 10
        score >= 1005000 -> base + 1500 + (score - 1005000) / 5
        score >= 1000000 -> base + 1000 + (score - 1000000) / 10
        score >= 975000 -> base + (score - 975000) / 25
        else -> {
            val a = (base - 5000).coerceAtLeast(0)
            when {
                score >= 900000 -> a + (base - a) * (score - 900000) / 75000
                score >= 800000 -> a * (score - 700000) / 200000
                score >= 500000 -> a * (score - 500000) / 600000
                else -> 0L
            } / 10 * 10
        }
    }
    val bonus = when (combo) { "AJC" -> 250; "AJ" -> 200; "FC" -> 100; else -> 0 }
    return OverPowerPoints((units + bonus).coerceAtMost(maximum), maximum)
}
