package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

class InvalidChuniArchive : Exception()

internal val archiveJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class TrackIndex(val songs: List<ArchiveTrack>)

@Serializable
private data class ArchiveTrack(
    val id: Int, val title: String, @SerialName("we_kanji") val tag: String? = null,
)

// Cabinet music IDs differ from the IDs in the local catalog. Only fetch the public mapping.
private object ArchiveTracks {
    private val mutex = Mutex()
    private var cached: Map<Int, ArchiveTrack>? = null
    suspend fun load(): Map<Int, ArchiveTrack> = mutex.withLock {
        cached?.let { return it }
        val client = HttpClient { install(HttpTimeout) { requestTimeoutMillis = 30_000 } }
        try {
            val response = client.get("https://chusandump.rhythmeta.org/music.json")
            check(response.status.value == 200)
            val tracks = archiveJson.decodeFromString<TrackIndex>(response.bodyAsText()).songs
            check(tracks.isNotEmpty())
            tracks.associateBy { it.id }.also { cached = it }
        } finally {
            client.close()
        }
    }
}

@Serializable
class ChuniArchive internal constructor(
    private val gameId: String? = null,
    private val userPlaylogList: JsonArray? = null,
    private val userMusicDetailList: JsonArray? = null,
) {
    suspend fun batch(profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch {
        require(profile.game == Game.CHUNITHM)
        val plays = userPlaylogList.orEmpty()
        val best = userMusicDetailList.orEmpty()
        if ((gameId != null && gameId != "SDHD") || (plays.isEmpty() && best.isEmpty())) throw InvalidChuniArchive()
        val tracks = ArchiveTracks.load()
        val matcher = ChartMatcher(profile, catalog, version)
        val now = Clock.System.now().toEpochMilliseconds()
        fun parse(element: JsonElement, snapshot: Boolean): Play? {
            val row = element as? JsonObject ?: return null
            fun number(name: String) = (row[name] as? JsonPrimitive)?.intOrNull
            fun flag(name: String) = (row[name] as? JsonPrimitive)?.booleanOrNull
            val track = tracks[number("musicId") ?: return null] ?: return null
            val level = levels.getOrNull(number("level") ?: return null) ?: return null
            val tag = track.tag?.takeIf { level == "WE" && it.isNotBlank() }
            val (song, chart) = matcher.match(track.title, level, tag) ?: return null
            val score = number(if (snapshot) "scoreMax" else "score")?.takeIf { it in 0..1_010_000 } ?: return null
            val time = if (snapshot) now else {
                val date = row.string("userPlayDate")?.trim()?.replace(' ', 'T') ?: return null
                // Cabinet timestamps without an explicit offset are in Japan time.
                val instant = Instant.parseOrNull(date) ?: Instant.parseOrNull(date + "+09:00") ?: return null
                instant.toEpochMilliseconds().takeIf { it > 0 } ?: return null
            }
            val clear = if (snapshot) when (number("isSuccess")) {
                0 -> "FAILED"
                1 -> "CLEAR"
                2 -> "HARD"
                3 -> "BRAVE"
                4 -> "ABSOLUTE"
                5, 6 -> "CATASTROPHY"
                else -> null
            } else when (flag("isClear")) {
                true -> "CLEAR"
                false -> "FAILED"
                null -> null
            }
            val combo = when {
                score == 1_010_000 -> "AJC"
                flag("isAllJustice") == true -> "AJ"
                flag("isFullCombo") == true -> "FC"
                else -> null
            }
            val chain = when (number(if (snapshot) "fullChain" else "fullChainKind")) {
                1 -> "铂 FC"
                2 -> "金 FC"
                3 -> "彩 FC"
                else -> null
            }
            return Play(profile.id, song.title, level, "", chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
                song.ratingVersion?.let { catalog.versions.badge(profile.game, it) } == version, ResultValue.Chuni(score),
                time, song.id, combo = combo, sync = chain, clear = clear,
                chartKey = chart.key(song.id, profile.game), bestOnly = snapshot)
        }
        // Apply plays before snapshots so a best already represented in history adds no extra record.
        return ScoreBatch(profile, plays.size + best.size, buildList {
            plays.mapNotNullTo(this) { parse(it, false) }
            best.mapNotNullTo(this) { parse(it, true) }
        })
    }

    companion object {
        private val levels = listOf("BAS", "ADV", "EXP", "MAS", "ULT", "WE")
    }
}
