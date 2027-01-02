package org.rhythmeta.rhymes

import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class RecommendationOrder { Balanced, Nearest, Direct, Gain }

// Work in hundredths for CHUNITHM and thousandths for ONGEKI until display.
class RecommendationProgress internal constructor(val game: Game, total: Int, private val divisor: Int) {
    private val scale = if (game == Game.ONGEKI) 1000.0 else 100.0
    val current = total / (divisor * scale)
    val next = (total / divisor + 1) / scale
    private val earned = total % divisor
    val fraction = earned.toFloat() / divisor
    val percent = earned * 100 / divisor
    internal val remaining = divisor - earned
    val needed = remaining / scale
    internal fun averageGain(gain: Int) = gain / (divisor * scale)

    // Find the lowest score at each net gain, including jumps across rank thresholds.
    internal fun scores(start: Int, cap: Int, order: RecommendationOrder, gainAt: (Int) -> Int): Set<Int> {
        if (start > cap) return emptySet()
        val maximum = gainAt(cap)
        if (maximum <= 0) return emptySet()
        val steps = when (order) {
            RecommendationOrder.Direct -> intArrayOf(remaining)
            RecommendationOrder.Nearest -> intArrayOf(minOf(5, maximum, remaining))
            else -> intArrayOf(minOf(5, maximum), 10, 20, 30, remaining)
        }
        return buildSet {
            for (step in steps) {
                if (step > maximum) continue
                var low = start
                var high = cap
                while (low < high) {
                    val mid = (low + high) / 2
                    if (gainAt(mid) >= step) high = mid else low = mid + 1
                }
                add(low)
            }
        }
    }
}

class ChuniGoal internal constructor(
    val score: Int, val gap: Int?, internal val priority: Double,
)

class Recommendation(
    val song: CatalogSong, val chart: CatalogChart, val key: String, val constant: Double,
    val current: ResultValue?, val target: ChartRank?, val targetRating: Double, val gain: Double,
    val goal: OngekiGoal? = null, val chuniTarget: ChuniGoal? = null, val direct: Boolean = false,
) {
    val targetName = goal?.label ?: chuniTarget?.score?.toString() ?: requireNotNull(target).name
    val colorRank = goal?.colorRank ?: chuniTarget?.let { ResultValue.Chuni(it.score).rank.name } ?: requireNotNull(target).name
    val colorRating = if (goal?.platinum == true) targetRating * 20 else targetRating
    val fitGap = chart.fit?.fitDifficulty?.let { constant - it }
}

class Recommendations(
    val recent: List<Recommendation>, val old: List<Recommendation>,
    val platinum: List<Recommendation> = emptyList(), val missingPlatinum: List<Recommendation> = emptyList(),
    val progress: RecommendationProgress? = null,
)

private class Candidate(
    val song: CatalogSong, val chart: CatalogChart, val constant: Double,
    val current: ResultValue?, val entry: RatingChartEntry,
)

private val targets = chartRanks.takeWhile { it.achievement >= 97.0 }.asReversed()

private fun Candidate.chuniRecommendation(
    baseline: Double, progress: RecommendationProgress, order: RecommendationOrder,
): Recommendation? {
    val currentScore = (current as? ResultValue.Chuni)?.score
    val start = maxOf(targets.first().score, (currentScore ?: 0) + 1)
    val cap = targets.last().score
    if (start > cap) return null

    // Measure net gains after replacing the current result or the last occupied slot.
    val base = (baseline * 100).roundToInt()
    fun gainAt(score: Int) = (calculateSingleRating(constant, score) * 100).roundToInt() - base
    var best: ChuniGoal? = null
    for (low in progress.scores(start, cap, order, ::gainAt)) {
        val gap = currentScore?.let { low - it }
        val gain = gainAt(low)
        // A 500-point offset keeps tiny gaps from dominating. For unplayed charts
        // estimate effort from the target score without displaying a fictional gap.
        val effort = gap ?: (low - targets.first().score + 3000)
        val priority = sqrt(gain.toDouble()) / (500 + effort)
        if (best == null || priority > best.priority) {
            best = ChuniGoal(low, gap, priority)
        }
    }
    val goal = best ?: return null
    val gain = gainAt(goal.score)
    return Recommendation(song, chart, entry.chartId, constant, current, null,
        calculateSingleRating(constant, goal.score), progress.averageGain(gain), chuniTarget = goal,
        direct = gain >= progress.remaining)
}

fun InstalledCatalog.recommendations(
    profile: Profile, history: List<Play>, automaticVersion: String,
    oldSlots: Int = profile.game.oldSlots, newSlots: Int = profile.game.newSlots,
    orderBy: RecommendationOrder = RecommendationOrder.Balanced,
): Recommendations {
    require(oldSlots > 0 && newSlots > 0)
    val game = profile.game
    if (game == Game.ONGEKI) return ongekiRecommendations(profile, history, automaticVersion, orderBy)
    val mai = game == Game.MAIMAI
    val rules = if (mai) MaiVersionRules(profile, this, automaticVersion) else null
    val selected = profile.gameVersion?.takeIf { it.isNotBlank() }?.let { versions.canonical(game, it) }
    val latest = selected ?: automaticVersion
    val order = versions.options(game).withIndex().associate { it.value to it.index }
    val cutoff = order[selected]
    val scores = history.asSequence().filter { it.profileId == profile.id }
        .groupBy { it.chart }.mapValues { it.value.chartSummary() }
    val candidates = buildList {
        for (song in songs[profile.server].orEmpty()) {
            if (mai && ('宴' in song.category || song.category.contains("utage", true))) continue
            if (!mai && cutoff != null && (order[song.ratingVersion] ?: Int.MAX_VALUE) < cutoff) continue
            for (chart in song.charts) {
                if (!chart.playable) continue
                val constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: continue
                val level = chart.level()
                if (level == "WE" || level == "宴") continue
                val recent = if (rules != null) rules.isNew(song, chart) ?: continue
                    else latest.equals(song.ratingVersion, true)
                val best = scores[Triple("id:${song.id}", level, chart.scoreType(game))]
                val rating = when (val result = best?.result) {
                    is ResultValue.Mai -> MaiRating.calculate(constant, result.achievement,
                        best.combo ?: "AP".takeIf { result.circleAp }, rules?.afterCircle == true).toDouble()
                    is ResultValue.Ongeki -> OngekiRating.technical(constant, result.score, best.combo, best.sync == "FB")
                    is ResultValue.Chuni -> calculateSingleRating(constant, result.score)
                    null -> 0.0
                }
                val entry = RatingChartEntry(chart.key(song.id, game), song.id, rating, recent)
                add(Candidate(song, chart, constant, best?.result, entry))
            }
        }
    }.distinctBy { it.entry.chartId }

    // Slot selection is identical for both games. Only CHUNITHM averages and truncates the total.
    val best = calculatePlayerRating(candidates.map { it.entry }, oldSlots, newSlots)
    val oldFloor = best.best30.getOrNull(oldSlots - 1)?.rating ?: 0.0
    val newFloor = best.new20.getOrNull(newSlots - 1)?.rating ?: 0.0
    val slots = oldSlots + newSlots
    val progress = if (mai) null else RecommendationProgress(game, (best.total * 100).roundToInt(), slots)
    val recent = mutableListOf<Recommendation>()
    val old = mutableListOf<Recommendation>()
    for (candidate in candidates) {
        val entry = candidate.entry
        val baseline = maxOf(entry.rating, if (entry.isNew) newFloor else oldFloor)
        val group = if (entry.isNew) recent else old
        if (progress != null) {
            candidate.chuniRecommendation(baseline, progress, orderBy)?.let(group::add)
            continue
        }
        val current = (candidate.current?.pointsValue ?: 0.0) + 0.0001
        for (target in targets) {
            if (target.threshold(game) <= current) continue
            val rating = target.rating(game, candidate.constant)
            val delta = rating - baseline
            if (delta <= 0) continue
            val result = Recommendation(candidate.song, candidate.chart, entry.chartId, candidate.constant,
                candidate.current, target, rating, delta)
            group.add(result)
            break
        }
    }
    val byGain = compareBy<Recommendation> { it.gain }
    val ranking = when {
        mai -> byGain.thenByDescending { it.fitGap }.thenByDescending { it.target?.achievement }
        orderBy == RecommendationOrder.Balanced ->
            compareByDescending<Recommendation> { it.chuniTarget?.priority }.thenByDescending { it.gain }
        orderBy == RecommendationOrder.Nearest ->
            compareBy<Recommendation> { it.chuniTarget?.gap ?: Int.MAX_VALUE }.thenByDescending { it.gain }
        else -> byGain.thenByDescending { it.targetRating }
    }
    val limit = if (mai && scores.isEmpty()) 50 else 100
    fun ranked(items: List<Recommendation>) = items.sortedWith(ranking.thenBy { it.key }).take(limit)
    return Recommendations(ranked(recent), ranked(old), progress = progress)
}
