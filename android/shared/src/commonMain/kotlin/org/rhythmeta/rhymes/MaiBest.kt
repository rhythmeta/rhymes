package org.rhythmeta.rhymes

/**
 * maimaid 的 Best 50 / DX Rating 规则：
 * - B35 + B15 分别取各组最高 Rating 的谱面；
 * - 新曲范围按当前档案版本推导，CiRCLE 之后为当前版本与上一版本；
 * - CN 可选版本时按日服范围计算，并保留 CN 提前同步曲目的特殊归类；
 * - 新曲的 Remaster 在基础谱面属于旧曲时仍归入 B35；
 * - 每谱面 Rating 使用曲库当前定数，并把 AP+ 的 CiRCLE 加成按版本加入；
 * - 同一谱面的历史成绩合并最高达成率与最高 COMBO 状态，再参与计算。
 */
internal fun Library.maimaiBest(
    profile: Profile,
    catalog: InstalledCatalog,
    automaticVersion: String,
    settings: BestSettings = BestSettings.defaults(Game.MAIMAI),
): Best {
    if (catalog.versions.options(Game.MAIMAI).isEmpty()) return Best(emptyList(), emptyList(), 0.0)
    val rules = MaiVersionRules(profile, catalog, automaticVersion)
    val latest = rules.latest
    val afterCircle = rules.afterCircle
    val songs = catalog.songs[profile.server].orEmpty()
    val songsById = songs.associateBy { it.id }
    val chartsByKey = HashMap<String, Pair<CatalogSong, CatalogChart>>()
    val chartsBySong = HashMap<String, List<CatalogChart>>()
    for (song in songs) {
        chartsBySong[song.id] = song.charts
        for (chart in song.charts) {
            chartsByKey[chart.key(song.id, Game.MAIMAI).lowercase()] = song to chart
        }
    }

    data class ChartContext(val song: CatalogSong, val chart: CatalogChart)
    val contexts = LinkedHashMap<String, ChartContext>()
    val groups = HashMap<String, MutableList<Play>>()
    for (play in plays) {
        if (play.historyOnly || play.profileId != profile.id || play.result !is ResultValue.Mai) continue
        val resolved = resolveMaiChart(play, songsById, chartsByKey, chartsBySong) ?: continue
        val (song, chart) = resolved
        val key = chart.key(song.id, Game.MAIMAI)
        if (key !in contexts) contexts[key] = ChartContext(song, chart)
        groups.getOrPut(key) { mutableListOf() } += play
    }

    data class RatedMai(val play: Play, val rating: Int, val achievement: Double, val dxRatio: Double)
    val old = mutableListOf<RatedMai>()
    val recent = mutableListOf<RatedMai>()

    for ((key, rows) in groups) {
        val context = contexts.getValue(key)
        val song = context.song
        val chart = context.chart
        if (song.category.contains("utage", ignoreCase = true) || chart.type.contains("utage", ignoreCase = true)) continue
        val bucketNew = rules.isNew(song, chart) ?: continue
        val level = settings.level(chart, latest)?.takeIf { it in 1.0..20.0 } ?: continue
        val summary = rows.chartSummary() ?: continue
        val achievement = (summary.result as? ResultValue.Mai)?.achievement ?: continue
        val combo = strongestMaiCombo(rows)
        val rating = MaiRating.calculate(level, achievement, combo, afterCircle)
        if (rating <= 0) continue

        val dxScore = summary.dxScore ?: 0
        val maxDx = (chart.notes?.total ?: 0) * 3
        val dxRatio = if (dxScore > 0 && maxDx > 0) dxScore.toDouble() / maxDx else 0.0
        val adjusted = summary.copy(
            title = song.title,
            difficulty = chart.level(),
            chartType = chart.scoreType(Game.MAIMAI),
            constant = level,
            isNew = bucketNew,
            result = ResultValue.Mai(achievement, circleAp = afterCircle && MaiRating.isAp(combo)),
            songId = song.id,
            dxScore = dxScore.takeIf { it > 0 },
            combo = combo ?: summary.combo,
            chartKey = key,
        )
        if (!settings.accepts(adjusted, song.category, maxDx)) continue
        RatedMai(adjusted, rating, achievement, dxRatio).also {
            if (bucketNew) recent += it else old += it
        }
    }

    val order = compareByDescending<RatedMai> { it.rating }
        .thenByDescending { it.achievement }
        .thenByDescending { it.dxRatio }
    val selectedOld = old.sortedWith(order).take(settings.old)
    val selectedRecent = recent.sortedWith(order).take(settings.recent)
    val total = (selectedOld + selectedRecent).sumOf { it.rating }.toDouble()
    return Best(selectedOld.map { it.play }, selectedRecent.map { it.play }, total)
}

internal class MaiVersionRules(profile: Profile, catalog: InstalledCatalog, automaticVersion: String) {
    private val versions = catalog.versions.options(Game.MAIMAI).asReversed()

    private val override = profile.gameVersion
        ?.takeIf { it.isNotBlank() }
        ?.let { catalog.versions.canonical(Game.MAIMAI, it) }
        ?.let { canonical -> versions.firstOrNull { it.equals(canonical, ignoreCase = true) } }
    val latest = override ?: automaticVersion
    private val hasOverride = override != null
    private val server = profile.server.name.lowercase()
    private val categoryServer = if (hasOverride && server == "cn") "jp" else server
    val afterCircle = maiAfterCircle(latest, versions)

    fun isNew(song: CatalogSong, chart: CatalogChart): Boolean? {
        if (!hasOverride && !chart.playable) return null

        val version = chart.version?.takeIf { it.isNotBlank() } ?: song.version
        val isNew = maiCategory(version, latest, categoryServer, true, versions, chart.providerId) ?: return null
        val remasterUsesOldBucket = isNew && isRemasterChart(chart) &&
            song.charts.any { base ->
                !isRemasterChart(base) &&
                    maiCategory(
                        base.version?.takeIf { it.isNotBlank() } ?: song.version,
                        latest,
                        categoryServer,
                        hasOverride || base.playable,
                        versions,
                        base.providerId,
                    ) == false
            }

        return isNew && !remasterUsesOldBucket
    }
}

private fun resolveMaiChart(
    play: Play,
    songsById: Map<String, CatalogSong>,
    chartsByKey: Map<String, Pair<CatalogSong, CatalogChart>>,
    chartsBySong: Map<String, List<CatalogChart>>,
): Pair<CatalogSong, CatalogChart>? {
    play.chartKey?.trim()?.lowercase()?.let { key ->
        chartsByKey[key]?.let { return it }
    }
    val song = play.songId?.let(songsById::get) ?: return null
    val difficulty = play.difficulty.trim().uppercase()
    val type = when (play.chartType.trim().lowercase()) {
        "dx" -> "dx"
        "std", "standard", "标准" -> "std"
        "utage", "宴" -> "utage"
        else -> play.chartType.trim().lowercase()
    }
    val candidates = chartsBySong[song.id].orEmpty().filter { chart ->
        val matchesDifficulty = difficulty.isEmpty() ||
            chart.level().uppercase() == difficulty ||
            chart.difficulty.uppercase() == difficulty
        val chartType = when {
            chart.type.equals("dx", ignoreCase = true) -> "dx"
            chart.type.contains("utage", ignoreCase = true) -> "utage"
            else -> "std"
        }
        matchesDifficulty && (type.isEmpty() || chartType == type)
    }
    return candidates.singleOrNull()?.let { song to it }
}

private fun strongestMaiCombo(plays: List<Play>): String? {
    for (candidate in listOf("AP+", "AP", "FC+", "FC")) {
        if (plays.any { canonicalMaiCombo(it.combo) == candidate }) return candidate
    }
    return null
}

private fun canonicalMaiCombo(value: String?): String? = when (value?.trim()?.lowercase()) {
    "fc" -> "FC"
    "fc+", "fcp" -> "FC+"
    "ap" -> "AP"
    "ap+", "app" -> "AP+"
    else -> null
}

private fun isRemasterChart(chart: CatalogChart): Boolean =
    chart.difficulty.equals("remaster", ignoreCase = true)

private fun maiAfterCircle(latestVersion: String?, versions: List<String>): Boolean {
    val circle = versions.indexOfFirst { it.contains("circle", ignoreCase = true) }
    val latest = versionIndex(latestVersion, versions) ?: return false
    return circle in 0..latest
}

private fun maiCategory(
    songVersion: String?,
    latestVersion: String?,
    server: String,
    activeRegion: Boolean,
    versions: List<String>,
    songId: Int?,
): Boolean? {
    if (!activeRegion) return null
    val songIndex = versionIndex(songVersion, versions)
    val latestIndex = versionIndex(latestVersion, versions)
    if (songIndex == null || latestIndex == null) return false
    val circle = versions.indexOfFirst { it.equals("CiRCLE", ignoreCase = true) }
    val oldest = if (circle in 0..latestIndex) maxOf(0, latestIndex - 1) else latestIndex
    return when (server.lowercase()) {
        "cn" -> if (songIndex > latestIndex) cnSyncedSong(songId) else songIndex >= oldest
        else -> if (songIndex > latestIndex) null else songIndex >= oldest
    }
}

private val cnSyncedSongs = setOf(12_025) // 魔法仕掛けのファンタジア (CN WEC 2026)

private fun cnSyncedSong(songId: Int?): Boolean {
    val id = songId?.takeIf { it > 0 } ?: return false
    if (id in cnSyncedSongs) return true
    return id < 10_000 && (id + 10_000) in cnSyncedSongs
}

private fun versionIndex(version: String?, versions: List<String>): Int? {
    val value = version ?: return null
    versions.indexOfFirst { it.equals(value, ignoreCase = true) }.takeIf { it >= 0 }?.let { return it }
    val normalized = value.lowercase()
    return versions.mapIndexedNotNull { index, candidate ->
        val other = candidate.lowercase()
        if (normalized.contains(other) || other.contains(normalized)) index to other.length else null
    }.maxByOrNull { it.second }?.first
}
