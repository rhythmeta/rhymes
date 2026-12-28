package org.rhythmeta.rhymes

/** Match by title and chart identity. Levels change between releases. */
class DanSongIndex(songs: List<CatalogSong>) {
    private val byId = songs.associateBy { it.id }
    private val byTitle = songs.groupBy { key(it.title) }

    fun resolve(track: DanTrack): DanSongMatch? {
        if (track.poolId != null) return null
        if (track.type != null) {
            val candidates = byTitle[key(track.title)].orEmpty().filter { song ->
                song.title == track.title && song.charts.any { it.level() != "宴" }
            }
            val matches = candidates.mapNotNull { song ->
                val chart = song.charts.singleOrNull {
                    val type = if (it.type.equals("standard", true)) "std" else it.type
                    type.equals(track.type, true) && it.difficulty.equals(track.difficulty, true)
                } ?: return@mapNotNull null
                DanSongMatch(song, chart.key(song.id, Game.MAIMAI), level = chart.levelLabel)
            }
            return matches.singleOrNull() ?: candidates.singleOrNull()?.let { DanSongMatch(it, null) }
        }
        if (track.isWorldsEnd) return resolveWorldsEnd(track)
        if (track.songId != null) {
            val song = byId[track.songId] ?: return null
            val sheet = song.charts.singleOrNull {
                !it.type.equals("we", true) && it.difficulty.equals(track.difficulty, true)
            }
            return DanSongMatch(song, sheet?.key(song.id, Game.CHUNITHM))
        }
        val title = track.title
        val candidates = byTitle[key(title)] ?: return null
        val sameType = candidates.filter { song ->
            song.charts.any { it.type.equals("we", true) == track.isWorldsEnd }
        }
        val exact = sameType.filter { it.title == title }.ifEmpty { sameType }
        val matches = exact.flatMap { song ->
            song.charts.filter { sheet ->
                (sheet.type.equals("std", true) || sheet.type.equals("standard", true)) &&
                    sheet.difficulty.equals(track.difficulty, true)
            }.map { DanSongMatch(song, it.key(song.id, Game.CHUNITHM)) }
        }
        // A retired chart can still link to the song, but must never inherit another chart's score.
        return matches.singleOrNull() ?: exact.singleOrNull()?.let { DanSongMatch(it, null) }
    }

    private fun resolveWorldsEnd(track: DanTrack): DanSongMatch? {
        val marker = track.level.substringBefore('☆')
        val stars = track.level.substringAfter('☆', "").toIntOrNull()
        val title = track.title.removePrefix("[$marker]").removePrefix("【$marker】").trim()
        val songs = if (track.songId != null) listOfNotNull(byId[track.songId])
            else byTitle[key(title)].orEmpty()
        val matches = songs.mapNotNull { song ->
            val sheet = song.charts.singleOrNull {
                it.type.equals("we", true) &&
                    key(it.difficulty.trim('【', '】', '[', ']')) == key(marker) &&
                    (stars == null || it.levelLabel?.count { c -> c == '☆' } == stars || it.levelLabel?.toIntOrNull() == stars)
            } ?: return@mapNotNull null
            DanSongMatch(song, sheet.key(song.id, Game.CHUNITHM))
        }
        if (matches.size <= 1) return matches.singleOrNull()
        // Random has six distinct jackets and score keys for the same WE marker and star count.
        // The parent shows a representative jacket, never a score from an arbitrary variant.
        val variants = matches.sortedBy { it.song.id }
        return DanSongMatch(
            song = variants.first().song,
            sheetKey = null,
            variants = variants.mapIndexed { index, match ->
                track.copy(
                    songId = match.song.id,
                    displayTitle = SharedMessage.Mode(match.song.title, index + 1),
                )
            },
        )
    }

    private fun key(title: String) = buildString {
        for (c in title) {
            if (c.isWhitespace()) continue
            when (c) {
                '“', '”' -> append('"')
                in '！'..'～' -> append(c - 0xFEE0)
                else -> append(c)
            }
        }
    }.lowercase()
}

data class DanSongMatch(
    val song: CatalogSong,
    val sheetKey: String?,
    val variants: List<DanTrack> = emptyList(),
    val level: String? = null,
)

/** Course lookups use the chart key even when a manual play only recorded type and difficulty. */
class DanDetail(
    catalog: InstalledCatalog, profile: Profile, version: String, category: DanClass, history: List<Play>,
) {
    private val songs = catalog.songs[profile.server].orEmpty()
    val index = DanSongIndex(songs)
    val pools = catalog.danPools(version, category.courses)
    val scores = buildMap<String, ResultValue> {
        val byId = songs.associateBy { it.id }
        for (play in history) {
            if (play.profileId != profile.id) continue
            val song = byId[play.songId] ?: continue
            val key = play.chartKey ?: song.charts.singleOrNull {
                it.level() == play.difficulty && it.scoreType(profile.game) == play.chartType
            }?.key(song.id, profile.game) ?: continue
            val previous = get(key)
            if (previous == null || previous.pointsValue < play.result.pointsValue) put(key, play.result)
        }
    }
}
