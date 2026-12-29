package org.rhythmeta.rhymes

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlin.time.Clock

internal suspend fun astroDxBatch(
    root: JsonObject, profile: Profile, catalog: InstalledCatalog, version: String, nfkc: (String) -> String,
): ScoreBatch {
    require(profile.game == Game.MAIMAI)
    val parsed = AstroDxScoreParser.parse(root)
    val matcher = AstroDxSheetMatcher(catalog.songs.getValue(profile.server), nfkc)
    val now = Clock.System.now().toEpochMilliseconds()
    val scores = parsed.scores.mapNotNull { score ->
        currentCoroutineContext().ensureActive()
        val (song, chart) = matcher.match(score) ?: return@mapNotNull null
        Play(
            profile.id, song.title, chart.level(), chart.scoreType(profile.game),
            chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
            song.version?.let { catalog.versions.badge(profile.game, it) } == version,
            ResultValue.Mai(score.achievement, score.combo == "AP" || score.combo == "AP+"),
            now, song.id, score.dx.takeIf { it > 0 }, score.combo,
            chartKey = chart.key(song.id, profile.game), bestOnly = true,
        )
    }
    return ScoreBatch(profile, parsed.scores.size + parsed.invalidCount, scores)
}
