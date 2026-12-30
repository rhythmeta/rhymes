package org.rhythmeta.rhymes.ui.overpower

import org.rhythmeta.rhymes.ui.components.sharedJacket
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.OptionRow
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

private val orderSaver = listSaver<OverPowerOrder, Any>(
    save = { listOf(it.field.name, it.ascending) },
    restore = { saved ->
        OverPowerSort.entries.find { it.name == saved[0] }?.let { OverPowerOrder(it, saved[1] as Boolean) }
    },
)

@Composable
internal fun rememberOverPowerOrder(initial: OverPowerSort): MutableState<OverPowerOrder> =
    rememberSaveable(stateSaver = orderSaver) {
        mutableStateOf(OverPowerOrder(initial, ascending = initial == OverPowerSort.Name))
    }

@Composable
private fun OverPowerSortMenu(
    state: MutableState<OverPowerOrder>, levels: Boolean, expanded: Boolean, onExpandedChange: (Boolean) -> Unit,
) {
    val order = state.value
    val options = remember(levels) {
        if (levels) listOf(OverPowerSort.Remaining, OverPowerSort.Rate, OverPowerSort.Level)
        else listOf(OverPowerSort.Remaining, OverPowerSort.Rate, OverPowerSort.Difficulty, OverPowerSort.Name)
    }
    val labels = options.map {
        when (it) {
            OverPowerSort.Remaining -> R.string.op_remaining
            OverPowerSort.Difficulty -> R.string.op_difficulty
            OverPowerSort.Rate -> R.string.op_rate
            OverPowerSort.Name -> R.string.text_song_title
            OverPowerSort.Level -> R.string.text_level
        }
    }
    MochiBarIconDropdown(expanded = expanded, onExpandedChange = onExpandedChange,
        items = labels.mapIndexed { i, label -> MochiItem(appString(label), checked = options[i] == order.field) }
            .toPersistentList().adding(MochiItem(appString(if (order.ascending) R.string.text_ascending else R.string.text_descending), divider = true)),
        onItemClick = { index ->
            onExpandedChange(false)
            val field = options.getOrNull(index)
            if (field == null) state.value = order.copy(ascending = !order.ascending)
            else if (field != order.field) state.value = OverPowerOrder(field, field == OverPowerSort.Name)
        }) {
        MorphSymbol(if (order.ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = appString(R.string.text_sort))
    }
}

@Composable
internal fun OverPowerPage(
    report: OverPowerReport?, catalog: InstalledCatalog?, level: String?, initialHot: Boolean,
    back: () -> Unit, openLevel: (String, Boolean, String) -> Unit, openSong: (String, String) -> Unit,
) {
    var scopeIndex by rememberSaveable { mutableIntStateOf(if (initialHot) 1 else 0) }
    var breakdown by rememberSaveable { mutableIntStateOf(0) }
    val songOrder = rememberOverPowerOrder(if (level == null) OverPowerSort.Remaining else OverPowerSort.Name)
    val levelOrder = rememberOverPowerOrder(OverPowerSort.Level)
    var sorting by remember { mutableStateOf(false) }
    val canAct = pageActionGuard { sorting }
    val showSong: (String, String) -> Unit = { id, from -> if (canAct()) openSong(id, from) }
    val state = if (breakdown == 1) levelOrder else songOrder
    val order = state.value
    val scopes = persistentListOf(appString(R.string.op_all), appString(R.string.op_hot))
    var recordFilter by rememberSaveable { mutableIntStateOf(0) }
    val scope = if (scopeIndex == 0) report?.all else report?.hot
    val songs = remember(scope, recordFilter, order, breakdown) {
        if (level == null && scope != null && breakdown == 0) order.songs(scope, recorded = recordFilter == 0) else emptyList()
    }
    val levels = remember(scope, order, breakdown) {
        if (scope != null && breakdown == 1) order.levels(scope) else emptyList()
    }
    val listState = key(scopeIndex, breakdown, order, recordFilter) { rememberLazyListState() }
    val group = remember(scope, level) { scope?.levels?.find { it.level == level } }
    val charts = remember(group, order) { group?.let(order::charts).orEmpty() }
    MochiLazyLargeTitleScaffold(level?.let { "Lv. $it" } ?: "OVER POWER",
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) }, listState = listState, contentSpacing = 10.dp,
        actions = { OverPowerSortMenu(state, breakdown == 1, sorting) { if (!it || canAct()) sorting = it } },
        searchBar = if (level != null) null else ({
            MochiSegmentedControl(scopeIndex, { scopeIndex = it }, scopes, Modifier.fillMaxWidth())
        }),
    ) {
        if (catalog == null || scope == null) {
            item {
                if (catalog == null) OpNote(appString(R.string.op_download))
                else MochiProgressBar(modifier = Modifier.fillMaxWidth())
            }
            return@MochiLazyLargeTitleScaffold
        }
        if (level != null) {
            if (group == null) item { OpNote(appString(R.string.op_empty_charts)) }
            else {
                item {
                    OverPowerLevelSummaryCard(group, scopes[scopeIndex])
                }
                items(charts, key = { it.sheetKey }) { chart ->
                    OpScore(chart, chart.points, false, catalog, showSong)
                }
            }
            return@MochiLazyLargeTitleScaffold
        }
        if (scope.songs.isEmpty()) {
            item { OpNote(appString(R.string.op_empty_scope)) }
            return@MochiLazyLargeTitleScaffold
        }
        item("summary") {
            OverPowerSummaryCard(scope.points, appString(R.string.op_song_count), scope.recordedCount, scope.songs.size)
        }
        item("breakdown") {
            MochiSegmentedControl(breakdown, { breakdown = it },
                persistentListOf(appString(R.string.op_songs), appString(R.string.op_levels)), Modifier.fillMaxWidth())
        }
        if (breakdown == 1) {
            items(levels, key = { "level-" + it.level }) { entry ->
                val from = "op-level:${entry.level}"
                LevelRow(entry, from) { if (canAct()) openLevel(entry.level, scopeIndex == 1, from) }
            }
        } else {
            item("filter") {
                MochiListSection {
                    OptionRow(appString(R.string.op_filter), null,
                        listOf(appString(R.string.op_yes), appString(R.string.op_no)), recordFilter) { recordFilter = it }
                }
            }
            if (songs.isEmpty()) item { OpNote(appString(R.string.op_empty_songs)) }
            items(songs, key = { "song-" + it.songId }) { song ->
                OpScore(song.displayChart, song.points, true, catalog, showSong)
            }
        }
    }
}

@Composable
private fun LevelRow(level: OverPowerLevel, from: String, open: () -> Unit) {
    val surface = MochiDefaults.groupedContainer()
    MochiSurface(Modifier.fillMaxWidth().mochiNavSource(from, 16.dp, surface),
        shape = MochiRoundedRectangle(16.dp), color = surface, onClick = open) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Lv. " + level.level, Modifier.weight(1f), style = MochiTheme.textStyles.navTitle)
                Text(overPowerPercent(level.points.percent))
                Symbol("chevron-right", size = 18)
            }
            MochiProgressBar((level.points.percent / 100).toFloat(), Modifier.fillMaxWidth())
            OpNote(appString(R.string.op_coverage, level.recordedCount, level.charts.size))
        }
    }
}

@Composable
private fun OpNote(text: String) {
    Text(text, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun OpScore(
    chart: OverPowerChart, points: OverPowerPoints, songTotal: Boolean, catalog: InstalledCatalog,
    openSong: (String, String) -> Unit,
) {
    val from = "op-score:${chart.sheetKey}"
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val surface = MochiDefaults.groupedContainer()
    val difficulty = chart.difficulty.uppercase().take(3)
    val accent = chartColor(Game.CHUNITHM, difficulty, colors.isDark)
    val row = remember(chart, catalog) {
        val song = chart.song
        SongRow(song.title, song.artist, chart.constant, false, song.imageName?.let { catalog.covers[it] }, song)
    }
    val best = chart.best
    val open = { openSong(chart.songId, from) }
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
                    Text(best?.result?.display() ?: appString(R.string.op_no), Modifier.weight(1f, fill = false),
                        style = type.subhead, color = colors.onSurfaceVariant, maxLines = 1, minFontScale = .7f)
                    best?.result?.rank?.name?.let { ScoreBadge(it, rankTint(it)) }
                }
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val label = chart.difficulty.uppercase()
                    ScoreBadge(if (songTotal && best != null) appString(R.string.op_counts, label) else label, accent)
                    best?.combo?.let { ScoreBadge(it, if (it == "FC") rankTint("A") else rankTint("S")) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(overPowerNumber(points.earned), style = type.navTitle.copy(
                    brush = overPowerTierBrush(points.tier), fontSize = 21.sp, fontWeight = FontWeight.Black))
                OpNote("/ " + overPowerNumber(points.maximum) + " OP")
            }
        }
    }
}
