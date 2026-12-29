package org.rhythmeta.rhymes

/** Cabinet scores replace the previous snapshot. Dated local plays remain independent. */
class MaiCabinetBatch internal constructor(
    private val player: Profile, private val fetched: Int, private val scores: List<Play>,
    private val rival: Boolean,
) {
    fun merge(library: Library): Pair<Library, ImportSummary> {
        check(library.profiles.any { it.id == player.id && it.game == Game.MAIMAI && it.server == player.server })
        val current = library.plays.filter { it.profileId == player.id }.groupBy { it.chart }
        val updates = mutableMapOf<Triple<String, String, String>, Play>()
        for (score in scores) {
            val previous = current[score.chart]?.chartSummary()
            val combo = if (rival) previous?.combo else score.combo
            val next = score.copy(
                result = (score.result as ResultValue.Mai).copy(circleAp = combo == "AP" || combo == "AP+"),
                playedAt = previous?.playedAt ?: score.playedAt,
                playCount = score.playCount ?: previous?.playCount,
                combo = combo, sync = if (rival) previous?.sync else score.sync,
            )
            if (previous?.copy(recordId = null, bestOnly = true) != next) updates[score.chart] = next
        }
        val summary = ImportSummary(fetched, updates.size, fetched - scores.size)
        if (updates.isEmpty()) return library to summary
        val kept = library.plays.mapNotNull {
            when {
                it.profileId != player.id || it.chart !in updates -> it
                it.bestOnly -> null
                player.server == Server.CN -> it.copy(historyOnly = true)
                else -> it
            }
        }
        return library.copy(plays = kept + updates.values) to summary
    }
}
