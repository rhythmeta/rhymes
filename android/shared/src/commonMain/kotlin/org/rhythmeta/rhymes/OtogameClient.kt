package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val ORIGIN = "https://u.otogame.net"
private val Game.slug get() = if (this == Game.MAIMAI) "maimai" else "chunithm"
val Game.otogameUrl get() = "$ORIGIN/$slug/music"
class OtogameExpired : Exception()

class OtogameClient {
    private val http = HttpClient {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    }
    private var session: String? = null
    val connected get() = session != null
    fun disconnect() { session = null }

    private suspend fun get(game: Game, path: String, auth: String): JsonObject {
        val response = http.get("$ORIGIN/api/game/${game.slug}/$path") {
            header(HttpHeaders.Authorization, auth)
            header(HttpHeaders.Referrer, game.otogameUrl)
            accept(ContentType.Application.Json)
        }
        if (response.status.value in listOf(401, 403)) throw OtogameExpired()
        check(response.status.value == 200)
        val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        if (root.string("code") in listOf("unauthorized", "forbidden")) throw OtogameExpired()
        check(root.string("code") == "ok" || (path == "rating" && root["code"] == null))
        return root.getValue("data").jsonObject
    }

    suspend fun verify(game: Game, authorization: String) {
        require(authorization.length <= 16384 && Regex("(?i)Bearer [^\\s]+").matches(authorization))
        val data = get(game, "playlog?page=1", authorization)
        check(data["data"] is JsonArray && data["pagination"] is JsonObject)
        session = authorization
    }

    suspend fun fetch(profile: Profile, catalog: InstalledCatalog, version: String,
                      normalize: (String) -> String, progress: (Int, Int) -> Unit): OtogameBatch {
        require(profile.server == Server.JP)
        val auth = session ?: throw OtogameExpired()
        return otogameBatch(profile, catalog, version, normalize, progress) { path ->
            try {
                get(profile.game, path, auth)
            } catch (e: OtogameExpired) {
                if (session == auth && path != "rating") disconnect()
                throw e
            }
        }
    }
}

internal suspend fun otogameBatch(
    profile: Profile, catalog: InstalledCatalog, version: String, normalize: (String) -> String,
    progress: (Int, Int) -> Unit, read: suspend (String) -> JsonObject,
): OtogameBatch {
    require(profile.server == Server.JP)
    val mapper = OtogameMapper(profile, catalog, version, normalize)
    val records = mutableListOf<Play>()
    var fetched = 0
    for (page in 1..4) {
        val data = read("playlog?page=$page")
        val pagination = data.getValue("pagination").jsonObject
        check(pagination.int("page") == page)
        val total = checkNotNull(pagination.int("total_page")).coerceIn(1, 4)
        val rows = data.getValue("data").jsonArray
        fetched += rows.size
        rows.filterIsInstance<JsonObject>().mapNotNullTo(records) { mapper.play(it, false) }
        progress(page, total)
        if (rows.isEmpty() || page >= total) break
    }
    val ratings = if (profile.game == Game.MAIMAI) {
        try {
            val data = read("rating")
            listOf("rating_list", "new_rating_list").flatMap { key ->
                (data.field(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                    .mapNotNull { mapper.play(it, true) }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() } // DX Pass is optional.
    } else emptyList()
    return OtogameBatch(ScoreBatch(profile, fetched, records.sortedBy { it.playedAt }),
        if (ratings.isEmpty()) null else ScoreBatch(profile, ratings.size, ratings))
}

class OtogameBatch internal constructor(private val logs: ScoreBatch, private val ratings: ScoreBatch?) {
    fun merge(library: Library): Triple<Library, ImportSummary, Int> {
        val (updated, summary) = logs.merge(library)
        if (ratings == null) return Triple(updated, summary, 0)
        val (merged, best) = ratings.merge(updated)
        return Triple(merged, summary, best.updated)
    }
}

private val camelPart = Regex("_([a-z])")
private fun JsonObject.field(key: String) = get(key) ?: get(camelPart.replace(key) { it.groupValues[1].uppercase() })
private fun JsonObject.int(key: String) = (field(key) as? JsonPrimitive)?.intOrNull
private fun JsonObject.flag(key: String) = (field(key) as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.text(key: String) = (field(key) as? JsonPrimitive)?.contentOrNull
private val tagPrefix = Regex("^(?:\\[([^]]+)]|【([^】]+)】)\\s*")
private val spaces = Regex("\\s+")

private class OtogameMapper(
    val profile: Profile, val catalog: InstalledCatalog, val version: String, val normalize: (String) -> String,
) {
    val game = profile.game
    val mai = game == Game.MAIMAI
    val now = Clock.System.now().toEpochMilliseconds()
    fun title(value: String) = if (mai) normalize(value).replaceFirst(tagPrefix, "").lowercase().filter(Char::isLetterOrDigit)
        else value.trim().replace(spaces, " ")
    val songs = catalog.songs.getValue(Server.JP).groupBy { title(it.title).lowercase() }

    fun play(row: JsonObject, rating: Boolean): Play? {
        val music = row["music"] as? JsonObject ?: return null
        val name = music.string("name") ?: return null
        val index = row.int("difficulty")?.takeIf { it >= 0 }
            ?: (row.field("level_info") as? JsonObject)?.int("difficulty") ?: return null
        val level = when {
            index == 4 -> if (mai) "Re:M" else "ULT"
            mai && index == 10 -> "宴"
            !mai && index == 5 -> "WE"
            else -> listOf("BAS", "ADV", "EXP", "MAS").getOrNull(index) ?: return null
        }
        val type = when {
            !mai -> ""
            index == 10 -> "宴"
            music.flag("is_deluxe") == true -> "DX"
            else -> "标准"
        }
        val prefix = if (level == "WE") tagPrefix.find(name.trim()) else null
        val tag = if (mai && index == 10) music.text("utage_kanji_name") else
            prefix?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        val key = title(if (prefix == null) name else name.trim().removePrefix(prefix.value))
        if (key.isEmpty()) return null
        val candidates = songs[key.lowercase()].orEmpty()
        val exact = candidates.filter { title(it.title) == key }.ifEmpty { candidates }
        val (song, chart) = exact.flatMap { song -> song.charts.filter {
            (!mai || it.playable) && it.level() == level && it.scoreType(game) == type &&
                (tag.isNullOrBlank() || normalize(it.difficulty).filter(Char::isLetterOrDigit) == normalize(tag).filter(Char::isLetterOrDigit))
        }.map { song to it } }.singleOrNull() ?: return null
        val seconds = if (rating) 0L else row.text("play_date")?.toLongOrNull()
            ?.takeIf { it in 1..Long.MAX_VALUE / 1000 } ?: return null
        val score = row.int("score")
        val dx = if (mai) row.int("deluxe_score") ?: 0 else 0
        val notes = chart.notes?.total ?: 0
        if (dx < 0 || notes > 0 && dx > notes * 3) return null
        val combo = if (mai) listOf(null, "FC", "FC+", "AP", "AP+").getOrNull(row.int("combo_status") ?: 0)
        else when {
            score == 1010000 -> "AJC"
            row.flag("is_all_justice") == true -> "AJ"
            row.flag("is_full_combo") == true -> "FC"
            else -> null
        }
        val sync = if (mai) listOf(null, "FS", "FS+", "FDX", "FDX+", "SYNC").getOrNull(row.int("sync_status") ?: 0)
            else listOf(null, "金 FC", "铂 FC").getOrNull(row.int("full_chain_kind") ?: 0)
        val clear = if (mai) null else when (row.flag("is_clear")) {
            false -> "FAILED"
            true -> clearForSkill(row.int("skill_id"))
            null -> null
        }
        val result = if (mai) {
            val value = row.int("achievement")?.takeIf { it in 0..1010000 } ?: return null
            ResultValue.Mai(value / 10000.0, combo == "AP" || combo == "AP+")
        } else ResultValue.Chuni(score?.takeIf { it in 0..1010000 } ?: return null)
        val recordId = if (rating) null else {
            val id = music.text("music_id")?.takeIf { it.isNotBlank() } ?: return null
            val track = if (mai) row.int("track_no") ?: 0 else row.int("track")?.takeIf { it > 0 } ?: return null
            val identity = if (mai) listOf(profile.id.lowercase(), "otogame", id, index, seconds, track,
                row.int("achievement"), dx).joinToString("|")
            else JsonArray(listOf("otogame", profile.id, id, index.toString(), (seconds * 1000).toString(),
                track.toString()).map(::JsonPrimitive)).toString()
            val bytes = identity.encodeUtf8().sha256().substring(0, 16).toByteArray()
            bytes[6] = ((bytes[6].toInt() and 15) or (if (mai) 0x50 else 0x80)).toByte()
            bytes[8] = ((bytes[8].toInt() and (if (mai) 63 else 15)) or 128).toByte()
            Uuid.fromByteArray(bytes).toString()
        }
        return Play(profile.id, song.title, level, type, chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
            song.version?.let { catalog.versions.badge(game, it) } == version, result,
            if (rating) now else seconds * 1000, song.id, dx.takeIf { it > 0 }, combo, sync, clear,
            recordId = recordId, chartKey = chart.key(song.id, game), bestOnly = rating)
    }
    private fun clearForSkill(id: Int?): String = when (id) {
        100005, 100006, 101004, 101005, 101006, 102004, 102005, 102006,
        103002, 103003, 103004, 104002, 104003, 104004 -> "HARD"
        101007, 102007, 103005, 104005 -> "BRAVE"
        100008, 101008, 102008, 103006, 104006 -> "ABSOLUTE"
        100009, 102009, 103007, 104007 -> "CATASTROPHY"
        else -> "CLEAR"
    }
}
