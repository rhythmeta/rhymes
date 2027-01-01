package org.rhythmeta.rhymes.ui.best

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.jacketThumbnail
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.poster.BestExportMenu
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.format
import org.rhythmeta.rhymes.ui.home.ratingBrush
import org.rhythmeta.rhymes.ui.home.ratingGlow
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.automaticVersion
import org.rhythmeta.rhymes.ui.profile.versionLabel
import org.rhythmeta.rhymes.ui.song.RainbowFive
import org.rhythmeta.rhymes.ui.song.ScoreBadge
import org.rhythmeta.rhymes.ui.song.display
import org.rhythmeta.rhymes.ui.song.dxStarTint
import org.rhythmeta.rhymes.ui.song.rankTint
import org.rhythmeta.rhymes.ui.song.syncTint
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private data class BestEntry(val position: Int, val play: Play, val row: SongRow, val maxDx: Int, val source: BestPosterEntry)

private fun entries(profile: Profile, catalog: InstalledCatalog?, poster: BestPoster): List<BestEntry> {
    val latest = catalog?.let { profile.versionLabel(it.versions) }
    fun group(entries: List<BestPosterEntry>) = entries.mapIndexed { index, entry ->
        val song = entry.song
        val row = if (song != null && catalog != null && latest != null) song.asRow(profile, catalog, latest)
            else entry.play.asRow()
        BestEntry(index + 1, entry.play, row, entry.maxDxScore, entry)
    }
    return group(poster.recent) + group(poster.old) + group(poster.platinum)
}

@Composable
internal fun BestTablePage(
    profile: Profile, standard: Best?, history: List<Play>, back: () -> Unit,
    showSong: (String, String, String) -> Unit,
) {
    val game = profile.game
    val mai = game == Game.MAIMAI
    val catalog = LocalCatalogs.current[game]
    val preferences = requireNotNull(LocalBestPreferences.current)
    var version by rememberSaveable { mutableStateOf<String?>(null) }
    val settings = preferences.settings.copy(version = version)
    val defaults = BestSettings.defaults(game)
    val custom = settings != defaults
    val best = if (!custom) standard else key(settings, profile, catalog, history) {
        val result by produceState<Best?>(null) {
            value = withContext(Dispatchers.Default) {
                settings.calculate(profile, history, catalog, profile.automaticVersion(catalog?.versions ?: VersionIndex.bundled))
            }
        }
        result
    }
    val poster = remember(profile, catalog, best) { best?.poster(profile, catalog) }
    val all = remember(poster) { poster?.let { entries(profile, catalog, it) }.orEmpty() }
    val recent = all.take(best?.recent?.size ?: 0)
    val old = all.drop(recent.size).take(best?.old?.size ?: 0)
    val platinum = all.drop(recent.size + old.size)
    val ongeki = game == Game.ONGEKI
    val newLabel = (if (mai) "B" else "N") + settings.recent
    val oldLabel = "B${settings.old}"
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val newList = rememberLazyListState()
    val oldList = rememberLazyListState()
    var exportMenuOpen by remember { mutableStateOf(false) }
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet) { exportMenuOpen }
    val toast = rememberMochiToastState()
    val psList = rememberLazyListState()
    val group = when (tab) { 2 -> platinum; 1 -> old; else -> recent }
    val label = when (tab) { 2 -> "P50"; 1 -> oldLabel; else -> newLabel }
    val state = when (tab) { 2 -> psList; 1 -> oldList; else -> newList }
    RhymesLazyPage(
        title = appString(R.string.text_best_scores), listState = state, contentSpacing = 12.dp,
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        actions = {
            MochiBarGroup {
                MochiBarGroupItem({ if (canAct()) sheet.show() }) {
                    MorphSymbol(if (custom) "filter" else "sliders-horizontal", label = appString(R.string.text_best_settings))
                }
                BestExportMenu(profile, catalog, poster, settings, exportMenuOpen,
                    { if (!it || canAct()) exportMenuOpen = it }) { toast.show(it) }
            }
        },
    ) {
        item("groups") {
            val songs = persistentListOf(appString(R.string.best50_export_new_title), appString(R.string.best50_export_old_title))
            val tabs = if (ongeki) songs.add(appString(R.string.best_platinum_score)) else songs
            MochiSegmentedControl(tab, { tab = it }, tabs, Modifier.fillMaxWidth())
        }
        if (best == null) {
            item {
                if ((mai || ongeki) && catalog == null) {
                    val app = LocalContext.current.applicationContext as RhymesApplication
                    val status by app.updates.status(game).collectAsState()
                    if (!status.busy && status.installed == null) {
                        Text(appString(if (ongeki) R.string.text_download_the_song_library_first else R.string.text_download_the_maimai_library_in_game_data))
                        return@item
                    }
                }
                MochiProgressBar(modifier = Modifier.fillMaxWidth())
            }
            return@RhymesLazyPage
        }
        item("summary") {
            if (ongeki && poster != null) OngekiSummary(poster)
            else BestSummary(game, best, recent, old, newLabel, oldLabel, settings)
        }
        if (group.isEmpty()) item {
            val empty = when {
                !mai -> appString(R.string.text_no_eligible_scores_for, label)
                custom -> appString(R.string.text_no_matching_songs)
                else -> appString(R.string.best50_empty)
            }
            Text(empty, Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(),
                MochiRoundedRectangle(16.dp)).padding(16.dp), color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        // 同一排名复用卡片，让文字在新旧曲切换时原位过渡。
        items(group, key = { it.position }) { entry ->
            val from = "best:$label:${entry.position}"
            ScoreListCard(entry.play, entry.row, entry.maxDx, game, from, entry.source) {
                if (canAct()) showSong(entry.row.source, from, entry.play.chartType)
            }
        }
    }
    MochiToastHost(toast)
    MochiSheet(state = sheet, onDismiss = {}) {
        BestSettingsSheet(profile, catalog, settings) {
            version = it.version
            preferences.update(it.copy(version = null))
            sheet.hide()
        }
    }
}

@Composable
private fun OngekiSummary(poster: BestPoster) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val amounts = poster.contributions
    val total = amounts.sum()
    val labels = listOf("B50", "N10", "P50")
    val counts = listOf(poster.old.size, poster.recent.size, poster.platinum.size)
    val tints = if (colors.isDark) listOf(Color(0xFF8BBEFF), Color(0xFFFF90AE), Color(0xFF52D8C7))
        else listOf(Color(0xFF326BC2), Color(0xFFC03865), Color(0xFF087E78))
    Column(Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(),
        MochiRoundedRectangle(MochiListDefaults.SectionCorner)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(appString(R.string.text_player_rating), style = type.subhead, color = colors.onSurfaceVariant)
                Text(Game.ONGEKI.format(poster.rating), style = type.titleLarge.copy(
                    brush = ratingBrush(Game.ONGEKI, poster.rating), shadow = ratingGlow(Game.ONGEKI, poster.rating, 38),
                    fontSize = 38.sp, lineHeight = 44.sp,
                    fontWeight = FontWeight.ExtraBold), maxLines = 1, minFontScale = .7f)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                labels.forEachIndexed { index, label ->
                    Text("$label  ${Game.ONGEKI.format(amounts[index])}", style = type.subhead, color = tints[index])
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(8.dp).clip(MochiCapsule).background(colors.onSurface.copy(alpha = .08f))) {
            amounts.forEachIndexed { index, value ->
                if (value > 0) Spacer(Modifier.fillMaxHeight().weight(value.toFloat()).background(tints[index]))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val percent = if (total > 0) amounts[index] * 100 / total else 0.0
                    Text(appString(R.string.text_rating_share, label, percent), color = tints[index], style = type.footnote, maxLines = 1, minFontScale = .7f)
                    Text("${counts[index]} / ${label.drop(1)}", style = type.footnote, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun BestSummary(
    game: Game, best: Best, recent: List<BestEntry>, old: List<BestEntry>,
    newLabel: String, oldLabel: String, settings: BestSettings,
) {
    val mai = game == Game.MAIMAI
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val newColor = if (colors.isDark) Color(0xFFFF90AE) else Color(0xFFC03865)
    val oldColor = if (colors.isDark) Color(0xFF8BBEFF) else Color(0xFF326BC2)
    val newSum = best.recent.sumOf { it.rating }
    val oldSum = best.old.sumOf { it.rating }
    val total = newSum + oldSum
    val count = recent.size + old.size
    fun portion(sum: Double) = if (total > 0) (sum / total).toFloat() else 0f
    fun value(sum: Double, slots: Int) = game.format(if (mai) sum else sum / slots)
    Column(Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(),
        MochiRoundedRectangle(MochiListDefaults.SectionCorner)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (mai) "DX Rating" else appString(R.string.text_player_rating), style = type.subhead, color = colors.onSurfaceVariant)
                Text(game.format(best.rating), style = type.titleLarge.copy(
                    brush = ratingBrush(game, best.rating), fontSize = 38.sp, lineHeight = 44.sp,
                    fontWeight = FontWeight.ExtraBold), maxLines = 1, minFontScale = 0.7f)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (mai) appString(R.string.text_older, oldSum.toInt()) else "$oldLabel  ${value(oldSum, settings.old)}", color = oldColor, style = type.subhead)
                Text(if (mai) appString(R.string.text_new, newSum.toInt()) else "$newLabel  ${value(newSum, settings.recent)}", color = newColor, style = type.subhead)
                Text((if (mai) appString(R.string.text_average_per_song_1_f) else appString(R.string.text_avg_2_f)).format(Locale.ROOT, total / count.coerceAtLeast(1)),
                    color = colors.onSurfaceVariant, style = type.footnote)
            }
        }
        Row(Modifier.fillMaxWidth().height(8.dp).clip(MochiCapsule).background(colors.onSurface.copy(alpha = .08f))) {
            if (newSum > 0) Spacer(Modifier.fillMaxHeight().weight(portion(newSum)).background(newColor))
            if (oldSum > 0) Spacer(Modifier.fillMaxHeight().weight(portion(oldSum)).background(oldColor))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (mai) appString(R.string.text_new_share, portion(newSum) * 100)
                else appString(R.string.text_rating_share, newLabel, portion(newSum) * 100), color = newColor, style = type.footnote)
            Text(if (mai) appString(R.string.text_older_share, portion(oldSum) * 100)
                else appString(R.string.text_rating_share, oldLabel, portion(oldSum) * 100), color = oldColor, style = type.footnote)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatRow(mai, "", null, colors.onSurfaceVariant)
            StatRow(mai, "B$count", recent + old, colors.onSurface)
            if (mai) StatRow(true, "B${recent.size}", recent, newColor)
            StatRow(mai, "B${old.size}", old, oldColor)
            if (!mai) StatRow(false, "N${recent.size}", recent, newColor)
        }
    }
}

@Composable
private fun StatRow(mai: Boolean, label: String, entries: List<BestEntry>?, tint: Color) {
    val dx = entries?.mapNotNull {
        val score = it.play.dxScore ?: 0
        if (score > 0 && it.maxDx > 0) score.toDouble() / it.maxDx else null
    }?.takeIf { it.isNotEmpty() }?.average()
    val average = when {
        entries == null -> if (mai) appString(R.string.text_avg_rate) else appString(R.string.text_average_score)
        entries.isEmpty() -> "—"
        mai -> "%.4f%%".format(Locale.ROOT, entries.map { (it.play.result as ResultValue.Mai).achievement }.average())
        else -> "%,d".format(Locale.ROOT, entries.map { (it.play.result as ResultValue.Chuni).score }.average().toInt())
    }
    val style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium)
    Row(Modifier.fillMaxWidth().background(tint.copy(alpha = if (entries == null) 0f else .085f),
        MochiRoundedRectangle(9.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(.58f), color = tint, style = style, maxLines = 1)
        @Composable fun RowScope.cell(text: String, width: Float) {
            Text(text, Modifier.weight(width), color = if (entries == null) tint else MochiTheme.colorScheme.onSurface,
                style = style.copy(textAlign = TextAlign.End), maxLines = 1, minFontScale = .7f)
        }
        cell(average, 1.2f)
        if (mai) {
            cell(if (entries == null) appString(R.string.text_dx_achievement) else dx?.let { "%.2f%%".format(Locale.ROOT, it * 100) } ?: "—", 1.05f)
            cell(if (entries == null) appString(R.string.best50_export_filter_dx_stars) else dx?.let { "${dxStars((it * 1000000).toInt(), 1000000)} ★" } ?: "—", .56f)
        }
    }
}

@Composable
internal fun ScoreListCard(play: Play, row: SongRow, maxDx: Int, game: Game, from: String, entry: BestPosterEntry? = null, queryStars: Int? = null, open: () -> Unit) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val surface = MochiDefaults.groupedContainer()
    val accent = chartColor(game, play.difficulty, colors.isDark)
    val ps = entry?.takeIf { it.isPlatinum }
    val points = (play.result as? ResultValue.Ongeki)?.platinum ?: 0
    val rating = entry?.rating ?: play.rating
    MochiSurface(Modifier.fillMaxWidth().mochiNavSource(from, 18.dp, surface),
        shape = MochiRoundedRectangle(18.dp), color = surface, onClick = open) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.width(4.dp).height(52.dp)
                .background(chartBrush(play.difficulty, accent, false), MochiCapsule))
            Jacket(row, Modifier.size(56.dp).jacketThumbnail(from, 13.dp)
                .background(accent.copy(alpha = .12f)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MochiBlurCrossfade(row.displayTitle, Modifier.fillMaxWidth().height(21.dp),
                    contentAlignment = Alignment.CenterStart) { title ->
                    MochiMarqueeText(title, Modifier.fillMaxSize(),
                        style = type.body.copy(fontWeight = FontWeight.SemiBold, lineHeight = 21.sp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MochiBlurText(if (ps != null) "$points / ${ps.platinumMaximum}" else play.result.display(), Modifier.weight(1f, fill = false), style = type.subhead,
                        color = colors.onSurfaceVariant, maxLines = 1, minFontScale = .75f)
                    if (ps == null) ScoreBadge(play.result.rank.name, rankTint(play.result.rank.name))
                    else {
                        val level = OngekiRating.platinumLevel(points, ps.platinumMaximum)
                        if (level == 6) RainbowFive(dxStarTint(5), badge = true)
                        else ScoreBadge("$level★", dxStarTint(level))
                    }
                }
                val stars = queryStars ?: dxStars(play.dxScore ?: 0, maxDx)
                val mai = game == Game.MAIMAI
                val combo = play.combo ?: "AP".takeIf { (play.result as? ResultValue.Mai)?.circleAp == true }
                if (ps != null) {
                    Text("%.2f%%".format(Locale.ROOT, points * 100.0 / ps.platinumMaximum),
                        style = type.footnote, color = colors.onSurfaceVariant)
                } else if (mai || (queryStars != null && stars >= 0) || combo != null || play.sync != null || play.clear != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (mai) when (play.chartType.lowercase()) {
                            "dx" -> ScoreBadge("DX", if (colors.isDark) Color(0xFFFFB74D) else Color(0xFFE87500))
                            "标准", "std", "standard" -> ScoreBadge("STD", if (colors.isDark) Color(0xFF64B5F6) else Color(0xFF1976D2))
                        }
                        if (game == Game.ONGEKI && queryStars != null) {
                            if (stars == 6) RainbowFive(dxStarTint(5), badge = true)
                            else if (stars >= 0) ScoreBadge("$stars★", dxStarTint(stars))
                        } else if (stars > 0) ScoreBadge("$stars ★", dxStarTint(stars))
                        if (!mai) play.clear?.let { ScoreBadge(it, colors.primary) }
                        combo?.let { ScoreBadge(it, if (it.startsWith("FC")) rankTint("A") else rankTint("S")) }
                        play.sync?.let { ScoreBadge(it, syncTint(it)) }
                        if (mai) play.playCount?.let { ScoreBadge("PC: $it", Color(0xFF168998)) }
                    }
                }
            }
            if (play.difficulty == "WE" || play.difficulty == "宴") {
                Column(horizontalAlignment = Alignment.End) {
                    Text("—", style = type.navTitle, color = colors.onSurfaceVariant)
                    Text(if (play.difficulty == "WE") "WORLD'S END" else "宴", style = type.footnote, color = colors.onSurfaceVariant)
                }
            } else Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val colorRating = if (game == Game.MAIMAI) rating * 50 else entry?.colorRating ?: rating
                val brush = ratingBrush(game, colorRating)
                MochiBlurText(game.format(rating), contentAlignment = Alignment.CenterEnd, style = type.navTitle.copy(brush = brush, shadow = ratingGlow(game, colorRating, 23),
                    fontSize = 23.sp, fontWeight = FontWeight.Bold))
                MochiBlurText(appString(R.string.text_constant_1_f).format(Locale.ROOT, play.constant),
                    contentAlignment = Alignment.CenterEnd, style = type.footnote, color = colors.onSurfaceVariant)
            }
        }
    }
}
