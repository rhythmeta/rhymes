package org.rhythmeta.rhymes

// Integer units preserve half-hundredths through chart, song, and catalog aggregation.
private const val UnitsPerPoint = 200
private val regularTypes = setOf("std", "standard")
private val regularDifficulties = listOf("basic", "advanced", "expert", "master", "ultima")

class OverPowerPoints internal constructor(internal val earnedUnits: Long, internal val maximumUnits: Long) {
    val earned: Double get() = earnedUnits.toDouble() / UnitsPerPoint
    val maximum: Double get() = maximumUnits.toDouble() / UnitsPerPoint
    val remaining: Double get() = (maximumUnits - earnedUnits).toDouble() / UnitsPerPoint
    val percent: Double get() = if (maximumUnits == 0L) 0.0 else (earnedUnits * 10_000 / maximumUnits) / 100.0

    val tier: OverPowerTier get() = OverPowerTier.entries.last { percent >= it.percent }
    val nextTier: OverPowerTier? get() = OverPowerTier.entries.getOrNull(tier.ordinal + 1)
    val nextPercent: Int get() = nextTier?.percent ?: 100
    val pointsToNext: Double get() = ((maximumUnits * nextPercent + 99) / 100 - earnedUnits).toDouble() / UnitsPerPoint
}

enum class OverPowerTier(val percent: Int) { White(0), Silver(70), Gold(80), Platinum(90), Rainbow(95) }

data class OverPowerChart(
    val sheetKey: String,
    val songId: String,
    val title: String,
    val song: CatalogSong,
    val difficulty: String,
    val level: String,
    val constant: Double,
    val best: Play?,
    val points: OverPowerPoints,
) {
    val recorded: Boolean get() = best != null
}

class OverPowerSong internal constructor(val charts: List<OverPowerChart>, val version: String?) {
    val songId = charts.first().songId
    val title = charts.first().title
    val contribution = charts.filter { it.recorded }.maxByOrNull { it.points.earnedUnits }
    val displayChart = contribution ?: charts.maxWith(overPowerDifficultyOrder)
    val points = OverPowerPoints(contribution?.points?.earnedUnits ?: 0L, charts.maxOf { it.points.maximumUnits })
}

private fun Iterable<OverPowerPoints>.total() = OverPowerPoints(sumOf { it.earnedUnits }, sumOf { it.maximumUnits })

class OverPowerLevel internal constructor(val level: String, val charts: List<OverPowerChart>) {
    val points = charts.map { it.points }.total()
    val recordedCount = charts.count { it.recorded }
}

class OverPowerScope internal constructor(val songs: List<OverPowerSong>) {
    val points = songs.map { it.points }.total()
    val recordedCount = songs.count { it.contribution != null }
    val levels = songs.flatMap { it.charts }.groupBy { it.level }.map { (level, charts) ->
        OverPowerLevel(level, charts.sortedWith(compareBy({ it.title }, { it.sheetKey })))
    }.sortedByDescending { overPowerLevelOrder(it.level) }
}

class OverPowerReport(val all: OverPowerScope, val hot: OverPowerScope)

fun InstalledCatalog.overPowerReport(profile: Profile, history: List<Play>, latest: String): OverPowerReport {
    val records = history.filter { it.profileId == profile.id && it.result is ResultValue.Chuni }
    val keyed = records.filter { it.chartKey != null }.groupBy { it.chartKey!!.lowercase() }
    val legacy = records.filter { it.chartKey == null }.groupBy { it.chart }
    val tracks = songs[profile.server].orEmpty()
    val entries = tracks.mapNotNull { song ->
        val charts = song.charts.mapNotNull chart@{ sheet ->
            if (!sheet.playable || sheet.type.lowercase() !in regularTypes ||
                sheet.difficulty.lowercase() !in regularDifficulties) return@chart null
            val constant = sheet.constant?.takeIf { it.isFinite() && it > 0 } ?: return@chart null
            val key = sheet.key(song.id, Game.CHUNITHM)
            val older = legacy[Triple("id:${song.id}", sheet.level(), "")].orEmpty()
            val best = (keyed[key.lowercase()].orEmpty() + older).chartSummary()
            val score = (best?.result as? ResultValue.Chuni)?.score ?: 0
            OverPowerChart(key, song.id, song.title, song, sheet.difficulty,
                sheet.levelLabel?.ifBlank { "?" } ?: "?", constant, best,
                overPowerPoints(constant, score, best?.combo))
        }.distinctBy { it.sheetKey }
        if (charts.isEmpty()) null else OverPowerSong(charts, song.ratingVersion)
    }
    return OverPowerReport(OverPowerScope(entries),
        OverPowerScope(entries.filter { latest.equals(it.version, true) }))
}


private val StringCaseInsensitive = Comparator<String> { a, b -> a.compareTo(b, ignoreCase = true) }

internal val overPowerDifficultyOrder: Comparator<OverPowerChart> =
    compareBy(OverPowerChart::constant).thenBy { regularDifficulties.indexOf(it.difficulty.lowercase()) }

enum class OverPowerSort { Remaining, Difficulty, Rate, Name, Level }

data class OverPowerOrder(val field: OverPowerSort, val ascending: Boolean) {
    fun songs(scope: OverPowerScope, recorded: Boolean): List<OverPowerSong> =
        scope.songs.filter { (it.contribution != null) == recorded }.sortedWith(
            comparator(OverPowerSong::points, compareBy(StringCaseInsensitive, OverPowerSong::title),
                compareBy(overPowerDifficultyOrder, OverPowerSong::displayChart))
                .thenBy { it.songId }
        )

    fun charts(level: OverPowerLevel): List<OverPowerChart> = level.charts.sortedWith(
        comparator(OverPowerChart::points, compareBy(StringCaseInsensitive, OverPowerChart::title), overPowerDifficultyOrder)
            .thenBy { it.sheetKey }
    )

    fun levels(scope: OverPowerScope): List<OverPowerLevel> = scope.levels.sortedWith(
        comparator(OverPowerLevel::points, compareBy { overPowerLevelOrder(it.level) }).thenBy { it.level }
    )

    private fun <T> comparator(
        points: (T) -> OverPowerPoints,
        natural: Comparator<T>,
        difficulty: Comparator<T> = natural,
    ): Comparator<T> {
        val primary: Comparator<T> = when (field) {
            OverPowerSort.Remaining -> compareBy { points(it).remaining }
            OverPowerSort.Difficulty -> difficulty
            OverPowerSort.Rate -> compareBy { points(it).percent }
            OverPowerSort.Name, OverPowerSort.Level -> natural
        }
        return (if (ascending) primary else primary.reversed()).then(natural)
    }
}

internal fun overPowerLevelOrder(level: String): Double = level.replace("+", ".5").toDoubleOrNull() ?: 0.0
