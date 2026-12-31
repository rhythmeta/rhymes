package org.rhythmeta.rhymes

import kotlin.time.Clock
import kotlin.uuid.Uuid

fun CatalogSong.displayTitle(game: Game): String =
    when {
        game == Game.CHUNITHM -> titleWithWorldsEndMarkers()
        game == Game.ONGEKI && charts.any { it.type == "lun" } -> "[LUNATIC] $title"
        else -> title
    }

class IosSongDetail(val profile: Profile, val song: CatalogSong, val catalog: InstalledCatalog) {
    private val game = profile.game
    val displayTitle = song.displayTitle(game)
    val regions = Server.entries.filter { region ->
        catalog.songs[region]?.any { it.id == song.id && it.playable } == true
    }.map { it.name.lowercase() }

    private var indexedLibrary: Library? = null
    private var songPlays: List<Play> = emptyList()

    fun scores(data: Library, chart: CatalogChart): List<Play> {
        val level = chart.level()
        val type = chart.scoreType(game)
        val key = chart.key(song.id, game)
        if (indexedLibrary !== data) {
            songPlays = data.playsFor(profile.id).filter { it.songId == song.id }
            indexedLibrary = data
        }
        return songPlays.filter {
            it.chartType == type &&
                it.difficulty == level && (level !in listOf("WE", "宴") || it.chartKey == null || it.chartKey == key)
        }
    }

    fun summary(rows: List<Play>) = rows.chartSummary()
    fun rank(play: Play) = play.result.rank.name

    @Throws(Exception::class)
    fun record(data: Library, chart: CatalogChart, value: Double, dx: Int, combo: String?, sync: String?,
               clear: String?, current: String, time: Long, platinum: Int): Library {
        val result = when (game) {
            Game.MAIMAI -> ResultValue.Mai(value, MaiRating.isAp(combo))
            Game.CHUNITHM -> ResultValue.Chuni(value.toInt())
            Game.ONGEKI -> ResultValue.Ongeki(value.toInt(), platinum.takeIf { it >= 0 })
        }
        val latest = catalog.isNewScore(profile, song, chart, catalog.versions.serverBadge(game, profile.server, current))
        return data.record(Play(profile.id, song.title, chart.level(), chart.scoreType(game),
            chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0, latest, result, time, song.id,
            dx.takeIf { it > 0 }, combo, sync, clear, recordId = Uuid.random().toString(), chartKey = chart.key(song.id, game)))
    }

    fun delete(data: Library, play: Play): Library {
        val index = data.plays.indexOfFirst { it === play && it.profileId == profile.id && it.songId == song.id && !it.bestOnly }
        return if (index < 0) data else data.copy(plays = data.plays.filterIndexed { i, _ -> i != index })
    }

    private fun entry(chart: CatalogChart) = SharedChart(song.id, chart.type, chart.difficulty)
    fun folders(data: Library) = data.collections[game].orEmpty().sortedBy { it.sortIndex }
    fun memberships(data: Library, chart: CatalogChart) = data.collectionItems[game].orEmpty()
        .filter { it.matchesChart(entry(chart)) }.map { it.collectionId }.toSet()

    @Throws(Exception::class)
    fun updateFolders(data: Library, chart: CatalogChart, selected: Set<String>): Library {
        fun uuid() = Uuid.random().toString()
        val now = Clock.System.now().toEpochMilliseconds()
        return folders(data).fold(data) { library, folder ->
            library.setMembership(game, folder.id, entry(chart), folder.id in selected, now, ::uuid)
        }
    }
}
