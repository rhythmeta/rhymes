package org.rhythmeta.rhymes.preview.chuni
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.rhythmeta.rhymes.CatalogChart
import org.rhythmeta.rhymes.CatalogSong
import org.rhythmeta.rhymes.worldsEndStars
private val ChartPath = Regex("""charts/\d+/\d+_\d+\.c2s""")
private val AudioPath = Regex("""audio/\d+\.ogg""")
data class PreviewOption(
    val id: Int, val level: Int, val label: String, val chartPath: String, val audioPath: String,
    val title: String, val artist: String, val rating: String, val stars: Int?, val version: String,
)

private fun CatalogChart.previewDifficulty(): Int? = when (type.lowercase()) {
    "we" -> 5
    "std", "standard" -> listOf("basic", "advanced", "expert", "master", "ultima")
        .indexOf(difficulty.lowercase()).takeIf { it >= 0 }
    else -> null
}

internal class PreviewIndex(songs: List<Track>) {
    @Serializable
    data class Track(
        val id: Int,
        val title: String,
        val charts: List<Level>,
        val audio: String,
        val version: String? = null,
        @kotlinx.serialization.SerialName("we_kanji") val kanji: String? = null,
    )

    @Serializable
    data class Level(val type: Int, val path: String, val charter: String = "", val level: String = "")

    private val whitespace = Regex("""\s+""")
    private fun String.normalized() = trim().lowercase().replace(whitespace, " ")
    val byId = songs.associateBy { it.id }
    private val byTitle = songs.groupBy { it.title.normalized() }

    fun options(song: CatalogSong, type: String): List<PreviewOption> {
        val tracks = byTitle[song.title.normalized()] ?: return emptyList()
        return song.charts.filter { it.type.trim().equals(type, true) }
            .sortedWith(compareBy<CatalogChart> { it.previewDifficulty() })
            .mapNotNull { sheet ->
                val level = sheet.previewDifficulty() ?: return@mapNotNull null
                val tag = sheet.difficulty.trim().removeSurrounding("【", "】").removeSurrounding("[", "]").trim()
                // Some older WORLD'S END files use slot 04. The mapping's tag
                // distinguishes these from ULTIMA, irrespective of the filename.
                val matches = tracks.mapNotNull track@{ track ->
                    if (level == 5 && track.kanji != tag || level != 5 && !track.kanji.isNullOrBlank()) return@track null
                    val chart = track.charts.singleOrNull { it.type == level || level == 5 && it.type == 4 }
                        ?: return@track null
                    if (!ChartPath.matches(chart.path) || !AudioPath.matches(track.audio)) return@track null
                    track to chart
                }
                val (track, chart) = matches.singleOrNull()
                    ?: matches.singleOrNull { it.second.charter == sheet.designer }
                    ?: matches.maxByOrNull { it.first.id }
                    ?: return@mapNotNull null
                // Standard charts carry their displayed level in the mapping chart entry;
                // WORLD'S END entries leave `level` empty, so their level is the song's we_kanji.
                val rating = if (level == 5) track.kanji.orEmpty() else chart.level.ifEmpty { sheet.levelLabel.orEmpty() }
                PreviewOption(track.id, level, sheet.difficulty, chart.path, track.audio, song.title, song.artist, rating,
                    if (level == 5) sheet.worldsEndStars() else null, track.version.orEmpty())
            }.distinctBy { it.chartPath }
    }

    companion object {
        @Serializable
        private data class Index(val songs: List<Track>)

        private val json = Json { ignoreUnknownKeys = true }

        /** Parses the chusandump music index: `{ schemaVersion, songs, ... }`. */
        fun parse(text: String): PreviewIndex =
            PreviewIndex(json.decodeFromString(Index.serializer(), text).songs)
    }
}

class ChartUnavailable : Exception()
