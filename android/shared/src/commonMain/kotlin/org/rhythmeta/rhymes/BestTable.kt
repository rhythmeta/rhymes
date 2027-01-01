package org.rhythmeta.rhymes

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class BestConstant { Server, Fitted, Version }

@Serializable
data class BestSettings(
    val old: Int, val recent: Int,
    val theoretical: Boolean = false,
    val version: String? = null,
    val constant: BestConstant = BestConstant.Server,
    val filters: CatalogFilters,
    val ranks: Set<String> = emptySet(),
    val stars: Set<String> = emptySet(),
    val clear: Set<String> = emptySet(),
    val combo: Set<String> = emptySet(),
    val sync: Set<String> = emptySet(),
) {
    init { require(old in 1..99 && recent in 1..99) }

    fun encode() = Json.encodeToString(serializer(), this)

    companion object {
        fun difficultyOptions(game: Game) = listOf("BAS", "ADV", "EXP", "MAS") + when (game) {
            Game.MAIMAI -> "Re:M"
            Game.CHUNITHM -> "ULT"
            Game.ONGEKI -> "LUN"
        }

        fun defaults(game: Game) = BestSettings(game.oldSlots, game.newSlots, filters = CatalogFilters.defaults(game))
        fun decode(game: Game, raw: String): BestSettings {
            val saved = Json.decodeFromString(serializer(), raw)
            if (game != Game.ONGEKI) return saved
            return saved.copy(filters = saved.filters.migrateLevelRange(game).copy(
                difficulties = saved.filters.difficulties.intersect(difficultyOptions(game).toSet())
            ))
        }
    }

    internal fun accepts(play: Play, category: String?, maximum: Int): Boolean {
        fun Set<String>.allows(value: String?) = isEmpty() || (value ?: "无") in this
        if (filters.difficulties.isNotEmpty() && (play.difficulty !in filters.difficulties ||
                play.constant !in filters.minLevel..filters.maxLevel)) return false
        return filters.categories.allows(category) && filters.types.allows(play.chartType) &&
            ranks.allows(play.result.rank.name) && clear.allows(play.clear) &&
            combo.allows(play.combo) && sync.allows(play.sync) &&
            when (val result = play.result) {
                is ResultValue.Ongeki -> stars.isEmpty() || (result.platinum != null && maximum > 0 &&
                    OngekiRating.platinumLevel(result.platinum, maximum).coerceAtMost(5).toString() in stars)
                else -> stars.allows(dxStars(play.dxScore ?: 0, maximum).toString())
            }
    }

    internal fun level(chart: CatalogChart, latest: String): Double? {
        val override = when (constant) {
            BestConstant.Server -> null
            BestConstant.Fitted -> chart.fit?.fitDifficulty
            BestConstant.Version -> chart.constants.entries.firstOrNull { it.key.equals(latest, true) }?.value
        }
        return override?.takeIf { it > 0 } ?: chart.constant
    }
}

// Simulated scores exist only for the duration of this calculation.
private fun theory(profile: Profile, songs: List<CatalogSong>): List<Play> = buildList {
    val mai = profile.game == Game.MAIMAI
    for (song in songs) for (chart in song.charts) {
        val level = chart.constant?.takeIf { it in 1.0..20.0 } ?: continue
        if (chart.level() in listOf("WE", "宴")) continue
        if (profile.game == Game.ONGEKI) {
            add(Play(profile.id, song.title, chart.level(), chart.scoreType(profile.game), level, false,
                ResultValue.Ongeki(OngekiRating.MAX, chart.notes?.total?.times(2)), 0, song.id,
                combo = "AB+", sync = "FB", chartKey = chart.key(song.id, profile.game)))
            continue
        }
        add(Play(profile.id, song.title, chart.level(), chart.scoreType(profile.game), level, false,
            if (mai) ResultValue.Mai(101.0) else ResultValue.Chuni(1_010_000), 0, song.id,
            dxScore = if (mai) chart.notes?.total?.times(3) else null,
            combo = if (mai) "AP+" else "AJC", sync = if (mai) "FDX+" else "金 FC",
            clear = if (mai) null else "CATASTROPHY", chartKey = chart.key(song.id, profile.game)))
    }
}

fun BestSettings.calculate(profile: Profile, history: List<Play>, catalog: InstalledCatalog?, automatic: String): Best? {
    val game = profile.game
    val songs = catalog?.songs?.get(profile.server).orEmpty()
    val candidates = if (theoretical) theory(profile, songs) else history.filter { it.profileId == profile.id }
    val player = profile.copy(gameVersion = version ?: profile.gameVersion)
    if (game == Game.MAIMAI) {
        if (catalog == null || automatic.isBlank()) return null
        return Library(listOf(player), player.id, candidates).maimaiBest(player, catalog, automatic, this)
    }
    if (game == Game.ONGEKI) {
        if (catalog == null) return null
        return ongekiStandings(player, candidates, catalog, automatic).best
    }
    val versions = catalog?.versions
    val selected = player.gameVersion?.let { versions?.canonical(game, it) }
    val latest = selected ?: automatic
    val order = versions?.options(game).orEmpty().withIndex().associate { it.value to it.index }
    val byId = songs.associateBy { it.id }
    val ranked = candidates.groupBy { it.chart }.values.mapNotNull { rows ->
        val play = rows.chartSummary() ?: return@mapNotNull null
        val song = byId[play.songId]
        val chart = song?.charts?.firstOrNull { it.level() == play.difficulty && it.scoreType(game) == play.chartType }
        val adjusted = if (song != null && chart != null) {
            if (chart.level() == "WE" || selected == null && !chart.playable) return@mapNotNull null
            val release = order[song.ratingVersion]
            val cutoff = order[selected]
            if (release != null && cutoff != null && release < cutoff) return@mapNotNull null
            play.copy(constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: play.constant,
                isNew = song.ratingVersion?.equals(latest, true) ?: play.isNew)
        } else play
        adjusted.takeIf { it.rating > 0 && accepts(it, song?.category, 0) }
    }.sortedWith(compareByDescending<Play> { it.rating }.thenByDescending { it.result.pointsValue })
    val a = ranked.filterNot { it.isNew }.take(old)
    val b = ranked.filter { it.isNew }.take(recent)
    val sum = (a + b).sumOf { it.rating }
    return Best(a, b, displayedPlayerRating(sum, old + recent))
}

internal class OngekiSeason(profile: Profile, catalog: InstalledCatalog, automatic: String) {
    private val versions = catalog.versions.options(Game.ONGEKI)
    private val current = profile.gameVersion ?: automatic.ifBlank { versions.firstOrNull().orEmpty() }
    val latest = catalog.versions.canonical(Game.ONGEKI, current)
    private val cutoff = versions.indexOf(latest)

    // Null means this chart did not exist in the selected version.
    fun recent(song: CatalogSong, chart: CatalogChart, fallback: Boolean = false): Boolean? {
        val release = chart.originalVersion ?: song.ratingVersion
        if (!chart.playable || versions.indexOf(release) in 0 until cutoff) return null
        return release?.equals(latest, true) ?: fallback
    }
}

internal class OngekiStandings(
    val best: Best, val season: OngekiSeason, val totalMillis: Int,
    val platinumFloor: Int, val records: Map<String, Play>,
) {
    // Keep the remainder until after replacing a slot. Rounding each gain separately loses it.
    fun gainMillis(before: Int, after: Int): Int =
        (totalMillis - before + after) / 50 - totalMillis / 50
}

internal fun BestSettings.ongekiStandings(
    profile: Profile, candidates: List<Play>, catalog: InstalledCatalog, automatic: String,
): OngekiStandings {
    val game = Game.ONGEKI
    val season = OngekiSeason(profile, catalog, automatic)
    val records = mutableMapOf<String, Play>()
    val songs = catalog.songs[profile.server].orEmpty().associateBy { it.id }
    val technical = mutableListOf<Play>()
    val platinum = mutableListOf<Pair<Play, Int>>()
    for (rows in candidates.filter { !it.historyOnly && it.result is ResultValue.Ongeki }.groupBy { it.chart }.values) {
        val best = rows.chartSummary() ?: continue
        val song = songs[best.songId] ?: continue
        val chart = song.charts.firstOrNull {
            it.level() == best.difficulty && it.scoreType(game) == best.chartType
        } ?: continue
        val recent = season.recent(song, chart, best.isNew) ?: continue
        val constant = level(chart, season.latest)?.takeIf { it in 1.0..20.0 } ?: continue
        val key = chart.key(song.id, game)
        val play = best.copy(title = song.title, constant = constant, isNew = recent, chartKey = key)
        val maximum = (chart.notes?.total ?: 0) * 2
        if (!accepts(play, song.category, maximum)) continue
        records[key] = play
        if (play.rating > 0) technical += play
        val ps = OngekiRating.platinumMillis(play, maximum)
        if (ps > 0) platinum += play to ps
    }
    val ranked = technical.sortedWith(compareByDescending<Play> { it.rating }
        .thenByDescending { it.result.pointsValue }.thenBy { it.chartKey })
    val b = ranked.filterNot { it.isNew }.take(old)
    val n = ranked.filter { it.isNew }.take(recent)
    val p = platinum.sortedWith(compareByDescending<Pair<Play, Int>> { it.second }
        .thenByDescending { it.first.constant }.thenBy { it.first.chartKey }).take(50)
    val millis = (b + n).sumOf { (it.rating * 1000).roundToInt() } + p.sumOf { it.second }
    val best = Best(b, n, (millis / 50) / 1000.0, p.map { it.first })
    return OngekiStandings(best, season, millis, p.getOrNull(49)?.second ?: 0, records)
}
