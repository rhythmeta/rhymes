package org.rhythmeta.rhymes.ui.dan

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.chartBrush
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.catalog.worldsEnd
import org.rhythmeta.rhymes.ui.components.JacketImage
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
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
internal fun DanPage(
    game: Game, catalog: InstalledCatalog?, back: () -> Unit, staticData: () -> Unit,
    openClass: (String, String) -> Unit,
) {
    val versions = catalog?.dan?.versions.orEmpty()
    RhymesLazyPage(appString(R.string.text_dan_course), navigationIcon = { MochiBackButton(onClick = back) }) {
        if (versions.isEmpty() || catalog == null) item {
            MochiEmptyState(appString(R.string.text_no_dan_data), Modifier.fillMaxWidth().padding(top = 48.dp),
                message = appString(R.string.text_update_static_data_to_load_dan_courses), icon = { Symbol("medal", size = 42) },
                action = { MochiButton(onClick = staticData) { Text(appString(R.string.text_game_data)) } })
        } else items(versions, key = { it.name }) { version ->
            MochiListSection(header = catalog.versions.badge(game, version.name)) {
                version.classes.forEach { category ->
                    val unit = if (game == Game.MAIMAI) appString(R.string.text_ranks) else appString(R.string.text_courses)
                    MochiListRow(category.name, subtitle = appString(R.string.text_course_count, category.courses.size, unit),
                        onClick = { openClass(version.name, category.id) }, chevron = true)
                }
            }
        }
    }
}

private data class DanChoices(val title: String, val tracks: List<DanTrack>)

@Composable
internal fun DanDetailPage(
    profile: Profile, catalog: InstalledCatalog, version: String, category: DanClass,
    history: List<Play>, back: () -> Unit, showSong: (String, String?, String?) -> Unit,
) {
    val detail by produceState<DanDetail?>(null, catalog, profile, history) {
        value = withContext(Dispatchers.Default) { DanDetail(catalog, profile, version, category, history) }
    }
    val (advanced, regular) = remember(category) {
        category.courses.partition { profile.game == Game.MAIMAI && it.trueDan }
    }
    val tabs = regular.isNotEmpty() && advanced.isNotEmpty()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val mai = profile.game == Game.MAIMAI
    val context = LocalContext.current
    val preferences = remember(mai) {
        if (mai) context.getSharedPreferences("maimai_dan", Context.MODE_PRIVATE) else null
    }
    var hardestFirst by remember(preferences) { mutableStateOf(preferences?.getBoolean("hardestFirst", false) == true) }
    var sorting by remember { mutableStateOf(false) }
    val group = if (tab == 1 || regular.isEmpty()) advanced else regular
    val courses = remember(group, hardestFirst) { if (hardestFirst) group.hardestFirst() else group }
    val primary = rememberLazyListState()
    val secondary = rememberLazyListState()
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet) { sorting }
    var choices by remember { mutableStateOf<DanChoices?>(null) }
    var pendingSong by remember { mutableStateOf<String?>(null) }
    val data = detail
    RhymesLazyPage(category.name, listState = if (tab == 0) primary else secondary,
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) }, contentSpacing = 14.dp,
        actions = {
            if (mai) MochiBarIconDropdown(
                expanded = sorting,
                onExpandedChange = { if (!it || canAct()) sorting = it },
                items = persistentListOf(
                    MochiItem(appString(R.string.text_easy_to_hard), checked = !hardestFirst),
                    MochiItem(appString(R.string.text_hard_to_easy), checked = hardestFirst),
                ),
                onItemClick = { index ->
                    sorting = false
                    if (hardestFirst != (index == 1)) {
                        hardestFirst = index == 1
                        preferences?.edit()?.putBoolean("hardestFirst", hardestFirst)?.apply()
                        primary.requestScrollToItem(0)
                        secondary.requestScrollToItem(0)
                    }
                },
            ) {
                MorphSymbol(if (hardestFirst) "arrow-down-wide-narrow" else "arrow-up-narrow-wide", label = appString(R.string.text_rank_order))
            }
        },
    ) {
        if (tabs) item("tabs") {
            MochiSegmentedControl(tab, { tab = it }, persistentListOf(appString(R.string.text_regular_dan), appString(R.string.text_true_dan)), Modifier.fillMaxWidth())
        }
        if (profile.game == Game.CHUNITHM) item("version") {
            MochiListSectionHeader(catalog.versions.badge(profile.game, version))
        }
        if (data == null) item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
        else if (courses.isEmpty()) item { MochiEmptyState(appString(R.string.text_no_dan_data)) }
        else items(courses.size, contentType = { "course" }) { i ->
            val course = courses[i]
            CourseCard(course, category.name) {
                course.tracks.forEachIndexed { j, track ->
                    val source = "dan:$tab:$i:$j"
                    DanTrackRow(track, data, catalog, profile.game, source,
                        expand = {
                            if (canAct()) {
                                choices = it
                                sheet.show()
                            }
                        },
                        open = { id, type -> if (canAct()) showSong("catalog:$id", source, type) })
                }
            }
        }
    }
    MochiSheet(state = sheet, onDismiss = {
        choices = null
        pendingSong?.let { showSong("catalog:$it", null, null) }
        pendingSong = null
    }) {
        val selected = choices
        if (selected != null && data != null) key(selected) {
            MochiLazySheetScaffold(
                header = { MochiSheetHeader(title = selected.title, actions = {
                    MochiBarIconButton({ sheet.hide() }) { Symbol("x", label = appString(R.string.text_close)) }
                }) },
                modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selected.tracks.isEmpty()) item { MochiEmptyState(appString(R.string.text_no_matching_charts_detail)) }
                items(selected.tracks) { track ->
                    DanTrackRow(track, data, catalog, profile.game, null,
                        expand = { choices = it }, open = { id, _ -> pendingSong = id; sheet.hide() })
                }
            }
        }
    }
}

@Composable
private fun CourseCard(course: DanCourse, category: String, rows: @Composable () -> Unit) {
    val name = course.name.ifBlank { category }
    val purple = if (course.life != null) course.tracks.any { it.difficulty in listOf("MASTER", "ULTIMA", "WE") }
        else course.trueDan || name.contains("master", true) || name.any { it in "超檄橙暁晓桃櫻樱紫菫白雪輝辉熊華华爽煌舞霸" }
    val accent = if (purple) Color(0xFFA34EE4) else Color(0xFFE87500)
    Column(Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(), MochiRoundedRectangle(18.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (course.name.isNotBlank()) Text(course.name, style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.background(accent.copy(alpha = 0.11f), MochiRoundedRectangle(14.dp))
                .border(1.dp, accent.copy(alpha = 0.16f), MochiRoundedRectangle(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp))
        CourseRequirements(course)
        if (course.note.isNotBlank()) Text(course.note, style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { rows() }
    }
}

@Composable
private fun CourseRequirements(course: DanCourse) {
    val dark = MochiTheme.colorScheme.isDark
    val life = if (dark) Color(0xFFFF82A2) else Color(0xFFBC315D)
    val heal = if (dark) Color(0xFF68CE90) else Color(0xFF197746)
    val gap = Arrangement.spacedBy(5.dp)
    if (course.life != null) {
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            ScoreBadge(appString(R.string.text_life, course.life), life)
            course.recoveryLabel()?.let { ScoreBadge(it, heal) }
            ScoreBadge(appString(R.string.text_damage, course.damageLabel()), rankTint("S"))
        }
    } else course.requirements?.takeIf { it.isNotBlank() }?.let { raw ->
        val parts = remember(raw) { raw.split('｜').map { it.trim() } }
        Column(verticalArrangement = gap) {
            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                ScoreBadge("Life ${parts.first().replace("❤", "").replace("♥", "").trim()}", life)
                parts.getOrNull(2)?.let { ScoreBadge("Heal $it", heal) }
            }
            parts.getOrNull(1)?.let { loss ->
                val damage = loss.split('/').map { it.trim() }
                FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
                    ScoreBadge("Great ${damage.getOrNull(0) ?: "-0"}", life)
                    ScoreBadge("Good ${damage.getOrNull(1) ?: "-0"}", heal)
                    ScoreBadge("Miss ${damage.getOrNull(2) ?: "-0"}", MochiTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DanTrackRow(
    track: DanTrack, data: DanDetail, catalog: InstalledCatalog, game: Game, source: String?,
    expand: (DanChoices) -> Unit, open: (String, String?) -> Unit,
) {
    val match = remember(track, data.index) { data.index.resolve(track) }
    val song = match?.song
    val pool = data.pools[track.poolId]
    val choices = remember(track, match, pool) {
        when {
            pool != null -> DanChoices(pool.poolTitle(), pool.charts)
            match != null && match.variants.isNotEmpty() -> DanChoices(track.title, match.variants)
            else -> null
        }
    }
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val mai = game == Game.MAIMAI
    val difficulty = remember(track) {
        if (track.isWorldsEnd) "WE" else CatalogChart(track.type.orEmpty(), track.difficulty, null).level()
    }
    val accent = if (pool != null || difficulty.isEmpty()) colors.primary else chartColor(game, difficulty, colors.isDark)
    val shape = MochiRoundedRectangle(15.dp)
    val surface = colors.onSurface.copy(alpha = 0.045f).compositeOver(MochiDefaults.groupedContainer())
    val score = match?.sheetKey?.let { data.scores[it] }
    val model = song?.imageName?.let { catalog.covers[it] }?.model?.collectAsState()?.value
    val chartType = if (!mai) null else if (track.type.equals("dx", true)) "DX" else "标准"
    val action: (() -> Unit)? = when {
        choices != null -> ({ expand(choices) })
        song != null -> ({ open(song.id, chartType) })
        else -> null
    }
    val nav = if (source != null && song != null && choices == null)
        Modifier.mochiNavSource(source, 15.dp, surface) else Modifier
    MochiSurface(Modifier.fillMaxWidth().then(nav).border(1.dp, accent.copy(alpha = 0.12f), shape),
        shape = shape, color = surface, onClick = action) {
        Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Spacer(Modifier.size(4.dp, 44.dp).background(chartBrush(difficulty, accent, false), MochiCapsule))
            Box(Modifier.size(50.dp).clip(MochiRoundedRectangle(12.dp)).background(accent.copy(alpha = .09f)),
                contentAlignment = Alignment.Center) {
                if (model != null) JacketImage(model, null, Modifier.fillMaxSize().sharedJacket(source, 12.dp))
                else Symbol(if (pool != null) "shuffle" else "music", accent, size = 19)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val title = pool?.poolTitle() ?: track.displayTitle ?: track.title
                MochiMarqueeText(title, Modifier.fillMaxWidth().height(21.dp),
                    style = type.body.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold))
                if (pool != null) Text(pool.poolSummary(), style = type.footnote, color = colors.primary)
                else {
                    val label = when {
                        track.isWorldsEnd -> track.level
                        !mai -> track.difficulty
                        difficulty == "Re:M" -> difficulty
                        else -> track.difficulty.lowercase().replaceFirstChar { it.uppercase() }
                    }
                    val level = if (mai) match?.level else track.level.takeUnless { track.isWorldsEnd }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (mai && !track.type.isNullOrBlank()) {
                            if (chartType == "DX") ScoreBadge("DX", rankTint("S"))
                            else ScoreBadge("STD", rankTint("AA"))
                        }
                        val brush = when (difficulty) {
                            "WE" -> Brush.horizontalGradient(worldsEnd)
                            "ULT" -> chartBrush(difficulty, accent, false)
                            else -> null
                        }
                        Text(label, color = if (brush != null) Color.Unspecified else accent,
                            style = type.footnote.copy(brush = brush, fontWeight = FontWeight.Bold, lineHeight = 18.sp),
                            maxLines = 1, minFontScale = .75f)
                        if (!level.isNullOrBlank()) {
                            val info = "Lv.$level" + (track.constant?.let { " ($it)" } ?: "")
                            MochiMarqueeText(info, Modifier.weight(1f).height(18.dp), color = colors.onSurfaceVariant,
                                style = type.footnote.copy(lineHeight = 18.sp))
                        }
                    }
                    track.description?.takeIf { it.isNotBlank() }?.let { ScoreBadge(it, rankTint("AA")) }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (choices == null) {
                    if (score != null) ScoreBadge(score.display(), colors.onSurface)
                    else Text(if (song == null) appString(R.string.text_missing) else appString(R.string.best50_export_no_scores),
                        style = type.footnote.copy(fontSize = 10.sp), color = colors.onSurfaceVariant)
                }
                if (action != null) Symbol("chevron-right", colors.onSurfaceVariant, size = 16)
            }
        }
    }
}
