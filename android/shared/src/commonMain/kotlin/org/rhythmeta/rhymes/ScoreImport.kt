package org.rhythmeta.rhymes

import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

enum class ScoreSource { FISH, LXNS }

class ScoreImport(val source: ScoreSource, secrets: RhythmetaSecretStore) {
    private val fish by lazy { DivingFishClient(secrets) }
    private val snow by lazy { LxnsClient(secrets) }
    private val lxns get() = source == ScoreSource.LXNS

    fun connected() = if (lxns) snow.isConnected() else fish.isConnected()
    suspend fun disconnect() = if (lxns) snow.disconnect() else fish.disconnect()
    fun pendingUrl() = if (lxns) snow.authorizationUrl() else null
    suspend fun beginSnow() = snow.beginAuthorization()
    suspend fun exchange(code: String) = snow.exchange(code)
    suspend fun authorizeFish(open: (String, String) -> Unit) {
        val device = fish.authorize()
        open(device.url, device.userCode)
        fish.awaitAuthorization(device)
    }

    suspend fun fetch(profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch {
        val mai = profile.game == Game.MAIMAI
        val data = if (lxns) snow.records(profile.game) else fish.records(profile.game)
        val rows = when {
            lxns -> data["data"]
            mai -> data["records"]
            else -> (data["records"] as? JsonObject)?.get("best")
        } as? JsonArray ?: throw DivingFishException("invalid_response")
        val songs = if (lxns && !mai) {
            val list = snow.songs()["songs"] as? JsonArray ?: throw LxnsException("invalid_response")
            list.filterIsInstance<JsonObject>().associateBy { it.int("id") }
        } else emptyMap()
        val matcher = ChartMatcher(profile, catalog, version)
        val plays = rows.mapNotNull { row ->
            if (row !is JsonObject) null else matcher.decode(row, lxns, songs)
        }
        return ScoreBatch(profile, rows.size, plays)
    }
}

private fun JsonObject.int(name: String) = (get(name) as? JsonPrimitive)?.intOrNull
private val spaces = Regex("\\s+")
private fun titleKey(title: String) = title.trim().replace(spaces, " ")
private val weTitle = Regex("^(?:\\[([^]]+)]|【([^】]+)】)\\s*(.+)$")
internal data class ImportChart(val song: CatalogSong, val sheet: CatalogChart)

internal class ChartMatcher(val profile: Profile, val catalog: InstalledCatalog, val version: String) {
    private val game = profile.game
    private val mai = game == Game.MAIMAI
    private val now = Clock.System.now().toEpochMilliseconds()
    private val charts = catalog.songs[profile.server].orEmpty().flatMap { song ->
        song.charts.map { ImportChart(song, it) }
    }
    private val ids = charts.groupBy { it.sheet.providerId ?: it.song.id.toIntOrNull() }
    private val titles = charts.groupBy { titleKey(it.song.title).lowercase() }

    fun match(title: String, level: String, tag: String?, type: String = "", id: Int = 0): ImportChart? {
        val key = titleKey(title)
        fun candidates(list: List<ImportChart>?) = list.orEmpty().filter { (_, sheet) ->
            sheet.scoreType(game) == type && sheet.level() == level &&
                (tag.isNullOrBlank() || sheet.difficulty.removeSurrounding("【", "】").removeSurrounding("[", "]") == tag)
        }
        val matches = if (mai && id > 0) candidates(ids[id]) else emptyList()
        return matches.ifEmpty {
            if (title.isEmpty()) return null
            val byName = candidates(titles[key.lowercase()])
            byName.filter { titleKey(it.song.title) == key }.ifEmpty { byName }
        }.singleOrNull()
    }

    fun decode(row: JsonObject, lxns: Boolean, songs: Map<Int?, JsonObject>): Play? {
        val index = row.int("level_index") ?: return null
        val type = if (!mai) "" else when (row.string("type")?.lowercase()) {
            "dx" -> "DX"
            "sd", "std", "standard" -> "标准"
            "utage" -> "宴"
            else -> return null
        }
        val level = when {
            type == "宴" -> "宴"
            index == 4 -> if (mai) "Re:M" else "ULT"
            !mai && index == 5 -> "WE"
            else -> listOf("BAS", "ADV", "EXP", "MAS").getOrNull(index) ?: return null
        }
        val raw = row.int(if (lxns) "id" else "song_id") ?: 0
        val id = if (lxns && type == "DX" && raw in 1..9999) raw + 10000 else raw
        val remote = songs[id]
        val title = remote?.string("title") ?: row.string(if (lxns) "song_name" else "title").orEmpty()
        val we = if (level == "WE") weTitle.matchEntire(title.trim()) else null
        val tag = if (level != "WE") null else we?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?: (remote?.get("difficulties") as? JsonArray)?.filterIsInstance<JsonObject>()
                ?.singleOrNull { it.int("difficulty") == 5 }?.string("kanji")?.removeSurrounding("【", "】")
        val (song, chart) = match(we?.groupValues?.get(3) ?: title, level, tag, type, id) ?: return null

        val dx = if (mai) row.int("dx_score") ?: row.int("dxScore") ?: 0 else 0
        val total = chart.notes?.total ?: 0
        if (dx < 0 || total > 0 && dx > total * 3) return null
        val score = row.int("score")
        val combo = if (mai) when (row.string("fc")?.lowercase()) {
            "fc" -> "FC"
            "fcp", "fc+" -> "FC+"
            "ap" -> "AP"
            "app", "ap+" -> "AP+"
            else -> null
        } else if (score == 1010000) "AJC" else when (row.string(if (lxns) "full_combo" else "fc")?.lowercase()) {
            "fullcombo" -> "FC"
            "alljustice" -> "AJ"
            "alljusticecritical" -> "AJC"
            null, "" -> null
            else -> return null
        }
        val sync = if (mai) when (row.string("fs")?.lowercase()) {
            "s", "sync" -> "SYNC"
            "fs" -> "FS"
            "fsp", "fs+" -> "FS+"
            "fsd", "fdx" -> "FDX"
            "fsdp", "fdx+" -> "FDX+"
            else -> null
        } else when (row.string("full_chain")?.lowercase()) {
            "fullchain3" -> "彩 FC"
            "fullchain" -> "铂 FC"
            "fullchain2" -> "金 FC"
            null, "" -> null
            else -> return null
        }
        val clear = if (!mai && lxns) row.string("clear")?.uppercase()?.takeIf { it.isNotBlank() } else null
        if (clear != null && clear !in listOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED")) return null
        val result = if (mai) {
            val value = (row["achievements"] as? JsonPrimitive)?.doubleOrNull ?: return null
            if (value !in 0.0..101.0) return null
            ResultValue.Mai(value, combo == "AP" || combo == "AP+")
        } else ResultValue.Chuni(score?.takeIf { it in 0..1010000 } ?: return null)
        val time = if (lxns) row.string("play_time")?.takeIf { it.isNotBlank() } else null
        val date = time?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }?.takeIf { it > 0 }
        return Play(profile.id, song.title, level, type, chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
            catalog.isNewScore(profile, song, chart, version), result, date ?: now, song.id,
            dx.takeIf { it > 0 }, combo, sync, clear, chartKey = chart.key(song.id, game), bestOnly = date == null)
    }
}

data class ImportSummary(val fetched: Int, val updated: Int, val skipped: Int)

class ScoreBatch internal constructor(private val profile: Profile, private val fetched: Int, private val incoming: List<Play>) {
    // Compare against the latest library inside the same transaction as the write.
    fun merge(library: Library): Pair<Library, ImportSummary> {
        check(library.profiles.any { it.id == profile.id && it.game == profile.game && it.server == profile.server })
        val existing = library.playsFor(profile.id)
        val histories = existing.groupByTo(mutableMapOf()) { it.chart }
        fun fingerprint(p: Play) = listOf(p.chart, p.playedAt, p.result.pointsValue, p.dxScore ?: 0, p.combo, p.sync, p.clear)
        val seen = existing.filterNot { it.bestOnly }.mapTo(hashSetOf(), ::fingerprint)
        val recordIds = existing.mapNotNullTo(hashSetOf()) { it.recordId?.lowercase() }
        val additions = mutableListOf<Play>()
        val replaced = mutableSetOf<Play>()
        val importedAt = Clock.System.now().toEpochMilliseconds()
        // Dated plays take precedence when both forms occur in one batch.
        for (row in incoming.sortedBy { it.bestOnly || it.playedAt <= 0 }) {
            val undated = row.bestOnly || row.playedAt <= 0
            val play = if (row.playedAt > 0) row else row.copy(playedAt = importedAt)
            val history = histories.getOrPut(play.chart) { mutableListOf() }
            val snapshot = history.firstOrNull { it.bestOnly && it.sameScore(play) }
            if (play.bestOnly) {
                val before = history.chartSummary()
                if (snapshot == null && before != null && before.sameScore((history + play).chartSummary()!!)) continue
            } else if (undated && history.any { !it.bestOnly && it.sameScore(play) }) {
                // Undated play logs can contain lower scores as well as bests.
                continue
            }
            if (play.recordId != null && !recordIds.add(play.recordId.lowercase())) continue
            if (snapshot != null) {
                replaced.add(snapshot)
                history.remove(snapshot)
                if (undated && history.any { !it.historyOnly && it.sameScore(play) }) continue
            }
            // A later play log may supply the real date of an imported best.
            // Never coalesce two dated plays solely because their scores match.
            val fallback = if (undated) null else history.firstOrNull {
                it.usesImportTime && !it.historyOnly && it.sameScore(play)
            }
            if (!seen.add(fingerprint(play)) && fallback?.playedAt != play.playedAt) continue
            if (fallback != null) {
                if (fallback.playedAt != play.playedAt) seen.remove(fingerprint(fallback))
                replaced.add(fallback)
                history.remove(fallback)
            }
            val record = play.asHistoryRecord(undated, fallback)
            history.add(record)
            additions.add(record)
        }
        val summary = ImportSummary(fetched, additions.size, fetched - incoming.size)
        if (additions.isEmpty() && replaced.isEmpty()) return library to summary
        val kept = if (replaced.isEmpty()) library.plays else library.plays.filterNot { it in replaced }
        return library.copy(plays = kept + additions) to summary
    }
}

internal fun Play.sameScore(other: Play) =
    result == other.result && dxScore == other.dxScore && combo == other.combo &&
        sync == other.sync && clear == other.clear && playCount == other.playCount

internal fun Play.asHistoryRecord(undated: Boolean, fallback: Play? = null) = copy(
    bestOnly = false,
    usesImportTime = undated,
    cabinet = cabinet || fallback?.cabinet == true,
    recordId = recordId ?: fallback?.recordId ?: Uuid.random().toString(),
)
