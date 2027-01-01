package org.rhythmeta.rhymes

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Game(val oldSlots: Int, val newSlots: Int) {
    MAIMAI(35, 15), CHUNITHM(30, 20), ONGEKI(50, 10);

    val servers: List<Server> get() = if (this == ONGEKI) listOf(Server.JP) else Server.entries
}

@Serializable
enum class Server { CN, INTL, JP }

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val game: Game,
    val server: Server,
    val title: String = "",
    val gameVersion: String? = null,
    val avatarFile: String? = null,
    val sourceId: String? = null,
    val createdAt: Long = 0,
    val trophyId: Int? = null,
    val previewAppearance: ChuniPreviewAppearance? = null,
    val showJapaneseVersions: Boolean = false,
    val showJapaneseDates: Boolean = false,
) {
    init { require(id.isNotBlank() && name.isNotBlank() && server in game.servers) }
}

@Serializable
sealed interface ResultValue {
    @Serializable
    data class Mai(val achievement: Double, val circleAp: Boolean = false) : ResultValue {
        init { require(achievement in 0.0..101.0) }
    }
    @Serializable
    data class Ongeki(val score: Int, val platinum: Int? = null, val battle: Int? = null) : ResultValue {
        init {
            require(score in 0..OngekiRating.MAX)
            require(platinum == null || platinum >= 0)
            require(battle == null || battle >= 0)
        }
    }
    @Serializable
    data class Chuni(val score: Int) : ResultValue {
        init { require(score in 0..1_010_000) }
    }
}

@Serializable
data class Play(
    val profileId: String,
    val title: String,
    val difficulty: String,
    val chartType: String,
    val constant: Double,
    val isNew: Boolean,
    val result: ResultValue,
    val playedAt: Long,
    val songId: String? = null,
    val dxScore: Int? = null,
    val combo: String? = null,
    val sync: String? = null,
    val clear: String? = null,
    val playCount: Int? = null,
    val recordId: String? = null,
    val chartKey: String? = null,
    val bestOnly: Boolean = false,
    // A cabinet replacement superseded this play, but it still belongs in the timeline.
    val historyOnly: Boolean = false,
    // International cabinet updates supersede previous cabinet scores only.
    val cabinet: Boolean = false,
    val usesImportTime: Boolean = false,
) {
    init {
        // The x0o0x_ track in maimai has a single ideographic space as both title and ID.
        require(title.isNotBlank() || (!songId.isNullOrEmpty() && title.isNotEmpty()))
        require(difficulty.isNotBlank() && (constant in 1.0..20.0 || constant == 0.0 && chartKey != null))
    }
    val rating get() = if (constant == 0.0 || difficulty == "WE" || difficulty == "宴") 0.0 else when (result) {
        is ResultValue.Mai -> MaiRating.calculate(constant, result.achievement,
            if (result.circleAp) "ap" else null, result.circleAp).toDouble()
        is ResultValue.Ongeki -> OngekiRating.technical(constant, result.score, combo, sync == "FB")
        is ResultValue.Chuni -> calculateSingleRating(constant, result.score)
    }
    val chart get() = Triple(if (chartKey != null && (difficulty == "WE" || difficulty == "宴")) "key:$chartKey" else songId?.let { "id:$it" } ?: "title:${title.trim().lowercase()}", difficulty, chartType)
}

internal val bestScoreOrder = compareBy<Play>({ it.result.pointsValue }, { it.playCount ?: 0 }, { it.bestOnly }, { it.playedAt })

class ChartHistoryEntry(val play: Play, val isBest: Boolean)

// A snapshot has no reliable play time. Pin it above dated plays and retain
// the original source for deletion, never the composite chartSummary().
fun List<Play>.chartHistory(): List<ChartHistoryEntry> {
    val source = asSequence().filterNot { it.historyOnly }.maxWithOrNull(bestScoreOrder)
    return sortedWith(compareByDescending<Play> { it.bestOnly }.thenByDescending { it.playedAt })
        .map { ChartHistoryEntry(it, it === source) }
}

// Lamps and DX scores are independent personal bests, even when earned on different plays.
fun List<Play>.chartSummary(): Play? {
    if (any { it.historyOnly }) return filterNot { it.historyOnly }.chartSummary()
    val best = maxWithOrNull(bestScoreOrder) ?: return null
    fun strongest(order: List<String>, value: (Play) -> String?) =
        order.firstOrNull { lamp -> any { value(it) == lamp } } ?: value(best)
    if (best.result is ResultValue.Ongeki) {
        val results = mapNotNull { it.result as? ResultValue.Ongeki }
        return best.copy(
            result = best.result.copy(
                platinum = results.mapNotNull { it.platinum }.maxOrNull(),
                battle = null,
            ),
            combo = strongest(listOf("AB+", "AB", "FC")) { it.combo },
            sync = strongest(listOf("FB")) { it.sync },
        )
    }
    return if (best.result is ResultValue.Mai) best.copy(
        dxScore = maxOfOrNull { it.dxScore ?: 0 }?.takeIf { it > 0 },
        playCount = maxOfOrNull { it.playCount ?: 0 }?.takeIf { it > 0 },
        combo = strongest(listOf("AP+", "AP", "FC+", "FC")) { it.combo },
        sync = strongest(listOf("FDX+", "FDX", "FS+", "FS", "SYNC")) { it.sync },
    ) else best.copy(
        clear = strongest(listOf("CATASTROPHY", "ABSOLUTE", "BRAVE", "HARD", "CLEAR", "FAILED")) { it.clear },
        combo = strongest(listOf("AJC", "AJ", "FC")) { it.combo },
        sync = strongest(listOf("彩 FC", "铂 FC", "金 FC")) { it.sync },
    )
}

data class Best(
    val old: List<Play>, val recent: List<Play>, val rating: Double,
    val platinum: List<Play> = emptyList(),
)

@Serializable
data class Library(
    val profiles: List<Profile> = emptyList(),
    val activeId: String? = null,
    val plays: List<Play> = emptyList(),
    val favorites: Map<Game, Set<String>> = emptyMap(),
    val collections: Map<Game, List<BackupCollection>> = emptyMap(),
    val collectionItems: Map<Game, List<BackupCollectionItem>> = emptyMap(),
) {
    // Derived data belongs to one immutable snapshot and is never serialized.
    private val history by lazy {
        val owner = plays.firstOrNull()?.profileId
        if (owner != null && plays.all { it.profileId == owner }) mapOf(owner to plays)
        else plays.groupBy { it.profileId }
    }
    val hasPlays get() = plays.isNotEmpty()
    fun playsFor(id: String): List<Play> = history[id].orEmpty()

    private class Ranking(val catalogKey: Any?, val version: String?, val best: Best)
    private val rankings by lazy { MutableStateFlow(emptyMap<Profile, Ranking>()) }

    val active get() = profiles.firstOrNull { it.id == activeId }

    fun add(profile: Profile): Library {
        require(profiles.none { it.id == profile.id })
        return copy(profiles = profiles + profile, activeId = profile.id)
    }

    fun edit(profile: Profile): Library {
        val original = profiles.single { it.id == profile.id }
        require(profile.game == original.game)
        val updated = profile.copy(
            sourceId = original.sourceId, createdAt = original.createdAt,
            previewAppearance = profile.previewAppearance ?: original.previewAppearance,
            trophyId = profile.trophyId ?: original.trophyId.takeIf { profile.title == original.title },
        )
        return copy(profiles = profiles.map { if (it.id == profile.id) updated else it })
    }

    fun delete(id: String): Library {
        require(id != activeId && profiles.any { it.id == id })
        return copy(profiles = profiles.filterNot { it.id == id }, plays = plays.filterNot { it.profileId == id })
    }

    fun select(id: String): Library {
        require(profiles.any { it.id == id })
        return copy(activeId = id)
    }

    fun removeChartEntry(play: Play): Library {
        // resolveSongs may have supplied a song ID for an old manual entry.
        val index = plays.indexOf(play).let {
            if (it < 0 && play.songId != null) plays.indexOf(play.copy(songId = null)) else it
        }
        if (index < 0) return this
        return copy(plays = plays.toMutableList().apply { removeAt(index) })
    }

    fun record(play: Play): Library {
        val owner = profiles.single { it.id == play.profileId }
        require(when (owner.game) {
            Game.MAIMAI -> play.result is ResultValue.Mai
            Game.CHUNITHM -> play.result is ResultValue.Chuni
            Game.ONGEKI -> play.result is ResultValue.Ongeki
        })
        return copy(plays = plays + play)
    }

    // Raw score snapshot. Only CHUNITHM uses this ranking for the displayed Rating.
    internal fun best(profile: Profile): Best {
        val ranked = playsFor(profile.id).filter { it.rating > 0 }
            .sortedWith(compareByDescending<Play> { it.rating }.thenByDescending { it.result.pointsValue }).distinctBy { it.chart }
        val old = ranked.filterNot { it.isNew }.take(profile.game.oldSlots)
        val recent = ranked.filter { it.isNew }.take(profile.game.newSlots)
        val sum = (old + recent).sumOf { it.rating }
        return Best(old, recent, if (profile.game == Game.MAIMAI) sum else displayedPlayerRating(sum, 50))
    }

    // A missing catalog is a pending Rating, never an estimate from historical constants.
    fun best(profile: Profile, catalog: InstalledCatalog?, automaticVersion: String?): Best? {
        rankings.value[profile]?.let {
            if (it.catalogKey === catalog?.cacheKey && it.version == automaticVersion) return it.best
        }
        val result = when (profile.game) {
            Game.CHUNITHM -> best(profile)
            Game.ONGEKI -> BestSettings.defaults(profile.game).calculate(
                profile, playsFor(profile.id), catalog, automaticVersion.orEmpty()
            ) ?: return null
            Game.MAIMAI -> if (catalog == null || automaticVersion.isNullOrBlank()) return null
                else maimaiBest(profile, catalog, automaticVersion)
        }
        rankings.update { it + (profile to Ranking(catalog?.cacheKey, automaticVersion, result)) }
        return result
    }

    fun encode() = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(value: String) = Json.decodeFromString(serializer(), value)
    }
}

// Resolve old manual scores for display and Best calculations without rewriting saved history.
fun Library.resolveSongs(tracks: List<CatalogSong>): Library {
    if (tracks.isEmpty() || plays.none { it.profileId == activeId && it.songId == null }) return this
    val game = active?.game ?: return this
    val byTitle = tracks.groupBy { it.title.trim().lowercase() }
    return copy(plays = plays.map { play ->
        if (play.profileId != activeId || play.songId != null) play else {
            val match = byTitle[play.title.trim().lowercase()]?.singleOrNull()
            if (match != null && match.charts.any {
                it.level() == play.difficulty && it.scoreType(game) == play.chartType
            }) play.copy(songId = match.id) else play
        }
    })
}
