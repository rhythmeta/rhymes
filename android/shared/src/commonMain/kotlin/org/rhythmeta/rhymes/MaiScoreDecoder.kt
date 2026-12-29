package org.rhythmeta.rhymes

import kotlinx.serialization.json.*

/**
 * Decodes the `userMusicDetailList` rows shared by the China cabinet and the
 * international SDGA title server. Both expose the same `userMusicList[].userMusicDetailList[]`
 * shape, so only the catalog and the target profile differ.
 */
internal fun decodeMaiScores(
    rows: List<JsonElement>, profile: Profile, catalog: InstalledCatalog, version: String,
): List<Play> {
    val songs = catalog.songs.getValue(profile.server)
    val charts = songs.flatMap { song -> song.charts.map { song to it } }
        .groupBy { (song, chart) -> chart.providerId ?: song.id.toIntOrNull() }
    val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
    return rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        fun int(field: String) = (row[field] as? JsonPrimitive)?.intOrNull
        val id = int("musicId") ?: return@mapNotNull null
        val level = listOf("BAS", "ADV", "EXP", "MAS", "Re:M").getOrNull(int("level") ?: -1)
            ?: return@mapNotNull null
        val type = if (id < 10000) "标准" else "DX"
        val (song, chart) = charts[id]?.singleOrNull { (_, sheet) ->
            sheet.level() == level && sheet.scoreType(Game.MAIMAI) == type
        } ?: return@mapNotNull null
        val value = (row["achievement"] as? JsonPrimitive)?.doubleOrNull
            ?.takeIf { it in 0.0..1010000.0 } ?: return@mapNotNull null
        val dx = int("deluxscoreMax") ?: return@mapNotNull null
        val total = chart.notes?.total ?: 0
        if (dx < 0 || total > 0 && dx > 3 * total) return@mapNotNull null
        val combo = listOf(null, "FC", "FC+", "AP", "AP+").getOrNull(int("comboStatus") ?: 0)
        val sync = listOf(null, "SYNC", "FS+", "FDX", "FDX+", "SYNC").getOrNull(int("syncStatus") ?: 0)
        Play(profile.id, song.title, level, type, chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
            song.version?.let { catalog.versions.badge(profile.game, it) } == version,
            ResultValue.Mai(value / 10000.0, combo == "AP" || combo == "AP+"), now,
            song.id, dx.takeIf { it > 0 }, combo, sync, playCount = int("playCount")?.takeIf { it > 0 },
            chartKey = chart.key(song.id, profile.game), bestOnly = true)
    }
}
