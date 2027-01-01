package org.rhythmeta.rhymes

class Recommendation(
    val song: CatalogSong, val chart: CatalogChart, val key: String, val constant: Double,
    val current: ResultValue?, val target: ChartRank?, val targetRating: Double, val gain: Double,
    val goal: OngekiGoal? = null,
) {
    val targetName = goal?.label ?: requireNotNull(target).name
    val colorRating = if (goal?.platinum == true) targetRating * 20 else targetRating
    val fitGap = chart.fit?.fitDifficulty?.let { constant - it }
}

class Recommendations(
    val recent: List<Recommendation>, val old: List<Recommendation>,
    val platinum: List<Recommendation> = emptyList(), val missingPlatinum: List<Recommendation> = emptyList(),
)

private class Candidate(
    val song: CatalogSong, val chart: CatalogChart, val constant: Double,
    val current: ResultValue?, val entry: RatingChartEntry,
)

private val targets = chartRanks.takeWhile { it.achievement >= 97.0 }.asReversed()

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
    val total = best.total
    val displayed = best.displayedRating
    val recent = mutableListOf<Recommendation>()
    val old = mutableListOf<Recommendation>()
    for (candidate in candidates) {
        val entry = candidate.entry
        val baseline = maxOf(entry.rating, if (entry.isNew) newFloor else oldFloor)
        val current = (candidate.current?.pointsValue ?: 0.0) + (if (mai) 0.0001 else 0.0)
        for (target in targets) {
            if (target.threshold(game) <= current) continue
            val rating = target.rating(game, candidate.constant)
            val delta = rating - baseline
            if (delta <= 0) continue
            if (!mai && displayedPlayerRating(total + delta, slots) <= displayed) continue
            val result = Recommendation(candidate.song, candidate.chart, entry.chartId, candidate.constant,
                candidate.current, target, rating, if (mai) delta else delta / slots)
            (if (entry.isNew) recent else old).add(result)
            break
        }
    }
    val byGain = compareBy<Recommendation> { it.gain }
    val ranking = if (mai) byGain.thenByDescending { it.fitGap }.thenByDescending { it.target?.achievement }
        else byGain.thenByDescending { it.targetRating }
    val limit = if (mai && scores.isEmpty()) 50 else 100
    fun ranked(items: List<Recommendation>) = items.sortedWith(ranking.thenBy { it.key }).take(limit)
    return Recommendations(ranked(recent), ranked(old))
}
