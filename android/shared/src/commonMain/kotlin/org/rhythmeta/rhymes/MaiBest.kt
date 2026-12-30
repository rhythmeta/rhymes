package org.rhythmeta.rhymes

/**
 * maimaid 的 Best 50 / DX Rating 规则：
 * - B35 + B15 分别取各组最高 Rating 的谱面；
 * - 新曲范围按当前档案版本推导，CiRCLE 之后为当前版本与上一版本；
 * - 国服按落雪收录版本计算，与档案的歌曲版本显示偏好无关；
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
    val index = catalog.maiCharts[profile.server]?.value ?: return Best(emptyList(), emptyList(), 0.0)

    data class ChartContext(val song: CatalogSong, val chart: CatalogChart)
    val contexts = LinkedHashMap<String, ChartContext>()
    val groups = HashMap<String, MutableList<Play>>()
    for (play in playsFor(profile.id)) {
        if (play.historyOnly || play.result !is ResultValue.Mai) continue
        val resolved = index.resolve(play) ?: continue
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
    private val china = catalog.versions.china.takeIf { profile.server == Server.CN }
    val afterCircle = maiAfterCircle(latest, versions)

    private val latestPosition = versionIndex(latest, versions)

    private fun category(song: CatalogSong, chart: CatalogChart): Boolean? {
        if (!hasOverride && !chart.playable) return null
        val latestIndex = latestPosition ?: return null
        if (china != null) {
            val release = china.chart(chart) ?: return null
            if (release.id > latestIndex) return null
            val current = china.rows.indexOfLast { it.id <= latestIndex }
            return china.rows.indexOf(release) >= current - if (afterCircle) 1 else 0
        }
        val version = chart.originalVersion?.takeIf { it.isNotBlank() } ?: song.originalVersion
        val position = versionIndex(version, versions) ?: return false
        if (position > latestIndex) return null
        return position >= latestIndex - if (afterCircle) 1 else 0
    }

    fun isNew(song: CatalogSong, chart: CatalogChart): Boolean? {
        val recent = category(song, chart) ?: return null
        return recent && !(isRemasterChart(chart) && song.charts.any { base ->
            !isRemasterChart(base) && category(song, base) == false
        })
    }
}

internal class MaiChartIndex(private val songs: List<CatalogSong>) {
    private val songsById by lazy { songs.associateBy { it.id } }
    private val chartsByKey by lazy {
        buildMap {
            for (song in songs) for (chart in song.charts) {
                put(chart.key(song.id, Game.MAIMAI).lowercase(), song to chart)
            }
        }
    }

    fun resolve(play: Play): Pair<CatalogSong, CatalogChart>? {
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
        val chart = song.charts.singleOrNull { chart ->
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
        return chart?.let { song to it }
    }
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

private fun versionIndex(version: String?, versions: List<String>): Int? {
    val value = version?.takeIf { it.isNotBlank() } ?: return null
    versions.indexOfFirst { it.equals(value, ignoreCase = true) }.takeIf { it >= 0 }?.let { return it }
    val normalized = value.lowercase()
    return versions.mapIndexedNotNull { index, candidate ->
        val other = candidate.lowercase()
        if (normalized.contains(other) || other.contains(normalized)) index to other.length else null
    }.maxByOrNull { it.second }?.first
}

// Persist the same CN bucket when recording a score from either version view.
fun InstalledCatalog.isNewScore(profile: Profile, song: CatalogSong, chart: CatalogChart, label: String): Boolean {
    if (profile.game == Game.MAIMAI && profile.server == Server.CN && versions.china.rows.isNotEmpty()) {
        val cn = versions.china
        val current = cn.release(label)?.let(cn::key) ?: cn.key(cn.rows.last())
        return MaiVersionRules(profile, this, current).isNew(song, chart) == true
    }
    return song.ratingVersion?.let { versions.badge(profile.game, it) } == label
}
