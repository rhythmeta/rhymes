package org.rhythmeta.rhymes

/** Coordinates are in logical pixels. Scale once when creating the output canvas. */
object BestPosterGrid {
    const val OUTPUT_WIDTH = 3840
    const val CANVAS_WIDTH = 1460
    const val OUTPUT_SCALE = OUTPUT_WIDTH * 1f / CANVAS_WIDTH
    const val PADDING = 44f
    const val COLUMNS = 5
    const val CARD_SPACING = 12f
    const val CARD_WIDTH = (CANVAS_WIDTH - PADDING * 2 - CARD_SPACING * (COLUMNS - 1)) / COLUMNS
    const val CARD_HEIGHT = 108f
    const val FOOTER_HEIGHT = 100
    const val CREDIT = "made with rhymes"

    fun cardLeft(index: Int) = PADDING + (index % COLUMNS) * (CARD_WIDTH + CARD_SPACING)
    fun cardTop(top: Float, index: Int) = top + 76f + (index / COLUMNS) * (CARD_HEIGHT + CARD_SPACING)
    fun sectionHeight(count: Int) = 76 + ((count + COLUMNS - 1) / COLUMNS) *
        (CARD_HEIGHT.toInt() + CARD_SPACING.toInt()) + 12
}

fun posterDifficulty(value: String) = when (value) {
    "BAS" -> "basic"
    "ADV" -> "advanced"
    "EXP" -> "expert"
    "MAS" -> "master"
    "Re:M" -> "remaster"
    "ULT" -> "ultima"
    "LUN" -> "lunatic"
    else -> value
}

class BestPosterEntry internal constructor(
    val play: Play, val song: CatalogSong?, chart: CatalogChart?, private val cover: CatalogCover?, val isPlatinum: Boolean = false,
) {
    // The local jacket can finish downloading after the table was opened.
    val jacketPath get() = cover?.model?.value?.takeIf { it.startsWith("/") }
    val songId = chart?.providerId ?: 0
    val maxDxScore = (chart?.notes?.total ?: 0) * 3
    val title = play.title
    val difficulty = posterDifficulty(play.difficulty)
    val constant = play.constant
    val platinumMaximum = (chart?.notes?.total ?: 0) * 2
    val platinumScore = (play.result as? ResultValue.Ongeki)?.platinum ?: 0
    val platinumLevel = OngekiRating.platinumLevel(platinumScore, platinumMaximum)
    val platinumPercent = if (platinumMaximum > 0) platinumScore * 100.0 / platinumMaximum else 0.0
    val ribbon = if (isPlatinum) "${platinumLevel.coerceAtMost(5)}★" else play.result.rank.name
    private val platinumMillis = if (isPlatinum) OngekiRating.platinumMillis(play, platinumMaximum) else 0
    val rating = if (isPlatinum) platinumMillis / 1000.0 else play.rating
    // P50 contributes roughly 5% of player Rating. Scale only the badge colour.
    val colorRating = if (isPlatinum) platinumMillis / 50.0 else rating
    val rank = play.result.rank.name
    val dxScore = play.dxScore ?: 0
    val achievement = (play.result as? ResultValue.Mai)?.achievement ?: 0.0
    val score = (play.result as? ResultValue.Chuni)?.score ?: (play.result as? ResultValue.Ongeki)?.score ?: 0
}

class BestPoster(
    val recent: List<BestPosterEntry>, val old: List<BestPosterEntry>, val rating: Double,
    val platinum: List<BestPosterEntry> = emptyList(),
) {
    val platinumAveragePercent get() = if (platinum.isEmpty()) 0.0 else platinum.sumOf { it.platinumPercent } / platinum.size
    val contributions by lazy {
        listOf(old, recent, platinum).map { entries -> entries.sumOf { it.rating } / 50.0 }
    }
}

fun Best.poster(profile: Profile, catalog: InstalledCatalog?): BestPoster {
    val ids = (recent + old + platinum).mapNotNullTo(hashSetOf()) { it.songId }
    val songs = catalog?.songs?.get(profile.server).orEmpty().filter { it.id in ids }.associateBy { it.id }
    fun group(plays: List<Play>, ps: Boolean = false) = plays.map { play ->
        val song = songs[play.songId]
        val chart = song?.charts?.let { charts ->
            play.chartKey?.let { key -> charts.firstOrNull { it.key(song.id, profile.game) == key } }
                ?: charts.firstOrNull { it.level() == play.difficulty && it.scoreType(profile.game) == play.chartType }
        }
        BestPosterEntry(play, song, chart, song?.imageName?.let { catalog?.covers?.get(it) }, ps)
    }
    return BestPoster(group(recent), group(old), rating, group(platinum, true))
}


// Resolve an open-ended filter only for display. The saved selection follows catalog updates.
fun BestSettings.ongekiPosterFilters(ceiling: Double): String = buildList {
    if (filters.difficulties.isNotEmpty()) {
        add(BestSettings.difficultyOptions(Game.ONGEKI).filter { it in filters.difficulties }
            .joinToString(" / ") { posterDifficulty(it).uppercase() })
        if (filters.minLevel > 1 || filters.maxLevel < ceiling)
            add("${filters.minLevel} – ${minOf(filters.maxLevel, ceiling)}")
    }
    if (ranks.isNotEmpty()) add(OngekiRating.ranks.map { it.name }.filter { it in ranks }.joinToString(" / "))
    if (stars.isNotEmpty()) add(stars.sortedDescending().joinToString(" / ") { "$it★" })
    if (combo.isNotEmpty()) add(combo.sorted().joinToString(" / "))
    if (sync.isNotEmpty()) add(sync.sorted().joinToString(" / "))
    if (filters.categories.isNotEmpty()) add(filters.categories.sorted().joinToString(" / "))
}.joinToString("    ·    ")
