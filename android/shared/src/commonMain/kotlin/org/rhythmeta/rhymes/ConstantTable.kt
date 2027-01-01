package org.rhythmeta.rhymes

import kotlin.math.floor
import kotlin.math.roundToInt

internal const val LEVEL_EPSILON = 1e-7

data class ConstantEntry(
    val song: CatalogSong, val chart: CatalogChart, val tick: Int,
    val marker: String?, val best: Play?, val title: String,
) {
    val score: Int? get() = when (val result = best?.result) {
        is ResultValue.Chuni -> result.score
        is ResultValue.Ongeki -> result.score
        else -> null
    }
}

data class ConstantSection(val tick: Int, val label: String, val charts: List<ConstantEntry>)

internal fun CatalogChart.worldsEndStars(): Int? =
    filterLevel?.takeIf { it.isFinite() }?.roundToInt()?.minus(100)?.takeIf { it in 1..5 }
        ?: levelLabel?.count { it == '☆' || it == '★' }?.takeIf { it in 1..5 }
        ?: levelLabel?.toIntOrNull()?.takeIf { it in 1..5 }

private val regularNames = listOf("basic", "advanced", "expert", "master", "remaster", "ultima", "lunatic")

class ConstantTable(catalog: InstalledCatalog, profile: Profile, history: List<Play>) {
    companion object {
        fun maximum(game: Game, catalog: InstalledCatalog?): Double =
            if (game == Game.ONGEKI) maxOf(2.0, catalog?.highestConstant ?: 0.0)
            else CatalogFilters.defaults(game).maxLevel
    }

    private val game = profile.game
    private val mai = game == Game.MAIMAI
    private val entries: List<ConstantEntry>
    private val lastTick = (maximum(game, catalog) * 10).roundToInt()
    private val budget: Int

    init {
        val scoreOrder = compareBy<Play> { it.result.pointsValue }.thenBy { it.playedAt }
        val scores = history.filter { it.profileId == profile.id }.groupBy { it.chart }
            .mapValues { (_, plays) -> if (game != Game.CHUNITHM) plays.chartSummary() else plays.maxWithOrNull(scoreOrder) }
        entries = catalog.songs[profile.server].orEmpty().flatMap { song ->
            val party = song.category.contains("utage", true) || "宴" in song.category
            val title = if (game != Game.CHUNITHM) song.title else song.titleWithWorldsEndMarkers()
            song.charts.mapNotNull { chart ->
                val level = chart.level()
                val special = if (mai) party || level == "宴" else game == Game.CHUNITHM && level == "WE"
                if (game == Game.CHUNITHM && (party || level == "宴")) return@mapNotNull null
                val tick = if (!mai && special) chart.worldsEndStars() ?: return@mapNotNull null else {
                    val value = chart.constant?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
                    floor(value * 10 + LEVEL_EPSILON).toInt()
                }
                val marker = if (!special) null else {
                    val name = chart.difficulty.trim().trim('[', ']', '【', '】', '［', '］')
                    if (mai && (name.isBlank() || name.lowercase() in regularNames || name.equals("utage", true))) "宴"
                    else name.ifBlank { "？" }
                }
                val type = chart.scoreType(game)
                val exact = if (special) scores[Triple("key:${chart.key(song.id, game)}", level, type)] else null
                val best = exact ?: scores[Triple("id:${song.id}", level, type)]
                ConstantEntry(song, chart, tick, marker, best, if (level == "WE") song.title else title)
            }
        }.sortedWith(compareBy<ConstantEntry> { it.title.lowercase() }
            .thenByDescending { if (!mai && it.marker != null) 6 else regularNames.indexOf(it.chart.difficulty.lowercase()) }
            .thenBy { it.chart.type.lowercase() }.thenBy { it.chart.key(it.song.id, game) })
        budget = ConstantTableRange(entries.filter { it.marker == null }.mapNotNull { it.chart.constant }, lastTick).maximumCharts
    }

    fun select(filter: CatalogFilters, favorites: Set<String>, special: Boolean, scores: Boolean): ConstantSelection {
        val filtered = entries.filter {
            (it.marker != null) == special && (!filter.playableOnly || it.chart.playable) &&
                filter.matches(it.song, favorites)
        }
        val range = if (!special) ConstantTableRange(filtered.mapNotNull { it.chart.constant }, lastTick, budget) else null
        val groups = filtered.groupBy { it.tick }.entries.sortedByDescending { it.key }.map { (tick, rows) ->
            val label = if (special && !mai) "★$tick" else "${tick / 10}.${tick % 10}"
            ConstantSection(tick, label, if (mai && scores) rows.sortedByDescending { it.best?.result?.pointsValue } else rows)
        }
        return ConstantSelection(groups, range)
    }
}

class ConstantSelection internal constructor(
    private val groups: List<ConstantSection>, private val range: ConstantTableRange?,
) {
    fun constrain(request: CatalogFilters, previous: CatalogFilters = request): CatalogFilters {
        if (range == null) return request
        val low = request.minLevel
        val high = request.maxLevel
        val bounds = range.adjust(previous.minLevel..previous.maxLevel, low, high)
        return request.copy(minLevel = bounds.start, maxLevel = bounds.endInclusive)
    }

    fun sections(filter: CatalogFilters): List<ConstantSection> {
        if (range == null) return groups
        val first = (filter.minLevel * 10).roundToInt()
        val last = (filter.maxLevel * 10).roundToInt()
        return groups.mapNotNull { group ->
            when {
                group.tick !in first..last -> null
                group.tick != last -> group
                else -> group.copy(charts = group.charts.filter { it.chart.constant!! <= filter.maxLevel + LEVEL_EPSILON })
                    .takeIf { it.charts.isNotEmpty() }
            }
        }
    }
}
