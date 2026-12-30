package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

// LXNS release ids correspond to the chronological DXData release index.
// Keep the original release keys for manual profiles and historical constants.
@Serializable
internal class CnRelease(
    val id: Int, val title: String, val charts: List<Int>, val exceptions: List<String> = emptyList(),
)

internal class CnReleases(
    val rows: List<CnRelease>, releases: List<MaiRelease>, private val dates: Map<String, String>,
) {
    val hasDates get() = dates.isNotEmpty()
    private val names = releases.map { it.name }
    private val byChart = buildMap { for (row in rows) for (id in row.charts) put(id, row) }
    private val exceptions = buildMap { for (row in rows) for (key in row.exceptions) put(key, row) }
    fun key(row: CnRelease) = names.getOrNull(row.id) ?: row.title
    fun release(key: String?) = rows.firstOrNull { key(it) == key || it.title == key }

    fun chart(chart: CatalogChart): CnRelease? {
        val id = chart.providerId ?: return null
        if (exceptions.isNotEmpty()) {
            val difficulty = when (chart.level()) {
                "BAS" -> 0
                "ADV" -> 1
                "EXP" -> 2
                "MAS" -> 3
                "Re:M" -> 4
                else -> -1
            }
            exceptions["$id:$difficulty"]?.let { return it }
        }
        return byChart[id]
    }

    fun display(song: CatalogSong, localVersions: Boolean, localDates: Boolean): CatalogSong {
        val charts = if (!localVersions || rows.isEmpty()) song.charts else song.charts.map { chart ->
            CatalogChart(chart.type, chart.difficulty, chart.constant, chart.filterLevel, chart.levelLabel,
                chart(chart)?.title, chart.designer, chart.notes, chart.playable, chart.providerId,
                chart.fit, chart.constants, chart.danLevels, chart.internalLevel, chart.originalVersion)
        }
        val primary = charts.filterNot { it.level() == "Re:M" }.ifEmpty { charts }
        val first = primary.mapNotNull { chart(it) }.minByOrNull { it.id }
        val version = if (localVersions) song.cnVersion ?: first?.title else song.originalVersion
        // A song's debut is distinct from the release of an added DX or Re:MASTER chart.
        val date = if (localDates) {
            song.cnDate ?: charts.mapNotNull { it.providerId?.let { id -> dates[id.toString()] } }.minOrNull()
        } else song.releaseDate
        // CN dates span multiple JP releases, so sort dated songs by their actual debut.
        val order = if (localDates) date?.let { 0 } else song.versionOrder
        return CatalogSong(song.title, song.artist, song.imageName, version, charts, order,
            date, song.id, song.category, song.playable, song.available, song.bpm, song.locked, song.originalVersion,
            song.cnVersion, song.cnDate)
    }
}
