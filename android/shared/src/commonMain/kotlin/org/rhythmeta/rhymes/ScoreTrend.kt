package org.rhythmeta.rhymes

/** Samples share a play index. Missing secondary values break the line without shifting later dates. */
class ScoreTrendPoint(
    val play: Play, val value: Double, val secondary: Double?,
    val secondaryPosition: Double?, val segment: Int,
)

object ScoreTrend {
    fun points(history: List<Play>, constant: Double): List<ScoreTrendPoint> {
        val plays = history.asReversed()
        val extra = plays.map { play ->
            when (val result = play.result) {
                is ResultValue.Mai -> play.dxScore?.toDouble()
                is ResultValue.Chuni -> constant.takeIf { it > 0 && play.difficulty != "WE" }
                    ?.let { overPower(it, result.score, play.combo).earned }
                is ResultValue.Ongeki -> result.platinum?.toDouble()
            }
        }
        val values = extra.filterNotNull()
        val low = values.minOrNull() ?: 0.0
        val span = (values.maxOrNull() ?: low) - low
        var segment = 0
        return plays.mapIndexed { index, play ->
            val secondary = extra[index]
            if (secondary == null) segment++
            // Leave space at both edges so coincident extrema remain distinguishable.
            val position = secondary?.let { if (span == 0.0) 0.5 else 0.1 + 0.8 * (it - low) / span }
            ScoreTrendPoint(play, play.result.pointsValue, secondary, position, segment)
        }
    }
}
