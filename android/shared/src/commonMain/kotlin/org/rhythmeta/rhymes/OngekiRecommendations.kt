package org.rhythmeta.rhymes

import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class RecommendationOrder { Balanced, Gain, Nearest }

class OngekiGoal internal constructor(
    val label: String,
    val colorRank: String,
    val targetScore: Int? = null,
    val gap: Int? = null,
    val targetStars: Int = 0,
    val currentStars: Int = -1,
    val currentPercent: Double? = null,
    val combo: String? = null,
    val fullBell: Boolean = false,
) {
    val platinum get() = targetStars > 0
}

private class GoalOption(
    val goal: OngekiGoal, val rating: Int, val gain: Int, val effort: Double,
) {
    // A heuristic for ordering only. Lamps have no numeric score gap.
    val priority = sqrt(gain.toDouble()) / (1.0 + effort)
}

private class Suggestion(val entry: Recommendation, val option: GoalOption)

internal fun InstalledCatalog.ongekiRecommendations(
    profile: Profile, history: List<Play>, automatic: String, order: RecommendationOrder,
): Recommendations {
    val settings = BestSettings.defaults(Game.ONGEKI)
    val board = settings.ongekiStandings(profile, history.filter { it.profileId == profile.id }, this, automatic)
    fun floor(rows: List<Play>, capacity: Int) = rows.getOrNull(capacity - 1)?.let { (it.rating * 1000).roundToInt() } ?: 0
    val oldFloor = floor(board.best.old, settings.old)
    val newFloor = floor(board.best.recent, settings.recent)
    val recent = mutableListOf<Suggestion>()
    val old = mutableListOf<Suggestion>()
    val platinum = mutableListOf<Suggestion>()
    val missing = mutableListOf<Suggestion>()
    for (song in songs[profile.server].orEmpty()) for (chart in song.charts) {
        val constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: continue
        val key = chart.key(song.id, Game.ONGEKI)
        val best = board.records[key]
        val isNew = best?.isNew ?: board.season.recent(song, chart) ?: continue
        val current = best?.result as? ResultValue.Ongeki
        fun suggestion(option: GoalOption) = Suggestion(Recommendation(
            song, chart, key, constant, current, null, option.rating / 1000.0, option.gain / 1000.0, option.goal
        ), option)
        board.technicalGoal(constant, best, if (isNew) newFloor else oldFloor, chart.notes?.bell != 0, order)?.let {
            (if (isNew) recent else old).add(suggestion(it))
        }
        if (current == null || current.score <= 0) continue
        val maximum = (chart.notes?.total ?: 0) * 2
        if (maximum <= 0) continue
        board.platinumGoal(constant, current.platinum, maximum)?.let {
            (if (current.platinum == null) missing else platinum).add(suggestion(it))
        }
    }
    val ranking = when (order) {
        RecommendationOrder.Balanced -> compareBy<Suggestion> { it.entry.current == null }
            .thenByDescending { it.option.priority }
        RecommendationOrder.Gain -> compareByDescending<Suggestion> { it.option.gain }
            .thenBy { it.option.effort }
        RecommendationOrder.Nearest -> compareBy<Suggestion> { it.entry.current == null }
            .thenBy { it.option.goal.gap ?: Int.MAX_VALUE }
    }.thenByDescending { it.option.gain }.thenBy { it.entry.constant }.thenBy { it.entry.key }
    fun ranked(rows: List<Suggestion>) = rows.sortedWith(ranking).take(100).map { it.entry }
    return Recommendations(ranked(recent), ranked(old), ranked(platinum), ranked(missing))
}

private fun OngekiStandings.technicalGoal(
    constant: Double, best: Play?, floor: Int, hasBells: Boolean, order: RecommendationOrder,
): GoalOption? {
    val current = (best?.result as? ResultValue.Ongeki)?.score ?: 0
    if (current == OngekiRating.MAX) return null
    val combo = best?.combo
    val bell = best?.sync == "FB"
    val baseline = maxOf(floor, OngekiRating.technicalMillis(constant, current, combo, bell))
    val options = mutableListOf<GoalOption>()
    fun add(score: Int, label: String, tint: String, effort: Double, lamp: String? = combo, fb: Boolean = bell): Boolean {
        val rating = OngekiRating.technicalMillis(constant, score, lamp, fb)
        val gain = gainMillis(baseline, rating)
        if (gain <= 0) return false
        val goal = OngekiGoal(label, tint, score.takeIf { it > current },
            (score - current).takeIf { it > 0 && best != null }, combo = combo, fullBell = bell)
        options += GoalOption(goal, rating, gain, effort)
        return true
    }

    // First profitable rank and the next round-number milestone inside SSS / SSS+.
    for (target in OngekiRating.table.asReversed()) {
        if (target.score < 970_000 || target.score <= current) continue
        if (add(target.score, target.name, if (target.name == "MAX") "SSS+" else target.name,
                (target.score - current) / 1000.0)) break
    }
    if (current >= 1_000_000) {
        val end = if (current < 1_007_500) 1_007_500 else OngekiRating.MAX
        for (score in (current / 500 + 1) * 500 until end step 500) {
            if (add(score, score.toString(), if (end == 1_007_500) "SSS" else "SSS+", (score - current) / 1000.0)) break
        }
    }
    if (best != null) {
        if (!bell && hasBells) add(current, "FB", "AA", 0.5, fb = true)
        if (combo == null) add(current, "FC", "A", 1.0, lamp = "FC")
        if (combo != "AB" && combo != "AB+") add(current, "AB", "S", 3.0, lamp = "AB")
    }
    return when (order) {
        RecommendationOrder.Balanced -> options.maxByOrNull { it.priority }
        RecommendationOrder.Gain -> options.maxByOrNull { it.gain }
        RecommendationOrder.Nearest -> options.minByOrNull { it.goal.gap ?: Int.MAX_VALUE }
    }
}

private fun OngekiStandings.platinumGoal(constant: Double, score: Int?, maximum: Int): GoalOption? {
    if (score != null && score !in 0..maximum) return null
    val stars = score?.let { OngekiRating.platinumLevel(it, maximum) } ?: -1
    val baseline = maxOf(platinumFloor, OngekiRating.platinumMillis(constant, stars))
    // Rainbow five has no additional rating. A higher threshold may be needed to enter P50.
    for (level in maxOf(1, stars + 1)..5) {
        val target = OngekiRating.platinumMinimum(maximum, level) ?: continue
        val actual = OngekiRating.platinumLevel(target, maximum).coerceAtMost(5)
        val rating = OngekiRating.platinumMillis(constant, actual)
        val gain = gainMillis(baseline, rating)
        if (gain <= 0) continue
        val gap = score?.let { target - it }
        val goal = OngekiGoal("$actual★", "S", target, gap, targetStars = actual, currentStars = stars,
            currentPercent = score?.let { it * 100.0 / maximum })
        return GoalOption(goal, rating, gain, (gap ?: target) * 100.0 / maximum)
    }
    return null
}
