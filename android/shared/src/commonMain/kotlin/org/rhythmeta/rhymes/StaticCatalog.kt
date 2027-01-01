package org.rhythmeta.rhymes

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val catalogJson = Json { ignoreUnknownKeys = true }

@Serializable
data class BundleManifest(
    val schemaVersion: Int,
    val product: String? = null,
    val version: String,
    val bundle: String,
    val md5: String? = null,
    val sha256: String? = null,
    val sizes: Sizes? = null,
    val assets: Assets? = null,
) {
    @Serializable class Sizes(val bundleBytes: Long? = null)
    @Serializable class Assets(
        val coverBaseUrl: String? = null,
        val coverFallbackBaseUrl: String? = null,
        val jacketBaseUrl: String? = null,
    )

    val digest get() = sha256 ?: md5
    val bytes get() = sizes?.bundleBytes?.takeIf { it > 0 }

    companion object {
        fun parse(game: Game, text: String): BundleManifest {
            val data = catalogJson.decodeFromString(serializer(), text)
            require(data.schemaVersion == 1 && data.version.isNotBlank())
            when (game) {
                Game.MAIMAI -> require(data.sha256 == null && data.md5.orEmpty().matches(Regex("[a-f0-9]{32}")))
                Game.CHUNITHM, Game.ONGEKI -> require(data.product == game.backupName &&
                    data.sha256.orEmpty().matches(Regex("[a-f0-9]{64}")))
            }
            require(data.bundle == "/bundles/${data.digest}.json")
            return data
        }
    }
}

@Serializable
internal class BundlePayload(
    val version: String? = null,
    val md5: String? = null,
    val schemaVersion: Int? = null,
    val payload: Payload? = null,
    val catalog: RawCatalog? = null,
    val dan: DanCatalog? = null,
    val aliases: Map<String, List<String>>? = null,
) {
    @Serializable class Payload(val resources: Resources)
    @Serializable class Resources(
        @SerialName("collectible_index") val collectibles: Collectibles? = null,
        @SerialName("dan_info") val danInfo: List<DanCategory> = emptyList(),
        @SerialName("data_json") val data: RawCatalog,
        @SerialName("songid_json") val songIds: List<SongId>? = null,
        @SerialName("chart_fit") val fit: FitData? = null,
        @SerialName("df_chart_fit") val legacyFit: FitData? = null,
        @SerialName("cn_dates") val cnDates: Map<String, String> = emptyMap(),
        @SerialName("cn_releases") val cnReleases: List<CnRelease>? = null,
        @SerialName("lxns_aliases") val aliases: AliasList? = null,
    )
    @Serializable class Collectibles(val items: List<Collectible> = emptyList())
    @Serializable class FitData(val charts: Map<String, List<ChartFit>> = emptyMap())
    @Serializable class SongId(val id: Int, val name: String)
    @Serializable class AliasList(val aliases: List<Alias> = emptyList())
    @Serializable class Alias(@SerialName("song_id") val songId: Int, val aliases: List<String> = emptyList())

    fun apply(game: Game, manifest: BundleManifest): InstalledCatalog {
        val raw = when (game) {
            Game.MAIMAI -> {
                // The builder hashes normalized resources, not the whole response body.
                require(version == manifest.version && md5 == manifest.md5)
                requireNotNull(payload).resources.data
            }
            Game.CHUNITHM, Game.ONGEKI -> {
                require(schemaVersion == 1)
                requireNotNull(catalog)
            }
        }
        return raw.build(game, manifest, payload?.resources, aliases.orEmpty(), dan)
    }
}

@Serializable
internal class Release(val version: String, val abbr: String? = null, val releaseDate: String? = null)

@Serializable
internal class OverrideData(
    val releaseDate: String? = null,
    val level: String? = null,
    val version: String? = null,
    val available: Boolean = false,
    val levelValue: Double? = null,
    val internalLevelValue: Double? = null,
    val internalLevel: String? = null,
    val charts: Map<String, ChartOverride>? = null,
)

@Serializable
internal class ChartOverride(val level: String? = null, val available: Boolean = false, val levelValue: Double? = null)

@Serializable
class NoteCounts(
    val tap: Int? = null, val hold: Int? = null, val slide: Int? = null,
    val touch: Int? = null, @SerialName("break") val breakCount: Int? = null,
    val air: Int? = null, val flick: Int? = null, val total: Int? = null, val bell: Int? = null,
    val side: Int? = null, @SerialName("shold") val sideHold: Int? = null,
)

@Serializable
internal class RawSheet(
    val internalId: Int? = null,
    val danLevels: Map<String, String> = emptyMap(),
    val multiverInternalLevelValue: Map<String, Double>? = null,
    val level: String? = null,
    val version: String? = null,
    val noteDesigner: String? = null,
    val noteCounts: NoteCounts? = null,
    val type: String,
    val difficulty: String,
    val regions: Map<String, Boolean> = emptyMap(),
    val internalLevelValue: Double? = null,
    val internalLevel: String? = null,
    val levelValue: Double? = null,
    val regionOverrides: Map<String, OverrideData>? = null,
)

@Serializable
internal class RawSong(
    val songId: String,
    val title: String,
    val artist: String? = null,
    val bpm: Double? = null,
    val isLocked: Boolean? = null,
    val imageName: String? = null,
    val version: String? = null,
    val category: String? = null,
    val releaseDate: String? = null,
    val sheets: List<RawSheet>,
    val segaId: String? = null, val character: String? = null, val chapter: String? = null,
    val enemyType: String? = null, val enemyLevel: Int? = null,
    val regionOverrides: Map<String, OverrideData>? = null,
) {
    fun forServer(game: Game, server: Server, versionOrder: Int?, ids: List<Int>, fit: Map<String, List<ChartFit>>): CatalogSong {
        val key = server.name.lowercase()
        val cn = if (game == Game.CHUNITHM) regionOverrides?.get("cn") else null
        fun playableIn(region: String): Boolean {
            if (game == Game.CHUNITHM && region == "cn") {
                return if (!cn?.charts.isNullOrEmpty()) cn.charts.values.any { it.available }
                    else cn?.available == true
            }
            return sheets.any { it.regions[region] == true }
        }
        // Keep the complete song and sheet list. Availability is an optional song-level filter.
        val charts = sheets.map { sheet ->
            val override = if (server == Server.CN) cn?.charts?.get("${sheet.type}:${sheet.difficulty}") else null
            val region = sheet.regionOverrides?.get(key)
            val level = if (game == Game.ONGEKI) sheet.internalLevelValue else override?.levelValue ?: region?.internalLevelValue ?: region?.levelValue
                ?: sheet.internalLevelValue ?: sheet.levelValue
            val filterLevel = when (game) {
                Game.CHUNITHM -> sheet.levelValue
                Game.MAIMAI -> level
                Game.ONGEKI -> level ?: sheet.levelValue
            }
            val id = sheet.providerId(ids)
            val stat = id?.let { key ->
                fit[key.toString()]?.firstOrNull { it.diff == sheet.level }
                    ?: if (sheet.type.equals("dx", true)) fit[(key - 10000).toString()]?.firstOrNull { it.diff == sheet.level } else null
            }
            // Keep the server's formatted constant (including estimates) for the result card.
            val internalLevel = if (game != Game.MAIMAI) null else {
                val regional = region?.internalLevelValue ?: region?.levelValue
                (region?.internalLevel ?: sheet.internalLevel.takeIf { regional == null })
                    ?.takeIf { it.isNotBlank() } ?: (regional ?: sheet.internalLevelValue)?.toString()
            }
            CatalogChart(sheet.type, sheet.difficulty, level, filterLevel, internalLevel = internalLevel,
                levelLabel = override?.level ?: region?.level ?: sheet.level,
                danLevels = sheet.danLevels, version = region?.version ?: sheet.version, designer = sheet.noteDesigner,
                notes = sheet.noteCounts, providerId = if (game == Game.ONGEKI) segaId?.toIntOrNull() else id, fit = stat, constants = sheet.multiverInternalLevelValue.orEmpty(),
                playable = if (game == Game.CHUNITHM && server == Server.CN)
                    override?.available ?: (cn?.charts.isNullOrEmpty() && cn?.available == true)
                else sheet.regions[key] == true)
        }
        return CatalogSong(title, artist.orEmpty(), imageName, version, charts, versionOrder, releaseDate,
            songId, category.orEmpty(), playableIn(key), Server.entries.any { playableIn(it.name.lowercase()) }, bpm, isLocked ?: false,
            battle = if (game == Game.ONGEKI) BattleInfo(character, chapter, enemyType, enemyLevel) else null,
            cnVersion = cn?.version.takeIf { server == Server.CN },
            cnDate = cn?.releaseDate.takeIf { server == Server.CN })
    }
}

@Serializable
internal class RawCategory(val category: String)

@Serializable
internal class RawCatalog(
    val collectibles: List<Collectible> = emptyList(),
    val danVersions: List<String> = emptyList(), val danArchive: List<ArchivedDanChart> = emptyList(),
    val versions: List<Release>, val songs: List<RawSong>, val categories: List<RawCategory> = emptyList(),
) {
    fun build(
        game: Game, manifest: BundleManifest, resources: BundlePayload.Resources?, aliases: Map<String, List<String>>, dan: DanCatalog? = null,
    ): InstalledCatalog {
        val fit = (resources?.fit ?: resources?.legacyFit)?.charts.orEmpty()
        val ids = resources?.songIds.orEmpty().groupBy({ it.name }, { it.id })
        require(versions.isNotEmpty() && songs.isNotEmpty())
        val order = versions.mapIndexed { index, release -> release.version to index }.toMap()
        val byServer = game.servers.associateWith { server ->
            songs.map { song ->
                val name = song.version
                val position = when (game) {
                    Game.MAIMAI -> name?.let { value ->
                        order[value] ?: order.keys.filter { value.contains(it) || it.contains(value) }
                            .maxByOrNull { it.length }?.let(order::get)
                    } ?: Int.MAX_VALUE
                    // The legacy CHUNITHM catalog groups JP removals with unknown releases.
                    Game.ONGEKI -> order[name]
                    Game.CHUNITHM -> order[name]?.takeIf { song.sheets.any { it.regions["jp"] == true } }
                }
                song.forServer(game, server, position, ids[song.title].orEmpty(), fit)
            }
        }
        require(byServer.values.all { tracks -> tracks.any { it.playable } })
        val index = when (game) {
            Game.MAIMAI -> {
                val grouped = songs.filter { song ->
                    val category = song.category.orEmpty()
                    !category.contains("utage", true) && '宴' !in category &&
                        song.sheets.any { sheet -> Server.entries.any { sheet.regions[it.name.lowercase()] == true } }
                }.groupBy { it.version }
                val releases = versions.mapNotNull { release ->
                    val tracks = grouped[release.version] ?: return@mapNotNull null
                    val dates = tracks.map { song ->
                        if (song.sheets.any { it.regions["intl"] == true }) "" else song.releaseDate.orEmpty()
                    }
                    MaiRelease(release.version, release.abbr.orEmpty(), dates.min(), dates.max())
                }
                require(releases.isNotEmpty())
                VersionIndex(maiReleases = releases, cnRows = resources?.cnReleases.orEmpty(),
                    cnDates = resources?.cnDates.orEmpty())
            }
            Game.ONGEKI -> VersionIndex(ongekiVersions = versions.asReversed().map { it.version })
            Game.CHUNITHM -> {
                val names = versions.asReversed().map { it.version }
                val latest = byServer.mapValues { (_, tracks) ->
                    val playable = tracks.filter { it.playable }.mapNotNull { it.ratingVersion?.lowercase() }.toSet()
                    names.first { it.lowercase() in playable }
                }
                VersionIndex(chuniVersions = names, chuniCurrent = latest)
            }
        }
        val categoryOrder = categories.mapIndexed { i, item -> item.category to i }.toMap()
        val names = songs.map { it.category.orEmpty() }.distinct()
        val filterCategories = when (game) {
            Game.MAIMAI, Game.ONGEKI -> names.sortedWith(compareBy({ categoryOrder[it] ?: Int.MAX_VALUE }, { it }))
            Game.CHUNITHM -> names.filterNot { it.isWorldsEndCategory() }.sorted()
        }
        val filterVersions = when (game) {
            Game.MAIMAI -> byServer.getValue(Server.JP).distinctBy { it.version }
                .sortedWith(compareByDescending<CatalogSong> { it.versionOrder }.thenByDescending { it.version })
                .mapNotNull { it.version }
            Game.CHUNITHM, Game.ONGEKI -> versions.map { it.version }
        }
        val items = when (game) {
            Game.MAIMAI -> resources?.collectibles?.items.orEmpty()
            Game.ONGEKI -> collectibles
            Game.CHUNITHM -> if (collectibles.isEmpty()) emptyList() else {
                val penguin = Collectible("characters", PREVIEW_PENGUIN_ID, "何意味？")
                collectibles.filterNot { it.kind == penguin.kind && it.id == penguin.id } + penguin
            }
        }
        val plates = items.mapNotNull { item ->
            if (item.kind == "plate") item.imageUrl?.let { item.name to it } else null
        }.toMap()
        return InstalledCatalog(manifest, index, byServer, songs.size, songs.sumOf { it.sheets.size },
            covers(game, manifest.assets), filterCategories, filterVersions,
            if (game == Game.MAIMAI) maiAliases(byServer.getValue(Server.JP), resources?.aliases) else aliases, plates,
            if (game == Game.MAIMAI) resources?.danInfo?.maimaiDan(index) else dan, danVersions, danArchive, items)
    }
}

class CatalogChart(
    val type: String, val difficulty: String, val constant: Double?, val filterLevel: Double? = constant,
    val levelLabel: String? = null, val version: String? = null, val designer: String? = null,
    val notes: NoteCounts? = null, val playable: Boolean = true, val providerId: Int? = null,
    val fit: ChartFit? = null, val constants: Map<String, Double> = emptyMap(),
    val danLevels: Map<String, String> = emptyMap(),
    val internalLevel: String? = null,
    internal val originalVersion: String? = version,
)
class BattleInfo(val character: String?, val chapter: String?, val type: String?, val level: Int?)
class CatalogSong(
    val title: String, val artist: String, val imageName: String?, val version: String?,
    val charts: List<CatalogChart>,
    val versionOrder: Int?, val releaseDate: String?,
    val id: String, val category: String, val playable: Boolean, val available: Boolean, val bpm: Double? = null,
    val locked: Boolean = false,
    internal val originalVersion: String? = version,
    internal val cnVersion: String? = null,
    internal val cnDate: String? = null,
    val battle: BattleInfo? = null,
) {
    internal val ratingVersion get() = cnVersion ?: originalVersion
    internal val searchFields by lazy { SongSearchFields(this) }
}
class InstalledCatalog(
    val manifest: BundleManifest,
    val versions: VersionIndex,
    val songs: Map<Server, List<CatalogSong>>,
    val songCount: Int,
    val chartCount: Int,
    val covers: Map<String, CatalogCover>,
    val filterCategories: List<String>, val filterVersions: List<String>,
    val aliases: Map<String, List<String>>,
    val plateImages: Map<String, String> = emptyMap(),
    val dan: DanCatalog? = null, val danVersions: List<String> = emptyList(),
    val danArchive: List<ArchivedDanChart> = emptyList(),
    val collectibles: List<Collectible> = emptyList(),
) {
    private val trophyArt by lazy {
        collectibles.filter { it.kind == "trophy" && it.image != null }.associateBy { it.name.lowercase() }
    }

    fun trophy(name: String) = trophyArt[name.lowercase()]

    fun previewTrophy(profile: Profile): Collectible? {
        if (profile.game != Game.CHUNITHM || profile.title.isBlank()) return null
        // Legacy profiles without an ID can only identify an unambiguous title.
        return collectibles.singleOrNull {
            it.kind == "trophy" && it.name == profile.title && (profile.trophyId == null || it.id == profile.trophyId)
        }
    }

    internal val ongekiSongs = if (manifest.product == Game.ONGEKI.backupName)
        OngekiSongLookup(songs[Server.JP].orEmpty()) else null

    val highestConstant: Double by lazy {
        songs.values.asSequence().flatten().flatMap { it.charts.asSequence() }
            .mapNotNull { it.constant }.filter { it.isFinite() && it > 0.0 }.maxOrNull() ?: 0.0
    }

    // Translate the selection only. Songs themselves keep the actual release of each region.
    fun filterVersion(value: String): String? {
        if (value in filterVersions) return value
        val cn = versions.china
        val row = cn.release(value) ?: cn.release(value.removeSuffix(" PLUS"))
        if (row == null) return null
        return listOf(row.title, cn.key(row)).firstOrNull { it in filterVersions }
    }

    private fun chinaView(localVersions: Boolean, localDates: Boolean): InstalledCatalog {
        val cn = versions.china
        val projected = songs.getValue(Server.CN).map { cn.display(it, localVersions, localDates) }
        val filters = if (localVersions && cn.rows.isNotEmpty()) cn.rows.asReversed().map { it.title } else filterVersions
        return InstalledCatalog(manifest, versions, songs + (Server.CN to projected),
            songCount, chartCount, covers, filterCategories, filters,
            aliases, plateImages, dan, danVersions, danArchive, collectibles)
    }

    private val chinaView by lazy { chinaView(localVersions = true, localDates = true) }
    private val chinaVersionsOnly by lazy { chinaView(localVersions = true, localDates = false) }
    private val chinaDatesOnly by lazy { chinaView(localVersions = false, localDates = true) }

    private val hasCnVersions by lazy {
        versions.china.rows.isNotEmpty()
    }
    private val hasCnDates by lazy {
        versions.china.hasDates || songs[Server.CN].orEmpty().any { it.cnDate != null }
    }

    fun forDisplay(profile: Profile?): InstalledCatalog {
        if (profile?.server != Server.CN) return this
        val localVersions = profile.game == Game.MAIMAI && !profile.showJapaneseVersions && hasCnVersions
        val localDates = !profile.showJapaneseDates && hasCnDates
        return when {
            localVersions && localDates -> chinaView
            localVersions -> chinaVersionsOnly
            localDates -> chinaDatesOnly
            else -> this
        }
    }

    // All regions share song IDs, titles and chart types. Only availability and levels vary.
    // Snapshot caches compare this token without retaining an obsolete catalog.
    internal val cacheKey = Any()
    internal val maiCharts by lazy { songs.mapValues { (_, rows) -> lazy { MaiChartIndex(rows) } } }
    val aliasIndex = CatalogAliasIndex(songs.values.firstOrNull().orEmpty())
}

fun CatalogChart.scoreType(game: Game): String = when {
    game != Game.MAIMAI -> ""
    type.equals("dx", true) -> "DX"
    type.contains("utage", true) -> "宴"
    else -> "标准"
}

fun CatalogChart.level(): String = when {
    type.equals("we", true) -> "WE"
    type.contains("utage", true) -> "宴"
    else -> when (difficulty.lowercase()) {
        "basic" -> "BAS"
        "advanced" -> "ADV"
        "expert" -> "EXP"
        "master" -> "MAS"
        "remaster", "re:master" -> "Re:M"
        "ultima" -> "ULT"
        "lunatic" -> "LUN"
        else -> difficulty
    }
}

private fun RawSheet.providerId(ids: List<Int>): Int? {
    val dx = type.equals("dx", true)
    internalId?.takeIf { it > 0 }?.let { return if (dx && it < 10000) it + 10000 else it }
    return ids.firstOrNull {
        when {
            dx -> it in 10000..99999
            type.equals("utage", true) -> it >= 100000
            else -> it in 1..9999
        }
    }
}

private fun maiAliases(songs: List<CatalogSong>, data: BundlePayload.AliasList?): Map<String, List<String>> {
    if (data == null) return emptyMap()
    val byId = mutableMapOf<Int, String>()
    songs.forEach { song -> song.charts.forEach { chart -> chart.providerId?.let { byId[it] = song.id } } }
    val names = mutableMapOf<String, MutableSet<String>>()
    for (item in data.aliases) {
        val id = item.songId
        val base = id % 100000
        val related = when {
            base < 10000 -> listOf(id, base, base + 10000)
            id < 100000 -> listOf(id, id % 10000)
            else -> listOf(id, base)
        }
        for (key in related) {
            val song = byId[key] ?: continue
            names.getOrPut(song) { linkedSetOf() }.addAll(item.aliases)
        }
    }
    return names.mapValues { it.value.toList() }
}
