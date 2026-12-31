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
        return ongekiBest(player, candidates, catalog, automatic)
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

private fun BestSettings.ongekiBest(
    profile: Profile, candidates: List<Play>, catalog: InstalledCatalog, automatic: String,
): Best {
    val game = Game.ONGEKI
    val versions = catalog.versions.options(game)
    val current = profile.gameVersion ?: automatic.ifBlank { versions.firstOrNull().orEmpty() }
    val latest = catalog.versions.canonical(game, current)
    val cutoff = versions.indexOf(latest)
    val songs = catalog.songs[profile.server].orEmpty().associateBy { it.id }
    val technical = mutableListOf<Play>()
    val platinum = mutableListOf<Pair<Play, Int>>()
    for (rows in candidates.filter { !it.historyOnly && it.result is ResultValue.Ongeki }.groupBy { it.chart }.values) {
        val best = rows.chartSummary() ?: continue
        val song = songs[best.songId] ?: continue
        val chart = song.charts.firstOrNull {
            it.level() == best.difficulty && it.scoreType(game) == best.chartType
        } ?: continue
        if (!chart.playable) continue
        val constant = level(chart, latest)?.takeIf { it in 1.0..20.0 } ?: continue
        val release = chart.originalVersion ?: song.ratingVersion
        if (versions.indexOf(release) in 0 until cutoff) continue
        val play = best.copy(title = song.title, constant = constant,
            isNew = release?.equals(latest, true) ?: best.isNew, chartKey = chart.key(song.id, game))
        val maximum = (chart.notes?.total ?: 0) * 2
        if (!accepts(play, song.category, maximum)) continue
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
    return Best(b, n, (millis / 50) / 1000.0, p.map { it.first })
}
