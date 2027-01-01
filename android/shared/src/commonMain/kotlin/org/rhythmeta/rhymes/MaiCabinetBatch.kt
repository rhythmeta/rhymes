package org.rhythmeta.rhymes

/** Retain superseded cabinet scores in history without counting them towards the new best. */
class MaiCabinetBatch internal constructor(
    private val player: Profile, private val fetched: Int, private val scores: List<Play>,
    private val rival: Boolean,
) {
    fun merge(library: Library): Pair<Library, ImportSummary> {
        check(library.profiles.any { it.id == player.id && it.game == Game.MAIMAI && it.server == player.server })
        val current = library.playsFor(player.id).groupBy { it.chart }
        val updates = mutableMapOf<Triple<String, String, String>, Play>()
        for (score in scores) {
            val rows = current[score.chart].orEmpty()
            val previous = rows.chartSummary()
            val combo = if (rival) previous?.combo else score.combo
            val next = score.copy(
                result = (score.result as ResultValue.Mai).copy(circleAp = combo == "AP" || combo == "AP+"),
                cabinet = true,
                playCount = score.playCount ?: previous?.playCount,
                combo = combo, sync = if (rival) previous?.sync else score.sync,
            )
            val latest = if (player.server == Server.CN) previous else
                rows.firstOrNull { it.cabinet && !it.historyOnly } ?: previous
            if (latest == null || latest.bestOnly || !latest.sameScore(next)) {
                updates[score.chart] = next.asHistoryRecord(undated = true)
            }
        }
        val summary = ImportSummary(fetched, updates.size, fetched - scores.size)
        if (updates.isEmpty()) return library to summary
        val kept = library.plays.mapNotNull {
            when {
                it.profileId != player.id || it.chart !in updates -> it
                it.bestOnly -> null
                player.server == Server.CN || it.cabinet -> it.copy(historyOnly = true)
                else -> it
            }
        }
        return library.copy(plays = kept + updates.values) to summary
    }
}
