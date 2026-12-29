package org.rhythmeta.rhymes.ui.recommendation

import org.rhythmeta.rhymes.ui.components.sharedJacket
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.best.LocalBestPreferences
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.home.ratingBrush
import org.rhythmeta.rhymes.ui.profile.automaticVersion
import org.rhythmeta.rhymes.ui.song.ScoreBadge
import org.rhythmeta.rhymes.ui.song.display
import org.rhythmeta.rhymes.ui.song.rankTint
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun RecommendationPage(
    profile: Profile, catalog: InstalledCatalog?, history: List<Play>, back: () -> Unit,
    staticData: () -> Unit, showSong: (String, String, String) -> Unit,
) {
    val game = profile.game
    val settings = requireNotNull(LocalBestPreferences.current).settings
    val result = key(profile, catalog, history, settings.old, settings.recent) {
        val loaded by produceState<Recommendations?>(null) {
            if (catalog != null) value = withContext(Dispatchers.Default) {
                catalog.recommendations(profile, history, profile.automaticVersion(catalog.versions),
                    settings.old, settings.recent)
            }
        }
        loaded
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val recent = rememberLazyListState()
    val old = rememberLazyListState()
    val entries = if (tab == 0) result?.recent else result?.old
    MochiLazyLargeTitleScaffold(
        appString(R.string.text_rating_targets), navigationIcon = { MochiBackButton(onClick = back) },
        listState = if (tab == 0) recent else old, contentSpacing = 10.dp,
    ) {
        if (catalog == null) {
            item {
                MochiEmptyState(appString(R.string.text_download_the_song_library_first), Modifier.fillMaxWidth().padding(top = 48.dp),
                    action = { MochiButton(onClick = staticData) { Text(appString(R.string.text_game_data)) } })
            }
            return@MochiLazyLargeTitleScaffold
        }
        item("tabs") {
            MochiSegmentedControl(tab, { tab = it },
                persistentListOf(appString(R.string.best50_export_new_title), appString(R.string.best50_export_old_title)), Modifier.fillMaxWidth())
        }
        when {
            entries == null -> item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
            entries.isEmpty() -> item {
                MochiEmptyState(appString(R.string.text_no_rating_gains_available), Modifier.fillMaxWidth().padding(top = 48.dp),
                    message = appString(R.string.text_no_target_ranks_in_this_group_would),
                    icon = { Symbol("trending-up", size = 42) })
            }
            else -> items(entries, key = { it.key }, contentType = { "recommendation" }) { entry ->
                val from = "recommend:${entry.key}"
                RecommendationCard(entry, game, catalog, from) {
                    showSong("catalog:${entry.song.id}", from, entry.chart.scoreType(game))
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    entry: Recommendation, game: Game, catalog: InstalledCatalog, from: String, open: () -> Unit,
) {
    val mai = game == Game.MAIMAI
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val surface = MochiDefaults.groupedContainer()
    val difficulty = entry.chart.level()
    val accent = chartColor(game, difficulty, colors.isDark)
    val row = remember(entry, catalog) {
        val song = entry.song
        SongRow(song.title, song.artist, entry.constant, false, song.imageName?.let { catalog.covers[it] }, song)
    }
    val gain = remember(entry) {
        when {
            mai -> "+${entry.gain.toInt()}"
            entry.gain < 0.01 -> "+%.5f".format(Locale.ROOT, entry.gain).trimEnd('0')
            else -> "+%.2f".format(Locale.ROOT, entry.gain)
        }
    }
    val level = remember(entry) { appString(R.string.text_constant_1_f).format(Locale.ROOT, entry.constant) }
    MochiSurface(Modifier.fillMaxWidth().mochiNavSource(from, 16.dp, surface),
        shape = MochiRoundedRectangle(16.dp), color = surface, onClick = open) {
        Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(4.dp, 52.dp).background(chartBrush(difficulty, accent, false), MochiCapsule))
            Spacer(Modifier.width(10.dp))
            Jacket(row, Modifier.size(56.dp).sharedJacket(from, 10.dp).clip(MochiRoundedRectangle(10.dp)).background(colors.onSurface.copy(alpha = 0.05f)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MochiMarqueeText(row.displayTitle, Modifier.fillMaxWidth().height(21.dp),
                    style = type.body.copy(fontWeight = FontWeight.Bold, lineHeight = 21.sp))
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.current?.display() ?: appString(R.string.text_not_played), Modifier.weight(1f, fill = false),
                        style = type.subhead, color = colors.onSurfaceVariant, maxLines = 1, minFontScale = .7f)
                    entry.current?.rank?.name?.let { ScoreBadge(it, rankTint(it)) }
                }
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (mai) {
                        val dx = entry.chart.scoreType(game) == "DX"
                        val tint = if (dx) {
                            if (colors.isDark) Color(0xFFFFB74D) else Color(0xFFE87500)
                        } else if (colors.isDark) Color(0xFF64B5F6) else Color(0xFF1976D2)
                        ScoreBadge(if (dx) "DX" else "STD", tint)
                    }
                    val rank = entry.target.name
                    ScoreBadge(if (mai) appString(R.string.text_target, rank) else appString(R.string.text_target_detail, rank), rankTint(rank))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val brush = ratingBrush(game, if (mai) entry.targetRating * 50 else entry.targetRating)
                Text(gain, style = type.navTitle.copy(brush = brush, fontSize = 21.sp, fontWeight = FontWeight.Black),
                    maxLines = 1)
                Text(level, style = type.footnote, color = colors.onSurfaceVariant)
            }
        }
    }
}
