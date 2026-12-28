package org.rhythmeta.rhymes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiDefaults
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.combinedClickable
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.list.*
import java.util.UUID
import java.util.Locale

private fun String.typeLabel() = when (lowercase()) {
    "std", "standard" -> "STD"
    "we" -> "World's End"
    "utage" -> "UTAGE"
    else -> uppercase()
}

private val difficultyNames = mapOf(
    "BAS" to "BASIC", "ADV" to "ADVANCED", "EXP" to "EXPERT", "MAS" to "MASTER",
    "Re:M" to "RE: MASTER", "ULT" to "ULTIMA",
)

@Composable
internal fun SongDetailPage(
    row: SongRow, profile: Profile, history: List<Play>, library: Library, favorites: Set<String>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, preferredChart: String?,
    openAliases: () -> Unit, login: () -> Unit,
) {
    val baseColors = MochiTheme.colorScheme
    val settled = rememberMochiNavSettled()
    val dark = baseColors.isDark
    val model = row.jacket?.model?.collectAsState()?.value
    var jacketScheme by remember(model, dark) {
        mutableStateOf(model?.let { cachedJacketScheme(it, dark) })
    }
    // 只切换一次组件主题。动画进度留给实际绘制背景、卡片和强调色的组件读取。
    val start = detailTones()
    val progress = remember(row.source) { Animatable(0f) }
    LaunchedEffect(jacketScheme, settled.value) {
        if (jacketScheme == null) progress.snapTo(0f)
        else if (settled.value) progress.snapTo(1f)
        else progress.animateTo(1f, tween(420))
    }
    MochiTheme(colors = jacketScheme ?: baseColors, systemBarAppearance = false) {
        val end = detailTones()
        val detail = remember(start, end, progress) { DetailColors(start, end, progress.asState()) }
        SongDetailContent(row, profile, history, library, favorites, save, back, preferredChart, openAliases, login, detail,
            model) { jacketScheme = it }
    }
}

@Composable
private fun detailTones() = DetailTones(
    MochiDefaults.groupedBackground(), MochiDefaults.groupedContainer(),
    MochiTheme.colorScheme.secondaryContainer, MochiTheme.colorScheme.primary,
)

// 隔离背景色的逐帧读取，保持 LazyListScope 的内容和事件回调不变。
@Composable
private fun SongDetailScaffold(
    colors: DetailColors, listState: LazyListState, title: String,
    navigationIcon: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    MochiLazyCompactTitleScaffold(
        title = title, background = colors.background, listState = listState,
        navigationIcon = navigationIcon, actions = actions, contentSpacing = 10.dp, content = content,
    )
}

@Composable
private fun SongDetailContent(
    row: SongRow, profile: Profile, history: List<Play>, library: Library, favorites: Set<String>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, preferredChart: String?,
    openAliases: () -> Unit, login: () -> Unit, detail: DetailColors, model: String?, onJacketScheme: (MochiColorScheme) -> Unit,
) {
    val song = row.song
    val game = profile.game
    val scope = rememberCoroutineScope()
    val charts = remember(row) {
        song?.charts ?: listOfNotNull(row.play?.let { CatalogChart(it.chartType, it.difficulty, it.constant) })
    }
    val types = remember(charts) {
        charts.map { it.type }.distinct().sortedBy {
            when (it.lowercase()) { "dx" -> 0; "std", "standard" -> 1; else -> 2 }
        }
    }
    var selected by rememberSaveable {
        val initial = charts.firstOrNull { game == Game.MAIMAI && it.scoreType(game) == preferredChart }
        mutableStateOf(initial?.type ?: types.firstOrNull())
    }
    val type = selected?.takeIf { it in types } ?: types.firstOrNull()
    val visible = remember(charts, type) {
        charts.filter { it.type == type }.sortedWith(compareByDescending<CatalogChart> {
            difficultyNames.keys.indexOf(it.level())
        }.thenByDescending { it.constant })
    }
    val records = remember(history, row) {
        history.filter { if (song != null) it.songId == song.id else it.chart == row.play?.chart }
            .sortedByDescending { it.playedAt }
    }
    val sheet = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    var folderChart by remember { mutableStateOf<CatalogChart?>(null) }
    var pending by remember { mutableStateOf<Play?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var scoreEntry by remember { mutableStateOf<ScoreEntryTarget?>(null) }
    val toast = rememberMochiToastState()
    val lightbox = rememberMochiLightboxState()
    val app = LocalContext.current.applicationContext as RhymesApplication
    val community = app.communityAliases
    val session by app.cloud.api.session.collectAsState()
    val userId = session?.user?.id
    val communityAliases = community.searchable(game, userId)
    val submission = remember(game, song?.id, userId) {
        song?.let { SongAliasState(game, it.id, userId, app.cloud.api, community) }
    }
    val settled = rememberMochiNavSettled()
    LaunchedEffect(submission) {
        if (submission == null) return@LaunchedEffect
        snapshotFlow { settled.value }.first { it }
        submission.refresh()
    }
    val catalog = LocalCatalogs.current[game]
    val versions = catalog?.versions
    val personalAndPublic = remember(catalog, song, communityAliases) {
        if (song == null || catalog == null) emptyList() else catalog.aliasIndex.aliasesFor(song, communityAliases)
    }
    val approvedCount = remember(catalog, song, community.aliases[game]) {
        if (song == null || catalog == null) 0
        else catalog.aliasIndex.aliasesFor(song, community.aliases[game].orEmpty()).size
    }
    val mainVersion = remember(visible, versions, song) {
        if (game == Game.MAIMAI) versions?.chartVersion(visible, song?.version) else song?.version
    }
    val version = if (game == Game.MAIMAI && mainVersion != null) versions?.formatVersionName(mainVersion) else row.badge
    val list = rememberLazyListState()
    val titleBottom = with(LocalDensity.current) { 280.dp.roundToPx() }
    val collapsed by remember(list, titleBottom) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > titleBottom }
    }
    val number = visible.firstNotNullOfOrNull { it.providerId }
    SongDetailScaffold(detail, list,
        title = if (collapsed) row.displayTitle else number?.let { "#$it" }.orEmpty(), navigationIcon = { MochiBackButton(onClick = back) },
        actions = {
            if (song != null) {
                val liked = song.id in favorites
                MochiBarIconButton(onClick = {
                    scope.launch {
                        save { data ->
                            val previous = data.favorites[game] ?: favorites
                            val next = if (song.id in previous) previous - song.id else previous + song.id
                            data.copy(favorites = data.favorites + (game to next))
                        }
                    }
                }) {
                    MochiIonicon(
                        "heart",
                        style = if (liked) MochiIconStyle.Filled else MochiIconStyle.Outline,
                        size = 22.dp,
                        tint = if (liked) Color(0xFFE23D67) else detail.accent,
                        contentDescription = if (liked) "取消喜爱" else "设为喜爱",
                    )
                }
            }
        },
    ) {
        item {
            SongHeader(
                row, game, detail, version, model,
                communityAliases = personalAndPublic,
                lightbox = lightbox,
                showMessage = { toast.show(it) },
                onScheme = onJacketScheme,
            )
        }
        if (submission != null) item("community") {
            SongAliasSection(submission, approvedCount,
                openAliases, login, scope) { toast.show(it) }
        }
        if (song != null) item { SongRegions(song, game, detail) }
        item { SongSearch(row.title, game, detail) { toast.show(it) } }
        if (types.size > 1) item {
            ChartTypes(types, type) { selected = it }
        }
        if (visible.isEmpty()) item { Text("暂无谱面") }
        visible.forEachIndexed { index, chart ->
            item(key = "${chart.type}:${chart.difficulty}:$index") {
                val chartType = chart.scoreType(game)
                val key = song?.let { chart.key(it.id, game) }
                val scores = remember(records, chart) {
                    if (key != null && chart.level() in listOf("WE", "宴"))
                        records.filter { key.equals(it.chartKey, true) }
                    else records.filter { it.chartType == chartType && it.difficulty == chart.level() }
                }
                ChartDetails(chart, game, scores, detail, mainVersion, versions ?: VersionIndex.bundled,
                    collect = if (song == null) null else ({ folderChart = chart; sheet.show() }),
                    delete = { pending = it; confirm = true }) { constant, best ->
                    val level = chart.level()
                    scoreEntry = ScoreEntryTarget(
                        key = key ?: "${row.source}:${chart.type}:${chart.difficulty}",
                        title = row.title,
                        displayTitle = row.displayTitle,
                        artist = song?.artist?.takeIf { it.isNotBlank() } ?: "未知艺术家",
                        difficulty = level,
                        difficultyLabel = difficultyNames[level]
                            ?: chart.difficulty.uppercase().takeIf { it.isNotBlank() }
                            ?: level.uppercase(),
                        chartType = chartType,
                        constant = constant,
                        isNew = row.isNew,
                        songId = song?.id,
                        chartKey = key,
                        best = best,
                        maxDx = (chart.notes?.total ?: 0) * 3,
                        levelLabel = chart.levelLabel,
                    )
                    sheet.show()
                }
            }
        }
    }
    pending?.let { chosen ->
        MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = "删除游玩记录？",
            message = "${chosen.title} · ${chosen.result.display()}",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
                MochiDialogAction("删除") {
                    confirm = false
                    scope.launch {
                        try {
                            save { data ->
                                val index = data.plays.indexOfFirst {
                                    (it.songId == null || it.songId == chosen.songId) && it.copy(songId = chosen.songId) == chosen
                                }
                                if (index < 0) data else data.copy(plays = data.plays.toMutableList().apply { removeAt(index) })
                            }
                            if (song == null && records.size == 1) back()
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
                    }
                }))
    }
    MochiDialog(visible = failed, onDismissRequest = { failed = false }, title = "保存失败", message = "请重试。",
        actions = persistentListOf(MochiDialogAction("好") { failed = false }))
    MochiSheet(state = sheet, onDismiss = { scoreEntry = null; folderChart = null }) {
        folderChart?.let { chart ->
            if (song != null) ChartFolders(game, song.id, chart, library, { sheet.hide() }, save)
        }
        scoreEntry?.let { target ->
            RecordScoreSheet(
                profile = profile,
                target = target,
                close = { sheet.hide() },
                record = { play -> save { it.record(play) } },
            )
        }
    }
    if (model != null) {
        MochiLightbox(
            state = lightbox,
            targetAspectRatio = 1f,
            colors = MochiLightboxDefaults.colors(
                chromeContainerColor = Color.Transparent,
                chromeContentColor = Color.Transparent,
            ),
        ) {
            MochiContextMenu(
                items = jacketMenuItems(model, row.displayTitle) { toast.show(it) },
                shape = MochiTheme.shapes.extraLarge,
                cornerRadius = 28.dp,
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = row.displayTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    MochiToastHost(toast)
}

@Composable
private fun ChartTypes(
    types: List<String>, selected: String?, select: (String) -> Unit,
) {
    val labels = remember(types) {
        types.map { it.typeLabel() }.toImmutableList()
    }
    MochiSegmentedControl(
        selectedIndex = types.indexOf(selected).coerceAtLeast(0),
        onSelect = { index -> types.getOrNull(index)?.let(select) },
        items = labels,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChartDetails(
    chart: CatalogChart, game: Game, scores: List<Play>, colors: DetailColors,
    mainVersion: String?, versions: VersionIndex, collect: (() -> Unit)?, delete: (Play) -> Unit,
    record: (Double, Play?) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val theme = MochiTheme.colorScheme
    val styles = MochiTheme.textStyles
    val level = chart.level()
    val base = chartColor(game, level, theme.isDark)
    val accent = if (game == Game.MAIMAI && theme.isDark && level in difficultyNames) {
        val value = maxOf(base.red, base.green, base.blue)
        val factor = (value * 1.22f).coerceIn(0.78f, 1f) / value
        Color((base.red * factor).coerceAtMost(1f), (base.green * factor).coerceAtMost(1f),
            (base.blue * factor).coerceAtMost(1f))
    } else base
    val brush = chartBrush(level, accent, false)
    val constant = chart.constant?.takeIf { level in difficultyNames && it in 1.0..20.0 }
    val best = remember(scores) { scores.chartSummary() }
    val maxDx = (chart.notes?.total ?: 0) * 3
    val label = difficultyNames[level] ?: chart.difficulty.uppercase()
    val stars = chart.levelLabel.orEmpty().count { it == '☆' }.coerceAtMost(5)
    val value = when {
        level == "WE" && stars > 0 -> "★".repeat(stars) + "☆".repeat(5 - stars)
        constant != null -> "%.1f".format(Locale.ROOT, constant)
        else -> chart.levelLabel ?: "—"
    }
    val textBrush = if (level == "WE") Brush.horizontalGradient(worldsEnd) else brush
    val style = styles.titleMedium.copy(fontWeight = FontWeight.Bold, brush = textBrush)
    DetailCard(colors) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClick = collect,
                onClick = { expanded = !expanded },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(4.dp).height(44.dp).background(brush, CircleShape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                chart.designer?.takeIf { it.isNotBlank() && level != "宴" }?.let {
                    Text(it, style = styles.subhead, color = colors.accent.copy(alpha = 0.72f), maxLines = 1)
                }
            }
            if (!expanded && best != null) {
                Column(Modifier.widthIn(max = 120.dp), horizontalAlignment = Alignment.End) {
                    Text(best.result.display(), style = styles.subhead.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                    StatusBadges(best, maxDx, colors)
                }
                Spacer(Modifier.width(8.dp))
            }
            BasicText(value, style = style)
            Spacer(Modifier.width(6.dp))
            Chevron(expanded, theme.onSurfaceVariant.copy(alpha = 0.58f))
        }
        MochiBlurVisibility(visible = expanded) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!chart.playable) Text("当前服务器不可玩", color = colors.accent, style = styles.footnote)
                if (game == Game.MAIMAI) chart.version?.takeIf { it.isNotBlank() && it != mainVersion }?.let {
                    Text("追加版本  ${versions.badge(game, it)}", style = styles.subhead, color = colors.accent)
                }
                BestChartScore(best, chart, constant, game, colors)
                chart.fit?.let { ChartFitStats(it) }
                val changes = remember(chart, versions) { chart.changes(versions) }
                if (changes.isNotEmpty()) ChartSection("定数变化历史", colors) {
                    changes.forEach { change ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(change.version, modifier = Modifier.weight(1f), style = styles.subhead)
                            Text("%.1f".format(Locale.ROOT, change.value), style = styles.subhead)
                            change.change?.let {
                                Text("  %+.1f".format(Locale.ROOT, it), style = styles.subhead, color = colors.accent)
                            }
                        }
                    }
                }
                chart.notes?.let { NoteStatistics(it, game, colors) }
                if (constant != null) RatingTable(game, constant, best, colors)
                chart.notes?.let { Tolerance(it, game, colors) }
                ScoreHistory(scores, game, colors, maxDx, delete)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (constant != null || level in listOf("WE", "宴"))
                        ChartAction("记录成绩", "square-pen") { record(constant ?: 0.0, best) }
                    if (collect != null) ChartAction("加入收藏夹", "folder", collect)
                }
            }
        }
    }
}

@Composable
private fun RowScope.ChartAction(label: String, icon: String, action: () -> Unit) {
    MochiButton(onClick = action, modifier = Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
        Symbol(icon, MochiTheme.colorScheme.primary, 17)
        Text(label, style = MochiTheme.textStyles.subhead)
    }
}

@Composable
internal fun Chevron(expanded: Boolean, color: Color) {
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, MochiMotionTokens.Settle, label = "谱面展开")
    Box(Modifier.rotate(rotation)) { Symbol("chevron-right", color, 18, if (expanded) "收起" else "展开") }
}

@Composable
private fun ChartFolders(game: Game, song: String, chart: CatalogChart, library: Library,
    close: () -> Unit, save: suspend ((Library) -> Library) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun BackupCollectionItem.matches(id: String) = collectionId == id && songId == song &&
        chartType.equals(chart.type, true) && difficulty.equals(chart.difficulty, true)
    fun toggle(folder: BackupCollection?) {
        if (busy) return
        busy = true
        val title = name.trim()
        scope.launch {
            try {
                save { data ->
                    val now = System.currentTimeMillis()
                    val folders = data.collections[game].orEmpty()
                    val target = folder ?: BackupCollection(UUID.randomUUID().toString(), title, folders.size, now, now)
                    val items = data.collectionItems[game].orEmpty()
                    val next = if (items.any { it.matches(target.id) }) items.filterNot { it.matches(target.id) }
                        else items + BackupCollectionItem(UUID.randomUUID().toString(), target.id, song,
                            chart.type, chart.difficulty, items.count { it.collectionId == target.id }, now, now)
                    data.copy(collections = data.collections + (game to if (folder == null) folders + target else folders),
                        collectionItems = data.collectionItems + (game to next))
                }
                close()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true; busy = false }
        }
    }
    ProfileSheetLayout("加入收藏夹", close, busy) {
        if (error) Text("保存失败，请重试。", color = MochiTheme.colorScheme.error)
        val folders = library.collections[game].orEmpty()
        if (folders.isNotEmpty()) MochiListSection {
            folders.sortedBy { it.sortIndex }.forEach { folder ->
                val added = library.collectionItems[game].orEmpty().any { it.matches(folder.id) }
                MochiListRow(folder.name, subtitle = if (added) "已加入，点按移除" else null,
                    trailing = { Symbol(if (added) "check" else "plus") }, enabled = !busy, onClick = { toggle(folder) })
            }
        }
        MochiTextField(name, { name = it }, Modifier.fillMaxWidth(), placeholder = "新收藏夹名称", maxLength = 80)
        Action("新建并加入", !busy && name.isNotBlank() && folders.none { it.name == name.trim() }) { toggle(null) }
    }
}
