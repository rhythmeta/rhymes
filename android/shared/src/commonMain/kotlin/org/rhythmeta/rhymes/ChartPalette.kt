package org.rhythmeta.rhymes

/** ARGB colors and gradient stops shared by the native catalog views. */
object ChartPalette {
    private val levels = listOf("BAS", "ADV", "EXP", "MAS", "Re:M", "ULT", "WE", "LUN")
    private val maiLight = listOf(0xFF36BF63, 0xFFFCA13B, 0xFFF7536A, 0xFFA34EE4, 0xFFE3BDFC)
    private val maiDark = listOf(0xFF2A974E, 0xFFC8802D, 0xFFC54153, 0xFF813DB4, 0xFFBF8CFC)
    private val chuni = listOf(0xFF65B94A, 0xFFE6BD31, 0xFFE34A47, 0xFF9A50C9, 0xFF5D5D66, 0xFFE32655, 0xFF4AA8C2)

    val worldsEnd = listOf(0, 1, 2, 3, 4, 6).map { chuni[it] }
    val ultimaPeriod = 64f
    val ultimaStops = listOf(0f, 0.2f, 0.43f, 0.55f, 0.64f, 0.83f, 1f)
    private const val black = 0xFF09090C
    private val red = chuni[levels.indexOf("ULT")]
    val ultimaColors = listOf(black, black, red, red, black, black, red)

    // One representative color per note type for both the bar and its legend.
    val ongekiNoteColors = mapOf(
        "TAP" to 0xFFED191F, "HOLD" to 0xFF008AFF,
        "SIDE" to 0xFF6514FB, "SIDE HOLD" to 0xFFE000E7,
        "FLICK" to 0xFFFF7916, "BELL" to 0xFFFFD600,
        "TOTAL" to 0xFF9180ED,
    )

    val filterColors = mapOf(
        "basic" to 0xFF238449, "advanced" to 0xFFAF6400,
        "expert" to 0xFFCB3552, "master" to 0xFF813FC1,
        "remaster" to 0xFF9B55B3, "dx" to 0xFFC05900,
        "lunatic" to 0xFF596579, "std" to 0xFF236FC0, "utage" to 0xFFBC357F,
    )

    fun color(game: Game, level: String, dark: Boolean): Long {
        if (level == "LUN") return if (dark) 0xFFCBD5E1 else 0xFF475569
        val palette = if (game == Game.CHUNITHM) chuni else if (dark) maiDark else maiLight
        return palette.getOrNull(levels.indexOf(level)) ?: if (dark) 0xFFBB38B9 else 0xFFEC48E9
    }

    /** First chart determines the row accent. Show each difficulty only once. */
    fun progressCharts(game: Game, song: CatalogSong): List<CatalogChart> {
        val charts = song.charts
        val standard = charts.filter { it.type.lowercase() in listOf("std", "standard") }
        val preferred = when (game) {
            Game.MAIMAI -> charts.filter { it.type.equals("dx", true) }.ifEmpty { standard }
            Game.ONGEKI -> charts
            Game.CHUNITHM -> standard + charts.filter { it.type.equals("we", true) }
        }
        return preferred.ifEmpty { charts }.distinctBy { it.level() }.sortedByDescending { levels.indexOf(it.level()) }
    }
}
