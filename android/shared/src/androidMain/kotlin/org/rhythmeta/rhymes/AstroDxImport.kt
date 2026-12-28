package org.rhythmeta.rhymes

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

suspend fun astroDxBatch(bytes: ByteArray, profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch {
    require(profile.game == Game.MAIMAI)
    val parsed = AstroDxScoreParser.parse(AstroDxCacheCodec.decode(bytes))
    val matcher = AstroDxSheetMatcher(catalog.songs.getValue(profile.server))
    val now = System.currentTimeMillis()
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
