package org.rhythmeta.rhymes.ui.song

import org.rhythmeta.rhymes.ui.components.RhymesCompactLazyPage
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.util.Locale
import java.util.UUID
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.ui.profile.versionLabel
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.catalog.worldsEnd
import org.rhythmeta.rhymes.ui.collections.FolderNameDialog
import org.rhythmeta.rhymes.ui.collections.FolderRow
import org.rhythmeta.rhymes.ui.collections.rememberFolderContents
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.cachedJacketScheme
import org.rhythmeta.rhymes.ui.components.activeArtworkSource
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.rememberMochiIonicon
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private fun String.typeLabel() = when (lowercase()) {
    "std", "standard" -> "STD"
    "we" -> "World's End"
    "utage" -> "UTAGE"
    else -> uppercase()
}

internal val difficultyNames = mapOf(
    "BAS" to "BASIC", "ADV" to "ADVANCED", "EXP" to "EXPERT", "MAS" to "MASTER",
    "Re:M" to "Re:MASTER", "ULT" to "ULTIMA", "LUN" to "LUNATIC",
)

@Composable
internal fun SongDetailPage(
    row: SongRow, profile: Profile, history: List<Play>, library: Library, favorites: Set<String>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, preferredChart: String?, jacketSource: String?,
    preview: (CatalogSong, CatalogChart) -> Unit, openAliases: () -> Unit, login: () -> Unit,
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
        SongDetailContent(row, profile, history, library, favorites, save, back, preferredChart, jacketSource, preview, openAliases, login, detail,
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
    RhymesCompactLazyPage(
        title = title, background = colors.background, listState = listState,
        navigationIcon = navigationIcon, actions = actions, contentSpacing = 10.dp, content = content,
    )
}

@Composable
private fun SongDetailContent(
    row: SongRow, profile: Profile, history: List<Play>, library: Library, favorites: Set<String>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, preferredChart: String?, jacketSource: String?,
    preview: (CatalogSong, CatalogChart) -> Unit, openAliases: () -> Unit, login: () -> Unit, detail: DetailColors, model: String?, onJacketScheme: (MochiColorScheme) -> Unit,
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
        val initial = charts.firstOrNull { it.type == preferredChart || (game == Game.MAIMAI && it.scoreType(game) == preferredChart) }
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
    val folderSheet = rememberMochiSheetState()
    var folderChart by remember { mutableStateOf<CatalogChart?>(null) }
    var pending by remember { mutableStateOf<Play?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var scoreEntry by remember { mutableStateOf<ScoreEntryTarget?>(null) }
    val toast = rememberMochiToastState()
    val lightbox = rememberMochiLightboxState()
    val canAct = pageActionGuard(sheet) {
        folderSheet.isVisible || lightbox.activeKey != null || confirm || failed
    }
    val app = LocalContext.current.applicationContext as RhymesApplication
    val community = app.communityAliases
    val session by app.cloud.api.session.collectAsState()
    val userId = session?.user?.id
    val communityAliases = community.searchable(game, userId)
    val submission = remember(game, song?.id, userId) {
        song?.takeIf { game != Game.ONGEKI }?.let { SongAliasState(game, it.id, userId, app.cloud.api, community) }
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
    val activeJacket = activeArtworkSource(jacketSource, list)
    val titleBottom = with(LocalDensity.current) { 280.dp.roundToPx() }
    val collapsed by remember(list, titleBottom) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > titleBottom }
    }
    val number = visible.firstNotNullOfOrNull { it.providerId }
    SongDetailScaffold(detail, list,
        title = if (collapsed) row.displayTitle else number?.let { "#$it" }.orEmpty(), navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        actions = {
            if (song != null) MochiBarGroup {
                if (game != Game.ONGEKI) visible.firstOrNull()?.let { chart ->
                    MochiBarGroupItem(onClick = { if (canAct()) preview(song, chart) }) {
                        Symbol("play", detail.accent, label = appString(R.string.text_chart_preview))
                    }
                }
                val liked = song.id in favorites
                MochiBarGroupItem(onClick = {
                    scope.launch {
                        save { data ->
                            val previous = data.favorites[game] ?: favorites
                            val next = if (song.id in previous) previous - song.id else previous + song.id
                            data.copy(favorites = data.favorites + (game to next))
                        }
                    }
                }) {
                    val style = if (liked) MochiIconStyle.Filled else MochiIconStyle.Outline
                    rememberMochiIonicon("heart", style)?.let { icon ->
                        MorphSymbol(icon, if (liked) Color(0xFFE23D67) else detail.accent, 22,
                            if (liked) appString(R.string.text_remove_from_favorites) else appString(R.string.text_add_to_favorites))
                    }
                }
            }
        },
    ) {
        item {
            SongHeader(
                row, game, detail, version, model, activeJacket,
                communityAliases = personalAndPublic,
                lightbox = lightbox, canAct = canAct,
                showMessage = { toast.show(it) },
                onScheme = onJacketScheme,
            )
        }
        if (submission != null) item("community") {
            SongAliasSection(submission, approvedCount,
                { if (canAct()) openAliases() }, { if (canAct()) login() }, scope) { toast.show(it) }
        }
        if (song != null && game.servers.size > 1) item { SongRegions(song, game, detail) }
        item { SongSearch(row.title, game, detail) { toast.show(it) } }
        if (types.size > 1) item {
            ChartTypes(types, type) { selected = it }
        }
        if (visible.isEmpty()) item {
            MochiEmptyState(appString(R.string.text_no_charts), Modifier.padding(top = 48.dp),
                message = appString(R.string.text_no_chart_data_for_this_song_yet), icon = { Symbol("music", size = 44) })
        }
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
                    collected = song != null && library.collectionItems[game].orEmpty().any {
                        it.songId == song.id && it.chartType.equals(chart.type, true) && it.difficulty.equals(chart.difficulty, true)
                    },
                    collect = if (song == null) null else ({
                        if (canAct()) {
                            folderChart = chart
                            folderSheet.show()
                        }
                    }),
                    delete = { if (canAct()) { pending = it; confirm = true } }) { constant, best ->
                    if (!canAct()) return@ChartDetails
                    val level = chart.level()
                    scoreEntry = ScoreEntryTarget(
                        key = key ?: "${row.source}:${chart.type}:${chart.difficulty}",
                        title = row.title,
                        displayTitle = row.displayTitle,
                        artist = song?.artist?.takeIf { it.isNotBlank() } ?: appString(R.string.text_unknown_artist),
                        difficulty = level,
                        difficultyLabel = difficultyNames[level]
                            ?: chart.difficulty.uppercase().takeIf { it.isNotBlank() }
                            ?: level.uppercase(),
                        chartType = chartType,
                        constant = constant,
                        isNew = if (catalog != null && song != null && game == Game.MAIMAI && profile.server == Server.CN)
                            catalog.isNewScore(profile, song, chart, profile.versionLabel(catalog.versions)) else row.isNew,
                        songId = song?.id,
                        chartKey = key,
                        best = best,
                        secondaryMax = chart.secondaryMaximum(game),
                        levelLabel = chart.levelLabel,
                    )
                    sheet.show()
                }
            }
        }
    }
    pending?.let { chosen ->
        MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = appString(R.string.text_delete_play_record),
            message = "${chosen.title} · ${chosen.result.display()}",
            actions = persistentListOf(
                MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
                MochiDialogAction(appString(R.string.text_delete)) {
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
    MochiDialog(visible = failed, onDismissRequest = { failed = false }, title = appString(R.string.text_could_not_save), message = appString(R.string.text_try_again),
        actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { failed = false }))
    MochiSheet(state = folderSheet, onDismiss = { folderChart = null }) {
        folderChart?.let { chart ->
            if (song != null) ChartFolders(profile, song.id, chart, library, { folderSheet.hide() }, save)
        }
    }
    MochiSheet(state = sheet, onDismiss = { scoreEntry = null }) {
        scoreEntry?.let { target ->
            RecordScoreSheet(
                profile = profile,
                target = target,
                clearTint = detail.accent,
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
    mainVersion: String?, versions: VersionIndex, collected: Boolean, collect: (() -> Unit)?, delete: (Play) -> Unit,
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
    val secondaryMax = chart.secondaryMaximum(game)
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
                    MochiMarqueeText(it, Modifier.fillMaxWidth(), style = styles.subhead,
                        color = colors.accent.copy(alpha = 0.72f))
                }
            }
            if (!expanded && best != null) {
                Column(Modifier.widthIn(max = 144.dp), horizontalAlignment = Alignment.End) {
                    Text(best.result.display(), style = styles.subhead.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                    StatusBadges(best, secondaryMax, colors.accent, wrap = true)
                }
                Spacer(Modifier.width(8.dp))
            }
            BasicText(value, style = style)
            Spacer(Modifier.width(6.dp))
            Chevron(expanded, theme.onSurfaceVariant.copy(alpha = 0.58f))
        }
        MochiBlurVisibility(visible = expanded) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (game.servers.size > 1 && !chart.playable) Text(appString(R.string.text_unplayable_on_this_server), color = colors.accent, style = styles.footnote)
                if (game == Game.MAIMAI) chart.version?.takeIf { it.isNotBlank() && it != mainVersion }?.let {
                    Text(appString(R.string.text_added_in, versions.badge(game, it)), style = styles.subhead, color = colors.accent)
                }
                BestChartScore(best, chart, constant, game, colors)
                chart.fit?.let { ChartFitStats(it) }
                val changes = remember(chart, versions, game) { chart.changes(versions, game) }
                if (changes.isNotEmpty()) ConstantHistory(changes, colors, accent)
                chart.notes?.let { NoteStatistics(it, game, colors) }
                if (constant != null) RatingTable(game, constant, best, colors)
                chart.notes?.let { Tolerance(it, game, colors) }
                ScoreHistory(scores, game, colors, secondaryMax, delete)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (game == Game.ONGEKI || constant != null || level in listOf("WE", "宴"))
                        ChartAction(appString(R.string.text_record_score), "square-pen") { record(constant ?: 0.0, best) }
                    if (collect != null) ChartAction(if (collected) appString(R.string.text_in_collection) else appString(R.string.text_add_to_collection),
                        if (collected) "folder-heart" else "folder-plus", collect)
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
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, MochiMotionTokens.Settle, label = appString(R.string.text_expand_chart))
    Box(Modifier.rotate(rotation)) { Symbol("chevron-right", color, 18, if (expanded) appString(R.string.text_collapse) else appString(R.string.text_expand)) }
}

@Composable
private fun ChartFolders(profile: Profile, song: String, chart: CatalogChart, library: Library,
    close: () -> Unit, save: suspend ((Library) -> Library) -> Unit) {
    val scope = rememberCoroutineScope()
    val game = profile.game
    val catalog = LocalCatalogs.current[game]
    val (grouped, tracks) = rememberFolderContents(library, profile, catalog)
    val entry = remember(song, chart) { SharedChart(song, chart.type, chart.difficulty) }
    val folders = library.collections[game].orEmpty()
    val items = library.collectionItems[game].orEmpty()
    val selected = remember(items, entry) { items.filter { it.matchesChart(entry) }.map { it.collectionId }.toSet() }
    val ordered = remember(folders) { folders.sortedBy { it.sortIndex } }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun change(id: String?, title: String = "") {
        if (busy) return
        busy = true
        error = false
        val include = id !in selected
        scope.launch {
            try {
                save { data ->
                    val now = System.currentTimeMillis()
                    if (id == null) data.addFolder(SharedFolder(game, title, listOf(entry)),
                        UUID.randomUUID().toString(), now) { UUID.randomUUID().toString() }
                    else data.setMembership(game, id, entry, include, now) { UUID.randomUUID().toString() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    MochiLazySheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(appString(R.string.text_add_to_collection), navigationIcon = {
                MochiBarIconButton(close, enabled = !busy) { Symbol("x", MochiTheme.colorScheme.onSurface, label = appString(R.string.text_close)) }
            }, actions = {
                MochiBarIconButton(close, enabled = !busy) { Symbol("check", label = appString(R.string.text_done)) }
            })
        },
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (error) item { Text(appString(R.string.text_could_not_save_try_again_detail), color = MochiTheme.colorScheme.error) }
        item {
            MochiListSection {
                MochiListRow(appString(R.string.text_new_collection), leading = { Symbol("folder-plus") },
                    enabled = !busy, onClick = { creating = true })
            }
        }
        if (folders.isEmpty()) item {
            MochiEmptyState(appString(R.string.text_no_collections_yet), message = appString(R.string.text_create_a_collection_to_save_this_chart), icon = { Symbol("folder-heart", size = 38) })
        }
        if (ordered.isNotEmpty()) mochiListSection(key = "collections") {
            rows(ordered.size, key = { ordered[it].id }) { index ->
                val folder = ordered[index]
                FolderRow(folder, grouped[folder.id].orEmpty(), tracks, catalog, profile,
                    checked = folder.id in selected, enabled = !busy) { change(folder.id) }
            }
        }
    }
    FolderNameDialog(creating, folders, busy, { creating = false }, confirmLabel = appString(R.string.text_create_and_add)) {
        change(null, it)
    }
}
