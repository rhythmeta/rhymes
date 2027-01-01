package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ScoreOrder { Rating, Score, Constant, Platinum }

enum class ScoreDimension {
    Rank, Stars, Clear, Combo, Sync;

    fun options(game: Game): List<String> = when (this) {
        Rank -> (if (game == Game.ONGEKI) OngekiRating.ranks else chartRanks).map { it.name }
        Stars -> if (game == Game.ONGEKI) listOf("🌈5★", "5★", "4★", "3★", "2★", "1★", "0★", "—")
            else (6 downTo 0).map { "$it★" }
        Clear -> listOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED", "无")
        Combo -> if (game == Game.MAIMAI) listOf("AP+", "AP", "FC+", "FC", "无")
            else if (game == Game.ONGEKI) listOf("AB+", "AB", "FC", "无")
            else listOf("AJC", "AJ", "FC", "无")
        Sync -> if (game == Game.MAIMAI) listOf("FDX+", "FDX", "FS+", "FS", "SYNC", "无")
            else if (game == Game.ONGEKI) listOf("FB", "无")
            else listOf("彩 FC", "铂 FC", "金 FC", "无")
    }

    fun value(entry: QueryScore): String = when (this) {
        Rank -> entry.play.result.rank.name
        Stars -> when {
            entry.stars < 0 -> "—"
            entry.platinum != null && entry.stars == 6 -> "🌈5★"
            else -> "${entry.stars}★"
        }
        Clear -> entry.play.clear
        Combo -> entry.play.combo
        Sync -> entry.play.sync
    } ?: "无"

    fun distribution(game: Game, entries: List<QueryScore>): Map<String, Int> {
        val labels = if (this != Rank) options(game) else if (game == Game.MAIMAI)
            options(game).take(4) + "S+ 及以下" else options(game).take(6) + "其他"
        val counts = labels.associateWith { 0 }.toMutableMap()
        for (entry in entries) {
            val label = value(entry).takeIf { it in counts } ?: labels.last()
            counts[label] = counts.getValue(label) + 1
        }
        return counts
    }
}

@Serializable
data class ScoreFilters(val catalog: CatalogFilters, val selected: Map<ScoreDimension, Set<String>> = emptyMap()) {
    fun select(dimension: ScoreDimension, values: Set<String>) =
        copy(selected = if (values.isEmpty()) selected - dimension else selected + (dimension to values))

    fun encode() = Json.encodeToString(serializer(), this)

    companion object {
        fun restore(game: Game, raw: String?) = raw?.let {
            runCatching { Json.decodeFromString(serializer(), it) }.getOrNull()
        } ?: ScoreFilters(CatalogFilters.defaults(game))
    }
}

class QueryScore(val song: CatalogSong, val chart: CatalogChart, val play: Play, val key: String) {
    val maxDx = (chart.notes?.total ?: 0) * 3
    val platinum = (play.result as? ResultValue.Ongeki)?.platinum
    val platinumMaximum = (chart.notes?.total ?: 0) * 2
    val stars = when {
        play.result !is ResultValue.Ongeki -> dxStars(play.dxScore ?: 0, maxDx)
        platinum == null || platinumMaximum <= 0 || platinum > platinumMaximum -> -1
        else -> OngekiRating.platinumLevel(platinum, platinumMaximum)
    }
    val rating = play.rating
}

class ScoreQuery(
    profile: Profile, catalog: InstalledCatalog, history: List<Play>, automaticVersion: String,
    communityAliases: Map<String, List<String>>,
) {
    private val songs = catalog.songs[profile.server].orEmpty()
    private val search = CatalogSearchIndex(songs, catalog.aliases.toMutableMap().apply {
        communityAliases.forEach { (id, names) -> put(id, get(id).orEmpty() + names) }
    }, catalog.aliasIndex)

    private val entries: List<QueryScore> = buildList {
        val game = profile.game
        val circle = game == Game.MAIMAI && MaiVersionRules(profile, catalog, automaticVersion).afterCircle
        val records = history.filter { it.profileId == profile.id }
        val keyed = records.filter { it.chartKey != null }.groupBy { it.chartKey!!.lowercase() }
        val legacy = records.filter { it.chartKey == null }.groupBy { it.chart }
        for (song in songs) for (chart in song.charts) {
            val level = chart.level()
            if (level == "宴") continue
            val key = chart.key(song.id, game)
            val type = chart.scoreType(game)
            val rows = keyed[key.lowercase()].orEmpty()
            val older = legacy[Triple("id:${song.id}", level, type)].orEmpty()
            if (rows.isEmpty() && older.isEmpty()) continue
            val best = (rows + older).chartSummary() ?: continue
            if (best.result.pointsValue <= 0 && best.result !is ResultValue.Ongeki) continue
            val mai = best.result as? ResultValue.Mai
            val combo = best.combo ?: "AP".takeIf { mai?.circleAp == true }
            val play = best.copy(
                difficulty = level, chartType = type,
                constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: best.constant,
                combo = combo, result = mai?.copy(circleAp = circle && MaiRating.isAp(combo)) ?: best.result,
            )
            add(QueryScore(song, chart, play, key))
        }
    }.distinctBy { it.key }

    fun results(filters: ScoreFilters, favorites: Set<String>, order: ScoreOrder, ascending: Boolean): List<QueryScore> {
        val primary = when (order) {
            ScoreOrder.Rating -> compareBy<QueryScore> { it.rating }
            ScoreOrder.Score -> compareBy<QueryScore> { it.play.result.pointsValue }
            ScoreOrder.Constant -> compareBy<QueryScore> { it.play.constant }
            ScoreOrder.Platinum -> compareBy<QueryScore> { it.platinum }
        }
        val ordered = if (ascending) primary else primary.reversed()
        val directed = if (order == ScoreOrder.Platinum)
            compareBy<QueryScore> { it.platinum == null }.then(ordered) else ordered
        return entries.filter { entry ->
            filters.catalog.matches(entry.song, favorites, entry.chart) &&
                filters.selected.all { (dimension, values) -> dimension.value(entry) in values }
        }.sortedWith(directed.thenBy { it.song.title }.thenBy { it.key })
    }

    fun search(entries: List<QueryScore>, text: String): List<QueryScore> {
        if (text.isBlank()) return entries
        val query = CatalogSearch.prepare(text)
        val matches = mutableMapOf<String, Boolean>()
        return entries.filter { matches.getOrPut(it.song.id) { search.matches(it.song, query) } }
    }
}
