package org.rhythmeta.rhymes.ui.constanttable

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.sharedJacket
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.poster.exportConstants
import org.rhythmeta.rhymes.ui.catalog.CatalogFilterSheet
import org.rhythmeta.rhymes.ui.catalog.LevelSliders
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.chartHorizontalBrush
import org.rhythmeta.rhymes.ui.components.JacketImage
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.song.rankTint
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private enum class ExportAction { SAVE, SHARE }

@Composable
internal fun ConstantTablePage(
    profile: Profile, catalog: InstalledCatalog?, history: List<Play>, favorites: Set<String>,
    back: () -> Unit, staticData: () -> Unit, showSong: (String, String, String) -> Unit,
) {
    val game = profile.game
    val mai = game == Game.MAIMAI
    val context = LocalContext.current
    val store = remember(game) { context.getSharedPreferences("constants_$game", Context.MODE_PRIVATE) }
    val ongeki = game == Game.ONGEKI
    val upper = ConstantTable.maximum(game, catalog)
    val defaults = CatalogFilters(minLevel = upper - 1, maxLevel = upper)
    var filter by remember(store, upper) {
        // The old table saved playableOnly=false even when the user never touched its filters.
        val saved = store.getString("filterV2", null)?.let { CatalogFilters.restore(game, it) }
            ?: store.getString("filter", null)?.let { CatalogFilters.restore(game, it).copy(playableOnly = true, hideDeleted = false) }
        mutableStateOf(saved?.copy(minLevel = saved.minLevel.coerceAtMost(upper), maxLevel = saved.maxLevel.coerceAtMost(upper)) ?: defaults)
    }
    LaunchedEffect(catalog) { if (mai) filter = filter.forCatalog(catalog) }
    var scores by remember(store) { mutableStateOf(store.getBoolean("scores", false)) }
    var special by remember(store) { mutableStateOf(!ongeki && store.getBoolean("special", false)) }
    val table by produceState<ConstantTable?>(null, profile, catalog, history) {
        value = withContext(Dispatchers.Default) { catalog?.let { ConstantTable(it, profile, history) } }
    }
    val criteria = filter.copy(minLevel = defaults.minLevel, maxLevel = upper)
    val selection by key(table, criteria, favorites, special, scores) {
        val source = table
        val includeSpecial = special
        val includeScores = scores
        produceState<ConstantSelection?>(null) {
            value = withContext(Dispatchers.Default) {
                source?.select(criteria, favorites, includeSpecial, includeScores)
            }
        }
    }
    val current = selection?.constrain(filter) ?: filter
    LaunchedEffect(selection) { if (selection != null) filter = current }
    DisposableEffect(store, upper, catalog != null) {
        onDispose {
            if (catalog != null) store.edit().remove("filter").putString("filterV2", filter.encode()).putBoolean("scores", scores)
                .putBoolean("special", special).apply()
        }
    }
    val sections = remember(selection, current) { selection?.sections(current).orEmpty() }
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet)
    val toast = rememberMochiToastState()
    val colors = MochiTheme.colorScheme
    val filtered = criteria != defaults
    val we = !mai && special
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf<ExportAction?>(null) }
    fun export(action: ExportAction) {
        if (catalog == null || exporting != null || sections.isEmpty()) return
        exporting = action
        val save = action == ExportAction.SAVE
        val includeScores = scores
        val specialCharts = special
        scope.launch {
            try {
                exportConstants(context, profile, catalog, sections, current, specialCharts, includeScores, colors.isDark, save)
                if (save) toast.show(appString(R.string.text_image_saved_to_album))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                toast.show(if (save) appString(R.string.text_could_not_save_image) else appString(R.string.text_could_not_share_image))
            } catch (_: OutOfMemoryError) {
                toast.show(appString(R.string.text_low_memory_narrow_the_constant_range))
            } finally {
                exporting = null
            }
        }
    }
    RhymesLazyPage(appString(R.string.text_chart_constants), contentSpacing = 0.dp,
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        actions = {
            if (catalog != null) MochiBarIconButton({ if (canAct()) sheet.show() }) {
                Symbol("list-filter", if (filtered) colors.primary else colors.onSurface, label = appString(R.string.text_filter))
            }
        },
    ) {
        if (catalog == null) item {
            MochiEmptyState(appString(R.string.text_download_the_song_library_first), Modifier.fillMaxWidth().padding(top = 48.dp),
                action = { MochiButton(onClick = { if (canAct()) staticData() }) { Text(appString(R.string.text_game_data)) } })
        } else {
            item("settings") {
                MochiListSection(Modifier.padding(top = 16.dp, bottom = 20.dp), header = appString(R.string.text_level_range)) {
                    LevelSliders(current, upper, enabled = !special && selection != null,
                        change = { filter = selection?.constrain(it, current) ?: current }, settingsLayout = true)
                }
            }
            item("options") {
                val count = sections.sumOf { it.charts.size }
                val summary = if (we) appString(R.string.text_we_charts_star_groups, count, sections.size)
                    else appString(R.string.text_charts_constants, count, sections.size)
                val details = summary + if (filtered) appString(R.string.text_filtered) else ""
                MochiListSection(header = appString(R.string.text_export_settings), footer = if (ongeki) details else null) {
                    MochiListRow(if (mai) appString(R.string.text_include_scores) else appString(R.string.text_show_score_badges),
                        subtitle = if (mai) appString(R.string.text_show_achievement_rank_fc_and_sync_status) else appString(if (ongeki) R.string.text_show_ongeki_badges else R.string.text_show_rank_fc_aj_ajc_and_full),
                        onClick = { scores = !scores }, trailing = { MochiSwitch(scores, onCheckedChange = null) })
                    if (!ongeki) OptionRow(appString(R.string.text_chart_type), null, listOf(appString(R.string.text_regular_charts), if (mai) appString(R.string.text_utage_charts) else appString(R.string.text_we_charts)),
                        if (special) 1 else 0, subtitle = details) {
                        special = it == 1
                    }
                }
            }
            item("export") {
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val enabled = exporting == null && sections.isNotEmpty()
                    MochiButton({ export(ExportAction.SAVE) }, Modifier.weight(1f), enabled = enabled, style = MochiButtonStyle.Tonal) {
                        ExportButtonLabel("download", appString(R.string.text_save_to_album), appString(R.string.text_saving), exporting == ExportAction.SAVE, colors.primary)
                    }
                    MochiButton({ export(ExportAction.SHARE) }, Modifier.weight(1f), enabled = enabled) {
                        ExportButtonLabel("share", appString(R.string.text_share), appString(R.string.text_sharing), exporting == ExportAction.SHARE, colors.onPrimary)
                    }
                }
                if (selection != null && sections.isEmpty()) MochiEmptyState(appString(R.string.text_no_charts_in_this_range))
            }
            sections.forEachIndexed { index, group ->
                val rows = (group.charts.size + 4) / 5
                item("header:${group.tick}") {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, color = constantTint(group.tick, index), style = MochiTheme.textStyles.body.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold))
                        Spacer(Modifier.weight(1f))
                        Text(appString(R.string.text_charts, group.charts.size), color = colors.onSurfaceVariant, style = MochiTheme.textStyles.footnote)
                    }
                }
                items(rows, contentType = { "constantRow" }) { row ->
                    val top = if (row == 0) 14.dp else 0.dp
                    val bottom = if (row == rows - 1) 14.dp else 0.dp
                    val bg = MochiDefaults.groupedContainer()
                    Row(Modifier.fillMaxWidth()
                        .background(if (index % 2 == 0) bg else colors.primary.copy(alpha = .045f).compositeOver(bg),
                            RoundedCornerShape(top, top, bottom, bottom))
                        .padding(horizontal = 10.dp).padding(top = if (row == 0) 10.dp else 8.dp,
                            bottom = if (row == rows - 1) 10.dp else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(5) { col ->
                            val entry = group.charts.getOrNull(row * 5 + col)
                            if (entry == null) Spacer(Modifier.weight(1f))
                            else ConstantCover(entry, game, catalog, scores) { source, from, type ->
                                if (canAct()) showSong(source, from, type)
                            }
                        }
                    }
                }
            }
        }
    }
    MochiSheet(state = sheet, onDismiss = {}) {
        CatalogFilterSheet(catalog, game, filter, { filter = it },
            { filter = defaults.copy(minLevel = current.minLevel, maxLevel = current.maxLevel) },
            includeChartFilters = false) { sheet.hide() }
    }
    MochiToastHost(toast)
}

@Composable
private fun ExportButtonLabel(icon: String, label: String, busyLabel: String, busy: Boolean, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // Align the Lucide glyph with the visual center of the Chinese label.
        Box(Modifier.offset(y = 1.dp)) {
            if (busy) MochiActivityIndicator(size = 18.dp, color = tint)
            else Symbol(icon, tint, 18)
        }
        Text(if (busy) busyLabel else label, maxLines = 1)
    }
}

internal fun constantTint(tick: Int, index: Int) = when (tick % 10) {
    0, 5 -> Color(0xFFD34A63)
    1, 6 -> Color(0xFF4D78FF)
    2, 7 -> Color(0xFF3F9B74)
    3, 8 -> Color(0xFFB45BFF)
    else -> if (index % 2 == 0) Color(0xFFC84A7B) else Color(0xFF5489FF)
}

@Composable
private fun RowScope.ConstantCover(
    entry: ConstantEntry, game: Game, catalog: InstalledCatalog, scores: Boolean,
    showSong: (String, String, String) -> Unit,
) {
    val song = entry.song
    val chart = entry.chart
    val level = chart.level()
    val from = "constants:${chart.key(song.id, game)}"
    val model = song.imageName?.let { catalog.covers[it] }?.model?.collectAsState()?.value
    val radius = 9.dp
    val shape = RoundedCornerShape(radius)
    val surface = MochiDefaults.groupedContainer()
    val accent = chartColor(game, level, MochiTheme.colorScheme.isDark)
    MochiSurface(Modifier.weight(1f).aspectRatio(1f).mochiNavSource(from, radius, surface)
        .sharedJacket(if (model != null) from else null, radius)
        .border(1.5.dp, chartHorizontalBrush(level, accent), shape)
        .semantics { contentDescription = "${song.title} $level" },
        shape = shape, color = surface, onClick = { showSong("catalog:${song.id}", from, chart.scoreType(game)) }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (model != null) JacketImage(model, null, Modifier.fillMaxSize())
            else Text(song.title, modifier = Modifier.padding(4.dp), style = MochiTheme.textStyles.footnote, maxLines = 2)
            (entry.marker ?: level.takeIf { it == "LUN" })?.let { ConstantBadge(it, accent, Modifier.align(Alignment.TopStart)) }
            if (scores) entry.best?.let { play ->
                val rank = play.result.rank.name
                ConstantBadge(rank, rankTint(rank), Modifier.align(Alignment.BottomEnd))
                play.combo?.let { ConstantBadge(it, rankTint(if (it.startsWith("FC")) "A" else "S"), Modifier.align(Alignment.BottomStart)) }
                play.sync?.let { ConstantBadge(gameLabel(it), rankTint(when (it) {
                    "金 FC", "FDX", "FDX+" -> "S"
                    "彩 FC" -> "AAA"
                    else -> "AA"
                }), Modifier.align(Alignment.TopEnd)) }
            }
        }
    }
}

@Composable
private fun ConstantBadge(label: String, tint: Color, modifier: Modifier) {
    val bg = tint.copy(alpha = .12f).compositeOver(MochiDefaults.groupedContainer().copy(alpha = 1f))
    Text(label, color = tint, maxLines = 1, style = MochiTheme.textStyles.footnote.copy(
        fontSize = 7.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold),
        modifier = modifier.padding(1.dp).background(bg, RoundedCornerShape(5.dp)).padding(horizontal = 4.dp, vertical = 2.dp))
}
