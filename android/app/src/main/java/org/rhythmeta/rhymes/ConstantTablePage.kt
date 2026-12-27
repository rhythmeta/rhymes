package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import kotlinx.coroutines.*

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
    val upper = CatalogFilters.defaults(game).maxLevel
    val defaults = CatalogFilters(minLevel = upper - 1, maxLevel = upper)
    var filter by remember(store) {
        // The old table saved playableOnly=false even when the user never touched its filters.
        val saved = store.getString("filterV2", null)?.let { CatalogFilters.restore(game, it) }
            ?: store.getString("filter", null)?.let { CatalogFilters.restore(game, it).copy(playableOnly = true) }
        mutableStateOf(saved ?: defaults)
    }
    var scores by remember(store) { mutableStateOf(store.getBoolean("scores", false)) }
    var special by remember(store) { mutableStateOf(store.getBoolean("special", false)) }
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
    DisposableEffect(store) {
        onDispose {
            store.edit().remove("filter").putString("filterV2", filter.encode()).putBoolean("scores", scores)
                .putBoolean("special", special).apply()
        }
    }
    val sections = remember(selection, current) { selection?.sections(current).orEmpty() }
    val sheet = rememberMochiSheetState()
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
                if (save) toast.show("图片已保存到相册")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                toast.show(if (save) "保存图片失败" else "分享图片失败")
            } catch (_: OutOfMemoryError) {
                toast.show("内存不足，请缩小定数范围")
            } finally {
                exporting = null
            }
        }
    }
    MochiLazyLargeTitleScaffold("定数表", contentSpacing = 0.dp,
        navigationIcon = { MochiBackButton(onClick = back) },
        actions = {
            if (catalog != null) MochiBarIconButton({ sheet.show() }) {
                Symbol("list-filter", if (filtered) colors.primary else colors.onSurface, label = "筛选")
            }
        },
    ) {
        if (catalog == null) item {
            MochiEmptyState("请先下载曲库", Modifier.fillMaxWidth().padding(top = 48.dp),
                action = { MochiButton(onClick = staticData) { Text("静态数据") } })
        } else {
            item("settings") {
                MochiListSection(Modifier.padding(top = 16.dp, bottom = 20.dp), header = "定数区间") {
                    LevelSliders(current, upper, enabled = !special && selection != null,
                        change = { filter = selection?.constrain(it, current) ?: current }, settingsLayout = true)
                }
            }
            item("options") {
                val count = sections.sumOf { it.charts.size }
                val summary = if (we) "$count 张 WE 谱面 · ${sections.size} 个星级组"
                    else "$count 张谱面 · ${sections.size} 个定数"
                MochiListSection(header = "导出设置") {
                    MochiListRow(if (mai) "包含成绩" else "显示成绩徽标",
                        subtitle = if (mai) "显示达成率、评级、FC 和同步状态" else "在曲绘上显示 Rank、FC/AJ/AJC 和 FULL CHAIN",
                        onClick = { scores = !scores }, trailing = { MochiSwitch(scores, onCheckedChange = null) })
                    OptionRow("谱面类型", null, listOf("普通谱面", if (mai) "宴谱面" else "WE 谱面"),
                        if (special) 1 else 0, subtitle = summary + if (filtered) " · 已筛选" else "") {
                        special = it == 1
                    }
                }
            }
            item("export") {
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val enabled = exporting == null && sections.isNotEmpty()
                    MochiButton({ export(ExportAction.SAVE) }, Modifier.weight(1f), enabled = enabled, style = MochiButtonStyle.Tonal) {
                        ExportButtonLabel("download", "保存到相册", "保存中…", exporting == ExportAction.SAVE, colors.primary)
                    }
                    MochiButton({ export(ExportAction.SHARE) }, Modifier.weight(1f), enabled = enabled) {
                        ExportButtonLabel("share", "分享", "分享中…", exporting == ExportAction.SHARE, colors.onPrimary)
                    }
                }
                if (selection != null && sections.isEmpty()) MochiEmptyState("当前范围暂无谱面")
            }
            sections.forEachIndexed { index, group ->
                val rows = (group.charts.size + 4) / 5
                item("header:${group.tick}") {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, color = constantTint(group.tick, index), style = MochiTheme.textStyles.body.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold))
                        Spacer(Modifier.weight(1f))
                        Text("${group.charts.size} 张谱面", color = colors.onSurfaceVariant, style = MochiTheme.textStyles.footnote)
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
                            else ConstantCover(entry, game, catalog, scores, showSong)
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
        .border(1.5.dp, chartBrush(level, accent, false), shape)
        .semantics { contentDescription = "${song.title} $level" },
        shape = shape, color = surface, onClick = { showSong("catalog:${song.id}", from, chart.scoreType(game)) }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (model != null) AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(song.title, modifier = Modifier.padding(4.dp), style = MochiTheme.textStyles.footnote, maxLines = 2)
            entry.marker?.let { ConstantBadge(it, accent, Modifier.align(Alignment.TopStart)) }
            if (scores) entry.best?.let { play ->
                val rank = play.result.rank.name
                ConstantBadge(rank, rankTint(rank), Modifier.align(Alignment.BottomEnd))
                play.combo?.let { ConstantBadge(it, rankTint(if (it.startsWith("FC")) "A" else "S"), Modifier.align(Alignment.BottomStart)) }
                play.sync?.let { ConstantBadge(it, rankTint(when (it) {
                    "金 FC" -> "S"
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
