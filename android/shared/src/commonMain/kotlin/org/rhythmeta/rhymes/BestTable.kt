package org.rhythmeta.rhymes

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
        fun defaults(game: Game) = BestSettings(game.oldSlots, game.newSlots, filters = CatalogFilters.defaults(game))
        fun decode(raw: String) = Json.decodeFromString(serializer(), raw)
    }

    internal fun accepts(play: Play, category: String?, maximum: Int): Boolean {
        fun Set<String>.allows(value: String?) = isEmpty() || (value ?: "无") in this
        if (filters.difficulties.isNotEmpty() && (play.difficulty !in filters.difficulties ||
                play.result is ResultValue.Mai && play.constant !in filters.minLevel..filters.maxLevel)) return false
        return filters.categories.allows(category) && filters.types.allows(play.chartType) &&
            ranks.allows(play.result.rank.name) && clear.allows(play.clear) &&
            combo.allows(play.combo) && sync.allows(play.sync) &&
            stars.allows(dxStars(play.dxScore ?: 0, maximum).toString())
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
        add(Play(profile.id, song.title, chart.level(), chart.scoreType(profile.game), level, false,
            if (mai) ResultValue.Mai(101.0) else ResultValue.Chuni(1_010_000), 0, song.id,
            dxScore = if (mai) chart.notes?.total?.times(3) else null,
            combo = if (mai) "AP+" else "AJC", sync = if (mai) "FDX+" else "金 FC",
            clear = if (mai) null else "CATASTROPHY", chartKey = chart.key(song.id, profile.game)))
    }
}

fun BestSettings.calculate(profile: Profile, history: List<Play>, catalog: InstalledCatalog?, automatic: String): Best {
    val game = profile.game
    val songs = catalog?.songs?.get(profile.server).orEmpty()
    val candidates = if (theoretical) theory(profile, songs) else history.filter { it.profileId == profile.id }
    val player = profile.copy(gameVersion = version ?: profile.gameVersion)
    if (catalog != null && game == Game.MAIMAI) {
        return Library(listOf(player), player.id, candidates).maimaiBest(player, catalog, automatic, this)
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
        val adjusted = if (song != null && chart != null && game == Game.CHUNITHM) {
            if (chart.level() == "WE" || selected == null && !chart.playable) return@mapNotNull null
            val release = order[song.version]
            val cutoff = order[selected]
            if (release != null && cutoff != null && release < cutoff) return@mapNotNull null
            play.copy(constant = chart.constant?.takeIf { it in 1.0..20.0 } ?: play.constant,
                isNew = song.version?.equals(latest, true) ?: play.isNew)
        } else play
        adjusted.takeIf { it.rating > 0 && accepts(it, song?.category, 0) }
    }.sortedWith(compareByDescending<Play> { it.rating }.thenByDescending { it.result.pointsValue })
    val a = ranked.filterNot { it.isNew }.take(old)
    val b = ranked.filter { it.isNew }.take(recent)
    val sum = (a + b).sumOf { it.rating }
    return Best(a, b, if (game == Game.MAIMAI) sum else displayedPlayerRating(sum, old + recent))
}
