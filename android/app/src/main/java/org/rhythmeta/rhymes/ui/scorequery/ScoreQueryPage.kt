package org.rhythmeta.rhymes.ui.scorequery

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.sharedJacket
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.best.ScoreListCard
import org.rhythmeta.rhymes.ui.catalog.COVER_ROW
import org.rhythmeta.rhymes.ui.catalog.CatalogFilterSheet
import org.rhythmeta.rhymes.ui.catalog.FilterChoices
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongGridZoom
import org.rhythmeta.rhymes.ui.catalog.SongPreferences
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.ZoomableCoverRow
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.chartHorizontalBrush
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.catalog.gridGap
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.ThreeActionGroup
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.automaticVersion
import org.rhythmeta.rhymes.ui.song.RainbowFive
import org.rhythmeta.rhymes.ui.song.display
import org.rhythmeta.rhymes.ui.song.dxStarTint
import org.rhythmeta.rhymes.ui.song.rankTint
import org.rhythmeta.rhymes.ui.song.syncTint
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ScoreQueryPage(
    profile: Profile, catalog: InstalledCatalog?, history: List<Play>, favorites: Set<String>,
    back: () -> Unit, staticData: () -> Unit, showSong: (String, String, String) -> Unit,
) {
    val game = profile.game
    val mai = game == Game.MAIMAI
    val ongeki = game == Game.ONGEKI
    val app = LocalContext.current.applicationContext as RhymesApplication
    val name = "score_query_${game.name}"
    val store = remember(name) { app.getSharedPreferences(name, Context.MODE_PRIVATE) }
    val zoomPrefs = remember(name) { SongPreferences(app, game, storeName = name) }
    val defaults = remember(game) { ScoreFilters(CatalogFilters.defaults(game)) }
    var filters by remember(store) { mutableStateOf(ScoreFilters.restore(game, store.getString("criteria", null))) }
    var grid by remember(store) { mutableStateOf(store.getBoolean("grid", true)) }
    var ascending by remember(store) { mutableStateOf(store.getBoolean("ascending", false)) }
    var order by remember(store) { mutableStateOf(ScoreOrder.entries.getOrNull(store.getInt("order", 0)) ?: ScoreOrder.Rating) }
    var tab by remember(store) { mutableIntStateOf(store.getInt("tab", 0).coerceIn(0, 3)) }
    var text by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    val displayedGrid = grid
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet) { sorting || grid != displayedGrid }
    val dimensions = remember(game) {
        listOf(ScoreDimension.Rank, if (mai || ongeki) ScoreDimension.Stars else ScoreDimension.Clear,
            ScoreDimension.Combo, ScoreDimension.Sync)
    }
    val labels = if (ongeki) listOf("Rank", appString(R.string.best_platinum_stars), "COMBO", "FB")
        else if (mai) listOf(appString(R.string.best50_export_filter_rank), appString(R.string.text_stars), appString(R.string.text_combo), appString(R.string.text_sync)) else listOf(appString(R.string.best50_export_filter_rank), "CLEAR", "Full Combo", "Full Chain")
    val sorts = listOf("Rating", if (mai) appString(R.string.text_achievement) else appString(R.string.text_score), appString(R.string.best50_export_filter_level)) +
        if (ongeki) listOf(appString(R.string.best_platinum_score)) else emptyList()
    val session by app.cloud.api.session.collectAsState()
    val aliases = if (ongeki) emptyMap() else app.communityAliases.searchable(game, session?.user?.id)
    val index = key(profile, catalog, history, aliases) {
        val loaded by produceState<ScoreQuery?>(null) {
            if (catalog != null) value = withContext(Dispatchers.Default) {
                ScoreQuery(profile, catalog, history, profile.automaticVersion(catalog.versions), aliases)
            }
        }
        loaded
    }
    val browsing by produceState<List<QueryScore>?>(null, index, filters, favorites, order, ascending) {
        value = withContext(Dispatchers.Default) { index?.results(filters, favorites, order, ascending) }
    }
    val searching = text.isNotBlank()
    val found by produceState<List<QueryScore>?>(null, index, browsing, text) {
        if (searching) {
            delay(50)
            value = withContext(Dispatchers.Default) { index?.search(browsing.orEmpty(), text) }
        } else value = null
    }
    val entries = if (searching) found ?: browsing else browsing
    val browseGrid = rememberLazyListState()
    val browseList = rememberLazyListState()
    val searchGrid = rememberLazyListState()
    val searchList = rememberLazyListState()
    val state = if (searching) { if (grid) searchGrid else searchList } else if (grid) browseGrid else browseList
    val zoom = remember(state) { SongGridZoom(state) }
    val columns = zoom.previewColumns ?: zoomPrefs.gridColumns
    fun update(next: ScoreFilters) {
        filters = next
        store.edit().putString("criteria", next.encode()).apply()
        browseGrid.requestScrollToItem(0)
        browseList.requestScrollToItem(0)
    }
    LaunchedEffect(catalog) {
        val adjusted = filters.catalog.forCatalog(catalog)
        if (mai && adjusted != filters.catalog) update(filters.copy(catalog = adjusted))
    }
    LaunchedEffect(text, filters) {
        if (searching) {
            searchGrid.requestScrollToItem(0)
            searchList.requestScrollToItem(0)
        }
    }
    val colors = MochiTheme.colorScheme
    RhymesLazyPage(appString(R.string.text_scores), navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        listState = state, contentSpacing = if (grid) gridGap(columns) else 8.dp,
        modifier = if (grid && !entries.isNullOrEmpty()) zoom.gestures(2, entries.size, zoomPrefs) else Modifier,
        actions = {
            ThreeActionGroup { itemWidth ->
                MochiBarGroupItem(width = itemWidth, onClick = {
                    if (!canAct()) return@MochiBarGroupItem
                    grid = !grid
                    store.edit().putBoolean("grid", grid).apply()
                }) { MorphSymbol(if (grid) "list" else "grid-2x2", label = if (grid) appString(R.string.text_list_view) else appString(R.string.text_grid_view)) }
                MochiBarGroupDropdownItem(width = itemWidth, expanded = sorting, onExpandedChange = { if (!it || canAct()) sorting = it },
                    items = sorts.mapIndexed { i, label -> MochiItem(label, checked = order.ordinal == i) }
                        .toPersistentList().adding(MochiItem(if (ascending) appString(R.string.text_ascending) else appString(R.string.text_descending), divider = true)),
                    onItemClick = { i ->
                        sorting = false
                        if (i == sorts.size) ascending = !ascending else order = ScoreOrder.entries[i]
                        store.edit().putInt("order", order.ordinal).putBoolean("ascending", ascending).apply()
                        state.requestScrollToItem(0)
                    }) { MorphSymbol(if (ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = appString(R.string.text_sort)) }
                MochiBarGroupItem(width = itemWidth, onClick = { if (canAct()) sheet.show() }) {
                    Symbol("list-filter", if (filters != defaults) colors.primary else colors.onSurface, label = appString(R.string.text_filter))
                }
            }
        }, searchBar = {
            MochiSearchBar(text, { text = it }, placeholder = appString(R.string.text_search_songs_artists_or_aliases), cancelText = appString(R.string.text_cancel))
        }) {
        if (catalog == null) {
            item { MochiEmptyState(appString(R.string.text_download_the_song_library_first), Modifier.fillMaxWidth().padding(top = 48.dp),
                action = { MochiButton(onClick = { if (canAct()) staticData() }) { Text(appString(R.string.text_game_data)) } }) }
            return@RhymesLazyPage
        }
        if (entries == null) {
            item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
            return@RhymesLazyPage
        }
        item("summary") {
            ScoreSummary(game, entries, dimensions[tab], labels, tab) {
                tab = it
                store.edit().putInt("tab", tab).apply()
            }
        }
        if (entries.isEmpty()) item {
            MochiEmptyState(if (history.isEmpty()) appString(R.string.best50_export_no_scores) else appString(R.string.text_no_matching_scores),
                Modifier.fillMaxWidth().padding(top = 48.dp), action = {
                    if (searching || filters != defaults) MochiButton(onClick = { text = ""; update(defaults) }) {
                        Text(appString(R.string.text_clear_filters))
                    }
                })
        } else if (grid) items((entries.size + columns - 1) / columns, contentType = { COVER_ROW }) { i ->
            ZoomableCoverRow(entries, i * columns, columns, zoom, MochiRoundedRectangle(8.dp),
                preview = { remember(it) { it.song.asRow(profile, catalog, actualChart = it.chart) } },
            ) { entry, cell ->
                val row = remember(entry) { entry.song.asRow(profile, catalog, actualChart = entry.chart) }
                val from = "score:${entry.key}"
                ScoreCover(entry, row, game, columns == 5, cell, from) {
                    if (canAct()) showSong(row.source, from, entry.play.chartType)
                }
            }
        } else items(entries, key = { it.key }) { entry ->
            val row = remember(entry) { entry.song.asRow(profile, catalog, actualChart = entry.chart) }
            val from = "score:${entry.key}"
            ScoreListCard(entry.play, row, entry.maxDx, game, from, queryStars = entry.stars) {
                if (canAct()) showSong(row.source, from, entry.play.chartType)
            }
        }
    }
    MochiSheet(state = sheet, onDismiss = {}) {
        val types = remember(catalog, profile.server) {
            if (mai) listOf("dx", "std") else catalog?.songs?.get(profile.server).orEmpty()
                .flatMap { song -> song.charts.map { it.type.lowercase() } }.distinct()
        }
        CatalogFilterSheet(catalog, game, filters.catalog, { update(filters.copy(catalog = it)) }, { update(defaults) },
            queryTypes = types, scoreFilters = {
                dimensions.forEachIndexed { i, dimension ->
                    val title = if (mai) listOf(appString(R.string.best50_export_filter_rank), appString(R.string.best50_export_filter_dx_stars), "FC", "FS")[i] else labels[i]
                    MochiListSection(header = title) {
                        val options = dimension.options(game).filterNot { (!ongeki && it == "无") || it == "SYNC" }
                        val accents = mutableMapOf<String, Color>()
                        options.forEachIndexed { index, option ->
                            accents[option] = when (dimension) {
                                ScoreDimension.Rank -> rankTint(option)
                                ScoreDimension.Stars -> if (option == "—") Color.Gray else dxStarTint(if (ongeki) minOf(5, 6 - index) else 6 - index)
                                ScoreDimension.Combo -> if (ongeki) rankTint(when (option) {
                                    "FC" -> "A"; "无" -> ""; else -> "S"
                                }) else if (option.startsWith("AP")) rankTint("S") else bucketColor(index, options.size + 1)
                                ScoreDimension.Sync -> if (ongeki) rankTint(if (option == "FB") "AA" else "")
                                    else if (option.startsWith("FDX")) rankTint("S") else bucketColor(index, options.size + 1)
                                ScoreDimension.Clear -> bucketColor(index, options.size + 1)
                            }
                        }
                        FilterChoices(options, filters.selected[dimension].orEmpty(), accents,
                            rainbowFiveKey = if (ongeki && dimension == ScoreDimension.Stars) "🌈5★" else null) {
                            update(filters.select(dimension, it))
                        }
                    }
                }
            }) { sheet.hide() }
    }
}

private val palette = listOf(Color(0xFFAE6700), Color(0xFFBE456F), Color(0xFF8B59CC),
    Color(0xFF397AC6), Color(0xFF008A87), Color(0xFF529742), Color(0xFFAF764B), Color(0xFF78818E))

private fun bucketColor(index: Int, count: Int) = if (index == count - 1) palette.last() else palette[index]

@Composable
private fun ScoreSummary(
    game: Game, entries: List<QueryScore>, dimension: ScoreDimension, labels: List<String>, tab: Int, select: (Int) -> Unit,
) {
    val buckets = remember(entries, dimension) { dimension.distribution(game, entries).toList() }
    val styles = MochiTheme.textStyles
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    MochiListSection {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiSegmentedControl(tab, select, labels.toPersistentList(), Modifier.fillMaxWidth())
            Text(appString(R.string.text_total, entries.size), style = styles.subhead, color = muted)
            Row(Modifier.fillMaxWidth().height(10.dp).clip(MochiRoundedRectangle(5.dp))
                .background(muted.copy(alpha = .08f)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                buckets.forEachIndexed { i, (_, count) ->
                    if (count > 0) Spacer(Modifier.weight(maxOf(count.toFloat(), entries.size * .012f))
                        .fillMaxHeight().background(bucketColor(i, buckets.size)))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                buckets.forEachIndexed { i, (label, count) ->
                    Column(Modifier.weight(if (label.length > 6) 1.65f else 1f),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.size(7.dp).background(bucketColor(i, buckets.size), MochiRoundedRectangle(4.dp)))
                        if (game == Game.ONGEKI && label == "🌈5★") RainbowFive(dxStarTint(5))
                        else Text(gameLabel(label), style = styles.footnote, color = muted, maxLines = 1, minFontScale = .55f)
                        Text(count.toString(), style = styles.body.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1, minFontScale = .65f)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreCover(
    entry: QueryScore, row: SongRow, game: Game, compact: Boolean, modifier: Modifier, from: String, open: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val surface = MochiDefaults.groupedContainer()
    val shape = MochiRoundedRectangle(8.dp)
    val play = entry.play
    val accent = chartColor(game, play.difficulty, colors.isDark)
    val rank = play.result.rank.name
    val style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold,
        fontSize = if (compact) 8.sp else 10.sp, lineHeight = if (compact) 10.sp else 13.sp)
    MochiSurface(modifier.mochiNavSource(from, 8.dp, surface)
        .sharedJacket(from, 8.dp)
        .border(if (compact) 1.dp else 2.dp, chartHorizontalBrush(play.difficulty, accent), shape)
        .semantics { contentDescription = "${row.displayTitle} ${play.difficulty} $rank ${play.result.display()}" },
        shape = shape, color = surface, onClick = open) {
        Box(Modifier.fillMaxSize()) {
            Jacket(row, Modifier.fillMaxSize())
            FlowRow(Modifier.align(Alignment.BottomEnd).background(surface.copy(alpha = .96f), shape)
                .padding(horizontal = 5.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(rank, style = style, color = rankTint(rank))
                if (game == Game.ONGEKI && entry.stars >= 0) {
                    if (entry.stars == 6) RainbowFive(dxStarTint(5))
                    else Text("${entry.stars}★", style = style, color = dxStarTint(entry.stars))
                }
                play.combo?.let { Text(it, style = style, color = rankTint(if (it.startsWith("FC")) "A" else "S")) }
                play.sync?.let { Text(gameLabel(it), style = style, color = syncTint(it)) }
                if (game == Game.MAIMAI) play.playCount?.let { Text("PC: $it", style = style, color = Color(0xFF168998)) }
            }
        }
    }
}
