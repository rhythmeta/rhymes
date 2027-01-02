package org.rhythmeta.rhymes.ui.recommendation

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.jacketThumbnail
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import org.rhythmeta.rhymes.ui.song.dxStarTint
import kotlinx.collections.immutable.toPersistentList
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
    val ongeki = game == Game.ONGEKI
    val chuni = game == Game.CHUNITHM
    var order by rememberSaveable(profile.id) { mutableStateOf(RecommendationOrder.Balanced) }
    var sorting by remember { mutableStateOf(false) }
    val result = key(profile, catalog, history, settings.old, settings.recent, order) {
        val loaded by produceState<Recommendations?>(null) {
            if (catalog != null) value = withContext(Dispatchers.Default) {
                catalog.recommendations(profile, history, profile.automaticVersion(catalog.versions),
                    settings.old, settings.recent, order)
            }
        }
        loaded
    }
    var tab by rememberSaveable(profile.id) { mutableIntStateOf(0) }
    val recent = rememberLazyListState()
    val old = rememberLazyListState()
    val platinum = rememberLazyListState()
    val entries = when (tab) { 2 -> result?.platinum; 1 -> result?.old; else -> result?.recent }
    val missing = if (tab == 2) result?.missingPlatinum.orEmpty() else emptyList()
    LaunchedEffect(order) {
        if (ongeki || chuni) {
            recent.requestScrollToItem(0)
            old.requestScrollToItem(0)
            platinum.requestScrollToItem(0)
        }
    }
    RhymesLazyPage(
        appString(R.string.text_rating_targets), navigationIcon = { MochiBackButton(onClick = back) },
        listState = when (tab) { 2 -> platinum; 1 -> old; else -> recent }, contentSpacing = 10.dp,
        actions = {
            if (ongeki || chuni) MochiBarGroup {
                val choices = buildList {
                    add(RecommendationOrder.Balanced to R.string.rec_balanced)
                    add(RecommendationOrder.Nearest to R.string.rec_nearest)
                    if (ongeki) add(RecommendationOrder.Gain to R.string.rec_gain)
                    add(RecommendationOrder.Direct to R.string.rec_direct)
                }
                MochiBarGroupDropdownItem(
                    expanded = sorting, onExpandedChange = { sorting = it },
                    items = choices.map { (choice, label) ->
                        MochiItem(appString(label), checked = choice == order)
                    }.toPersistentList(),
                    onItemClick = { order = choices[it].first; sorting = false },
                ) { Symbol("arrow-down-wide-narrow", label = appString(R.string.text_sort)) }
            }
        },
    ) {
        if (catalog == null) {
            item {
                MochiEmptyState(appString(R.string.text_download_the_song_library_first), Modifier.fillMaxWidth().padding(top = 48.dp),
                    action = { MochiButton(onClick = staticData) { Text(appString(R.string.text_game_data)) } })
            }
            return@RhymesLazyPage
        }
        result?.progress?.let { progress ->
            item("progress") { RatingProgress(progress) }
        }
        item("tabs") {
            val tabs = persistentListOf(appString(R.string.best50_export_new_title), appString(R.string.best50_export_old_title))
            MochiSegmentedControl(tab, { tab = it }, if (ongeki) tabs.add(appString(R.string.best_platinum_score)) else tabs,
                Modifier.fillMaxWidth())
        }
        when {
            entries == null -> item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
            entries.isEmpty() && missing.isEmpty() -> item {
                MochiEmptyState(appString(R.string.text_no_rating_gains_available), Modifier.fillMaxWidth().padding(top = 48.dp),
                    message = appString(when {
                        game == Game.MAIMAI -> R.string.text_no_target_ranks_in_this_group_would
                        order == RecommendationOrder.Direct -> R.string.rec_no_direct
                        else -> R.string.rec_no_gain
                    }),
                    icon = { Symbol("trending-up", size = 42) })
            }
            else -> {
                recommendationRows(entries, game, catalog, showSong)
                if (missing.isNotEmpty()) {
                    item("missing") {
                        Text(appString(R.string.rec_missing_ps), Modifier.padding(top = 8.dp),
                            style = MochiTheme.textStyles.subhead, color = MochiTheme.colorScheme.onSurfaceVariant)
                    }
                    recommendationRows(missing, game, catalog, showSong)
                }
            }
        }
    }
}

@Composable
private fun RatingProgress(progress: RecommendationProgress) {
    val ongeki = progress.game == Game.ONGEKI
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    MochiSurface(Modifier.fillMaxWidth(), shape = MochiRoundedRectangle(16.dp), color = MochiDefaults.groupedContainer()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressRating(progress.game, progress.current, Modifier.weight(1f, fill = false))
                    Text("→", style = type.navTitle, color = colors.onSurfaceVariant)
                    ProgressRating(progress.game, progress.next, Modifier.weight(1f, fill = false))
                }
                Text("${progress.percent}%", style = type.subhead, color = colors.onSurfaceVariant)
            }
            MochiProgressBar(progress.fraction, Modifier.fillMaxWidth(), height = 7.dp)
            Text(appString(R.string.rec_remaining, (if (ongeki) "%.3f" else "%.4f").format(Locale.ROOT, progress.needed)),
                style = type.footnote, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProgressRating(game: Game, rating: Double, modifier: Modifier) {
    Text((if (game == Game.ONGEKI) "%.5f" else "%.4f").format(Locale.ROOT, rating), modifier, maxLines = 1, minFontScale = .7f,
        style = MochiTheme.textStyles.navTitle.copy(brush = ratingBrush(game, rating),
            fontSize = 21.sp, fontWeight = FontWeight.Black))
}

private fun LazyListScope.recommendationRows(
    entries: List<Recommendation>, game: Game, catalog: InstalledCatalog, showSong: (String, String, String) -> Unit,
) {
    items(entries, key = { it.key }, contentType = { "recommendation" }) { entry ->
        val from = "recommend:${entry.key}"
        RecommendationCard(entry, game, catalog, from) {
            showSong("catalog:${entry.song.id}", from, entry.chart.scoreType(game))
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
    val goal = entry.goal
    val gain = remember(entry) {
        when {
            mai -> "+${entry.gain.toInt()}"
            goal != null -> java.text.DecimalFormat("+0.000##", java.text.DecimalFormatSymbols(Locale.ROOT)).format(entry.gain)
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
            Jacket(row, Modifier.size(56.dp).jacketThumbnail(from, 10.dp).background(colors.onSurface.copy(alpha = 0.05f)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MochiMarqueeText(row.displayTitle, Modifier.fillMaxWidth().height(21.dp),
                    style = type.body.copy(fontWeight = FontWeight.Bold, lineHeight = 21.sp))
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val current = if (goal?.platinum == true)
                        goal.currentPercent?.let { "%.2f%%".format(Locale.ROOT, it) } ?: appString(R.string.rec_no_record)
                    else entry.current?.display() ?: appString(R.string.text_not_played)
                    Text(current, Modifier.weight(1f, fill = false),
                        style = type.subhead, color = colors.onSurfaceVariant, maxLines = 1, minFontScale = .7f)
                    if (goal?.platinum == true) {
                        if (goal.currentStars >= 0) ScoreBadge("${goal.currentStars}★", dxStarTint(goal.currentStars))
                    } else {
                        entry.current?.rank?.name?.let { ScoreBadge(it, rankTint(it)) }
                        goal?.combo?.let { ScoreBadge(it, rankTint(if (it == "FC") "A" else "S")) }
                        if (goal?.fullBell == true) ScoreBadge("FB", rankTint("AA"))
                    }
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
                    val target = entry.targetName.toIntOrNull()?.let { "%,d".format(Locale.ROOT, it) } ?: entry.targetName
                    val tint = if (goal?.platinum == true) dxStarTint(goal.targetStars) else rankTint(entry.colorRank)
                    ScoreBadge(appString(if (mai) R.string.text_target else R.string.text_target_detail, target), tint)
                    (entry.chuniTarget?.gap ?: goal?.gap)?.let { ScoreBadge("+%,d".format(Locale.ROOT, it), colors.onSurfaceVariant) }
                    if (goal?.platinum == true && goal.gap == null)
                        goal.targetScore?.let { ScoreBadge(it.toString(), colors.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val brush = ratingBrush(game, if (mai) entry.targetRating * 50 else entry.colorRating)
                Text(gain, style = type.navTitle.copy(brush = brush, fontSize = 21.sp, fontWeight = FontWeight.Black),
                    maxLines = 1)
                Text(level, style = type.footnote, color = colors.onSurfaceVariant)
                if (entry.direct) {
                    Spacer(Modifier.height(3.dp))
                    ScoreBadge(appString(R.string.rec_direct), colors.primary)
                }
            }
        }
    }
}
