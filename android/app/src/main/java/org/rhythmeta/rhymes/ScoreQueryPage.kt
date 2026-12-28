package org.rhythmeta.rhymes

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
    val sheet = rememberMochiSheetState()
    val dimensions = remember(game) {
        listOf(ScoreDimension.Rank, if (mai) ScoreDimension.Stars else ScoreDimension.Clear,
            ScoreDimension.Combo, ScoreDimension.Sync)
    }
    val labels = if (mai) listOf("评级", "星数", "连击", "同步") else listOf("评级", "CLEAR", "Full Combo", "Full Chain")
    val sorts = listOf("Rating", if (mai) "达成率" else "分数", "定数")
    val session by app.cloud.api.session.collectAsState()
    val aliases = app.communityAliases.searchable(game, session?.user?.id)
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
        value = null
        if (searching) {
            delay(50)
            value = withContext(Dispatchers.Default) { index?.search(browsing.orEmpty(), text) }
        }
    }
    val entries = if (searching) found else browsing
    val summary = !mai || !searching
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
    LaunchedEffect(text, filters) {
        if (searching) {
            searchGrid.requestScrollToItem(0)
            searchList.requestScrollToItem(0)
        }
    }
    val colors = MochiTheme.colorScheme
    MochiLazyLargeTitleScaffold("成绩查询", navigationIcon = { MochiBackButton(onClick = back) },
        listState = state, contentSpacing = if (grid) gridGap(columns) else 8.dp,
        modifier = if (grid && !entries.isNullOrEmpty()) zoom.gestures(if (summary) 2 else 1, entries.size, zoomPrefs) else Modifier,
        actions = {
            ThreeActionGroup { itemWidth ->
                MochiBarGroupItem(width = itemWidth, onClick = {
                    grid = !grid
                    store.edit().putBoolean("grid", grid).apply()
                }) { MorphSymbol(if (grid) "list" else "grid-2x2", label = if (grid) "列表视图" else "网格视图") }
                MochiBarGroupDropdownItem(width = itemWidth, expanded = sorting, onExpandedChange = { sorting = it },
                    items = sorts.mapIndexed { i, label -> MochiItem(label, checked = order.ordinal == i) }
                        .toPersistentList().adding(MochiItem(if (ascending) "↑ 升序" else "↓ 降序", divider = true)),
                    onItemClick = { i ->
                        sorting = false
                        if (i == sorts.size) ascending = !ascending else order = ScoreOrder.entries[i]
                        store.edit().putInt("order", order.ordinal).putBoolean("ascending", ascending).apply()
                        state.requestScrollToItem(0)
                    }) { MorphSymbol(if (ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = "排序") }
                MochiBarGroupItem(width = itemWidth, onClick = { sheet.show() }) {
                    Symbol("list-filter", if (filters != defaults) colors.primary else colors.onSurface, label = "筛选")
                }
            }
        }, searchBar = {
            MochiSearchBar(text, { text = it }, placeholder = "搜索歌曲、艺术家、别名…", cancelText = "取消")
        }) {
        if (catalog == null) {
            item { MochiEmptyState("请先下载曲库", Modifier.fillMaxWidth().padding(top = 48.dp),
                action = { MochiButton(onClick = staticData) { Text("静态数据") } }) }
            return@MochiLazyLargeTitleScaffold
        }
        if (entries == null) {
            item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
            return@MochiLazyLargeTitleScaffold
        }
        if (summary) item("summary") {
            ScoreSummary(game, entries, dimensions[tab], labels, tab) {
                tab = it
                store.edit().putInt("tab", tab).apply()
            }
        }
        if (entries.isEmpty()) item {
            MochiEmptyState(if (history.isEmpty()) "暂无成绩" else "没有符合条件的成绩",
                Modifier.fillMaxWidth().padding(top = 48.dp), action = {
                    if (searching || filters != defaults) MochiButton(onClick = { text = ""; update(defaults) }) {
                        Text("清除筛选")
                    }
                })
        } else if (grid) items((entries.size + columns - 1) / columns, contentType = { COVER_ROW }) { i ->
            ZoomableCoverRow(entries, i * columns, columns, zoom, MochiRoundedRectangle(8.dp),
                preview = { remember(it) { it.song.asRow(profile, catalog, actualChart = it.chart) } },
            ) { entry, cell ->
                val row = remember(entry) { entry.song.asRow(profile, catalog, actualChart = entry.chart) }
                val from = "score:${entry.key}"
                ScoreCover(entry, row, game, columns == 5, cell, from) {
                    showSong(row.source, from, entry.play.chartType)
                }
            }
        } else items(entries, key = { it.key }) { entry ->
            val row = remember(entry) { entry.song.asRow(profile, catalog, actualChart = entry.chart) }
            val from = "score:${entry.key}"
            ScoreListCard(entry.play, row, entry.maxDx, game, from) { showSong(row.source, from, entry.play.chartType) }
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
                    val title = if (mai) listOf("评级", "DX 星", "FC", "FS")[i] else labels[i]
                    MochiListSection(header = title) {
                        val options = dimension.options(game).filterNot { it == "无" || it == "SYNC" }
                        val accents = mutableMapOf<String, Color>()
                        options.forEachIndexed { index, option ->
                            accents[option] = when (dimension) {
                                ScoreDimension.Rank -> rankTint(option)
                                ScoreDimension.Stars -> dxStarTint(6 - index)
                                else -> bucketColor(index, options.size + 1)
                            }
                        }
                        FilterChoices(options, filters.selected[dimension].orEmpty(), accents) {
                            update(filters.select(dimension, it))
                        }
                    }
                }
            }) { sheet.hide() }
    }
}

private val palette = listOf(Color(0xFFAE6700), Color(0xFFBE456F), Color(0xFF8B59CC),
    Color(0xFF397AC6), Color(0xFF008A87), Color(0xFF529742), Color(0xFF78818E))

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
            Text("共 ${entries.size} 条", style = styles.subhead, color = muted)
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
                        Text(label, style = styles.footnote, color = muted, maxLines = 1, minFontScale = .55f)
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
        .border(if (compact) 1.dp else 2.dp, chartHorizontalBrush(play.difficulty, accent), shape)
        .semantics { contentDescription = "${row.displayTitle} ${play.difficulty} $rank ${play.result.display()}" },
        shape = shape, color = surface, onClick = open) {
        Box(Modifier.fillMaxSize()) {
            Jacket(row, Modifier.fillMaxSize())
            FlowRow(Modifier.align(Alignment.BottomEnd).background(surface.copy(alpha = .96f), shape)
                .padding(horizontal = 5.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(rank, style = style, color = rankTint(rank))
                play.combo?.let { Text(it, style = style, color = rankTint(if (it.startsWith("FC")) "A" else "S")) }
                play.sync?.let { Text(it, style = style, color = rankTint("AA")) }
                if (game == Game.MAIMAI) play.playCount?.let { Text("PC: $it", style = style, color = Color(0xFF168998)) }
            }
        }
    }
}
