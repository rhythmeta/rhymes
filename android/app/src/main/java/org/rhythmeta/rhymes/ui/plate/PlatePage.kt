package org.rhythmeta.rhymes.ui.plate

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.sharedJacket
import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.core.localization.localizedRequirement
import org.rhythmeta.rhymes.ui.catalog.FilterSwitch
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.collectibles.CollectibleArtwork
import org.rhythmeta.rhymes.ui.collectibles.CollectibleImage
import org.rhythmeta.rhymes.ui.collectibles.CollectibleTitle
import org.rhythmeta.rhymes.ui.components.JacketImage
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.OptionRow
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private data class PlateSelection(
    val version: String?, val goal: PlateGoal, val difficulty: String,
    val remaining: Boolean = false, val ranked: Boolean = true,
)

private data class PlateSection(val level: String, val done: Int, val total: Int, val charts: List<PlateChart>)

private val difficultyLabels get() = mapOf("" to appString(R.string.text_all_difficulties), "BAS" to "BASIC", "ADV" to "ADVANCED",
    "EXP" to "EXPERT", "MAS" to "MASTER", "Re:M" to "Re:MASTER")

@Composable
internal fun PlatePage(
    profile: Profile, catalog: InstalledCatalog?, history: List<Play>, collectibles: List<Collectible>, back: () -> Unit,
    staticData: () -> Unit, showSong: (String, String, String) -> Unit,
) {
    val mai = profile.game == Game.MAIMAI
    val context = LocalContext.current
    val store = remember(profile.id) {
        context.getSharedPreferences("plate_${profile.game}_${profile.id}", Context.MODE_PRIVATE)
    }
    val defaults = PlateSelection(null, PlateGoal.defaultFor(profile.game), if (mai) "MAS" else "")
    var selection by remember(store) {
        val goal = PlateGoal.entries.find { it.name == store.getString("goal", null) } ?: defaults.goal
        mutableStateOf(PlateSelection(store.getString("version", null), goal,
            store.getString("difficulty", null) ?: defaults.difficulty,
            store.getBoolean("remaining", false), store.getBoolean("ranked", true)))
    }
    val groups by produceState<List<PlateGroup>?>(null, catalog, history, profile) {
        value = withContext(Dispatchers.Default) { catalog?.plateGroups(profile, history).orEmpty() }
    }
    val trophies = remember(collectibles) {
        collectibles.asSequence().filter { it.kind == "trophy" && it.image != null }
            .associateBy { it.name.uppercase() }
    }
    val available = groups.orEmpty()
    val group = available.find { it.name == selection.version && (mai || selection.goal in it.goals) }
        ?: available.firstOrNull { mai || selection.goal in it.goals } ?: available.firstOrNull()
    val goal = group?.supportedGoal(selection.goal) ?: defaults.goal
    val difficulty = group?.supportedDifficulty(selection.difficulty) ?: defaults.difficulty
    val current = selection.copy(version = group?.name, goal = goal, difficulty = difficulty)
    val list = rememberLazyListState()
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet)
    fun update(value: PlateSelection) {
        selection = value
        store.edit().putString("version", value.version).putString("goal", value.goal.name)
            .putString("difficulty", value.difficulty).putBoolean("remaining", value.remaining)
            .putBoolean("ranked", value.ranked).apply()
        if (value.copy(ranked = current.ranked) != current) list.requestScrollToItem(0)
    }
    val accent = when (goal) {
        PlateGoal.KIWAMI -> Color(0xFF36BF63)
        PlateGoal.SHO -> Color(0xFFFCA13B)
        PlateGoal.SHIN -> Color(0xFFF7536A)
        PlateGoal.MAIMAI -> Color(0xFFA34EE4)
        PlateGoal.SPIRIT -> Color(0xFF39A66B)
        PlateGoal.TRIBUTE -> Color(0xFFD49A2B)
        PlateGoal.LEGEND -> Color(0xFFE45D7B)
        PlateGoal.ABFB -> Color(0xFFE45D89)
        PlateGoal.AB -> Color(0xFFD49A2B)
        PlateGoal.FB -> Color(0xFF369BBC)
        PlateGoal.FOREVER -> Color(0xFFAA78CC)
    }
    val scope = remember(group, goal, difficulty) { group?.scope(goal, difficulty).orEmpty() }
    val completed = remember(scope, goal) { scope.count { goal.marker(it.best) != null } }
    val sections = remember(scope, difficulty) {
        scope.filter { difficulty.isEmpty() || it.difficulty == difficulty }.groupBy { it.level }
            .entries.sortedByDescending { it.key.replace("+", ".5").toDoubleOrNull() ?: 0.0 }
    }
    val visible = remember(sections, goal, current.remaining) {
        sections.mapNotNull { (level, charts) ->
            val done = charts.count { goal.marker(it.best) != null }
            val shown = if (current.remaining) charts.filter { goal.marker(it.best) == null } else charts
            if (shown.isEmpty()) null else PlateSection(level, done, charts.size, shown)
        }
    }
    RhymesLazyPage(appString(R.string.text_plate_progress), listState = list, contentSpacing = 8.dp,
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        actions = {
            if (group != null) MochiBarIconButton({ if (canAct()) sheet.show() }) {
                Symbol("list-filter", label = appString(R.string.text_filter_plates))
            }
        },
    ) {
        if (catalog == null) item {
            MochiEmptyState(appString(R.string.text_download_the_song_library_first), Modifier.fillMaxWidth().padding(top = 48.dp),
                action = { MochiButton(onClick = { if (canAct()) staticData() }) { Text(appString(R.string.text_game_data)) } })
        } else if (groups == null) item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
        else if (group == null) item { MochiEmptyState(appString(R.string.text_no_charts_on_this_server)) }
        else {
            item("summary") {
                val suffix = if (goal == PlateGoal.KIWAMI) "極" else goal.label
                val image = if (mai) catalog.plateImages[group.prefix + suffix] else null
                // The catalog badge abbreviates PLUS and the first release, unlike the trophy name.
                val trophy = if (profile.game != Game.CHUNITHM) null else trophies[goal.trophyName(group.name).uppercase()]
                val title = when (profile.game) {
                    Game.MAIMAI -> group.prefix + gameLabel(goal.label)
                    Game.CHUNITHM -> goal.trophyName(group.displayName)
                    Game.ONGEKI -> group.prefix
                }
                val range = if (goal == PlateGoal.FOREVER) appString(R.string.text_all_difficulties) else difficultyLabels.getValue(difficulty)
                PlateSummary(title, listOfNotNull(group.displayName.takeIf { profile.game != Game.CHUNITHM }, range, goal.localizedRequirement).joinToString(" · "),
                    image, trophy, group, completed, scope.size, accent)
            }
            if (visible.isEmpty()) item {
                MochiEmptyState(if (sections.isEmpty()) appString(R.string.text_no_charts_at_this_difficulty) else appString(R.string.text_all_charts_in_this_range_complete),
                    Modifier.fillMaxWidth().padding(top = 32.dp))
            }
            visible.forEach { (level, done, total, charts) ->
                item("level-$level") {
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Lv. $level", style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold))
                            Spacer(Modifier.weight(1f))
                            Text(appString(R.string.text_complete, done, total), color = MochiTheme.colorScheme.onSurfaceVariant,
                                style = MochiTheme.textStyles.footnote)
                        }
                        MochiProgressBar(done.toFloat() / total, color = accent,
                            trackColor = accent.copy(alpha = 0.14f), height = 4.dp)
                    }
                }
                items((charts.size + 4) / 5, contentType = { "plateRow" }) { index ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(5) { column ->
                            val chart = charts.getOrNull(index * 5 + column)
                            if (chart == null) Spacer(Modifier.weight(1f))
                            else PlateCover(chart, profile.game, catalog, goal, accent) { source, from, type ->
                                if (canAct()) showSong(source, from, type)
                            }
                        }
                    }
                }
            }
        }
    }
    if (group != null) MochiSheet(state = sheet, onDismiss = {}) {
        MochiSheetScaffold(
            modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
            header = {
                MochiSheetHeader(title = appString(R.string.text_filter_plates), navigationIcon = {
                    MochiBarIconButton({ update(defaults) }) { Symbol("rotate-ccw", label = appString(R.string.text_reset_filters)) }
                }, actions = {
                    MochiBarIconButton({ sheet.hide() }) { Symbol("check", label = appString(R.string.text_done)) }
                })
            }, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
        ) { PlateOptions(available, group, current, profile.game, ::update) }
    }
}

@Composable
private fun PlateOptions(
    groups: List<PlateGroup>, group: PlateGroup, current: PlateSelection, game: Game,
    update: (PlateSelection) -> Unit,
) {
    val mai = game == Game.MAIMAI
    val options = remember(groups, current.goal, current.difficulty, current.ranked) {
        val available = groups.filter { mai || current.goal in it.goals }
        if (current.ranked) {
            available.map { it to it.progress(current.goal, current.difficulty) }
                .sortedByDescending { it.second }.map { it.first }
        } else {
            // Keep the aggregate at the boundary between DX and classic releases.
            val newest = available.asReversed()
            newest.filter { !it.classic } + newest.filter { it.classic }
        }
    }
    fun selectVersion(next: PlateGroup) {
        update(current.copy(version = next.name, goal = next.supportedGoal(current.goal),
            difficulty = next.supportedDifficulty(current.difficulty)))
    }
    MochiListSection(header = appString(R.string.text_quick_filters)) {
        FilterSwitch("eye-off", appString(R.string.text_incomplete_only), current.remaining) { update(current.copy(remaining = it)) }
        OptionRow(appString(R.string.text_version_order), "arrow-down-wide-narrow", listOf(appString(R.string.text_most_complete_first), appString(R.string.text_newest_first)),
            if (current.ranked) 0 else 1) { update(current.copy(ranked = it == 0)) }
    }
    PlateChoices(appString(R.string.text_version), options, group, { if (game == Game.ONGEKI) "${it.prefix} · ${it.displayName}" else it.displayName }, ::selectVersion)
    PlateChoices(appString(R.string.best50_export_filter_difficulty), group.difficulties, current.difficulty, { difficultyLabels.getValue(it) },
        { update(current.copy(difficulty = it)) },
        footer = if (current.goal == PlateGoal.FOREVER) appString(R.string.text_difficulty_only_filters_the_list_below_forever) else null,
        tint = { if (it.isEmpty()) null else chartColor(game, it, false) })
    val goals = if (mai) group.goals else remember(groups) { groups.flatMap { it.goals }.distinct() }
    PlateChoices(appString(if (game == Game.ONGEKI) R.string.plate_metric else R.string.text_plate_type), goals, current.goal, { gameLabel(it.label) }, { goal ->
        val version = if (goal in group.goals) group else groups.first { goal in it.goals }
        update(current.copy(version = version.name, goal = goal))
    }, footer = if (game == Game.ONGEKI) appString(R.string.ongeki_plate_rule) else current.goal.localizedRequirement)
}

@Composable
private fun <T> PlateChoices(
    header: String, options: List<T>, selected: T, label: (T) -> String, select: (T) -> Unit,
    footer: String? = null, tint: (T) -> Color? = { null },
) {
    val defaults = MochiChipDefaults.colors()
    // MochiChipGroup already animates wrapped height. A second animation clips the last row.
    MochiListSection(header = header, footer = footer, animateHeight = false) {
        MochiChipGroup(Modifier.fillMaxWidth(), wrap = true, contentPadding = PaddingValues(14.dp)) {
            options.forEach { option ->
                key(option) {
                    val color = tint(option)
                    MochiChip(label = label(option), selected = option == selected, onClick = { select(option) },
                        colors = if (color == null) defaults else defaults.copy(container = color.copy(alpha = 0.14f),
                            selectedContainer = color, selectedContent = Color.White))
                }
            }
        }
    }
}

private fun PlateGoal.trophyName(version: String) =
    if (this == PlateGoal.FOREVER) "$version $label" else "$label of $version"

@Composable
private fun PlateSummary(
    title: String, subtitle: String, image: String?, trophy: Collectible?, group: PlateGroup, done: Int, total: Int, accent: Color,
) {
    val type = MochiTheme.textStyles
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val fraction = if (total == 0) 0f else done.toFloat() / total
    Column(Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(), MochiRoundedRectangle(20.dp))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = type.navTitle.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold))
                Text(subtitle, style = type.footnote, color = muted)
            }
            Text("${(fraction * 100).toInt()}%", color = accent, style = type.navTitle,
                modifier = Modifier.background(accent.copy(alpha = 0.12f), MochiCapsule)
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
        val specialPlate = group.specialPlate
        if (specialPlate != null) {
            key(specialPlate.key) { CollectibleArtwork(specialPlate, source = null) }
        } else if (group.useRefreshPreview) {
            // Only the top and bottom strips of the 260 × 364 announcement are plate art.
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val preview = painterResource(R.drawable.og_plate_refresh)
                Image(preview, null, Modifier.fillMaxWidth().aspectRatio(260f / 37f),
                    alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                Image(preview, null, Modifier.fillMaxWidth().aspectRatio(260f / 29f),
                    alignment = Alignment.BottomCenter, contentScale = ContentScale.Crop)
            }
        } else if (trophy != null) {
            key(trophy.key) { CollectibleTitle(trophy, Game.CHUNITHM) }
        } else if (image != null) {
            var failed by remember(image) { mutableStateOf(false) }
            if (!failed) CollectibleImage(image, title, modifier = Modifier.fillMaxWidth().aspectRatio(720f / 116f)
                .clip(MochiRoundedRectangle(9.dp))) { failed = true }
        }
        MochiProgressBar(fraction, Modifier.fillMaxWidth(), height = 7.dp, color = accent)
        Row {
            listOf(appString(R.string.text_completed) to done, appString(R.string.text_incomplete) to total - done, appString(R.string.text_total_charts) to total).forEachIndexed { i, (label, number) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(number.toString(), color = if (i == 0) accent else MochiTheme.colorScheme.onSurface,
                        style = type.navTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold))
                    Text(label, style = type.footnote, color = muted)
                }
            }
        }
    }
}

private val unfinishedFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.08f) })

@Composable
private fun RowScope.PlateCover(
    entry: PlateChart, game: Game, catalog: InstalledCatalog, goal: PlateGoal, accent: Color,
    showSong: (String, String, String) -> Unit,
) {
    val song = entry.song
    val completed = goal.marker(entry.best) != null
    val marker = entry.badge(goal)
    val surface = MochiDefaults.groupedContainer()
    val mai = game == Game.MAIMAI
    val radius = if (mai) 10.dp else 9.dp
    val shape = MochiRoundedRectangle(radius)
    val from = remember(entry) { "plate:${entry.chart.key(song.id, game)}" }
    val model = song.imageName?.let { catalog.covers[it] }?.model?.collectAsState()?.value
    val outline = when {
        !mai -> accent
        marker != null -> accent.copy(alpha = 0.75f)
        else -> MochiTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    }
    val width = if (mai) {
        if (marker == null) 1.dp else 2.dp
    } else key(from) {
        animateDpAsState(if (!completed) 0.dp else 2.dp, tween(350), label = "plateBorder").value
    }
    val opacity = if (mai) {
        if (marker == null) 0.62f else 0.92f
    } else if (!completed) 0.55f else 1f
    MochiSurface(
        Modifier.weight(1f).aspectRatio(1f).mochiNavSource(from, radius, surface)
            .sharedJacket(if (model != null) from else null, radius)
            .then(if (width > 0.dp) Modifier.border(width, outline, shape) else Modifier)
            .semantics { contentDescription = "${song.title} ${entry.difficulty} ${marker ?: appString(R.string.text_incomplete)}" },
        shape = shape, color = surface,
        onClick = { showSong("catalog:${song.id}", from, entry.chart.scoreType(game)) },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (model != null) JacketImage(model, null, Modifier.fillMaxSize(),
                colorFilter = if (!completed) unfinishedFilter else null, alpha = opacity)
            else Text(song.title, modifier = Modifier.padding(4.dp), style = MochiTheme.textStyles.footnote, maxLines = 2)
            Spacer(Modifier.align(Alignment.TopStart).padding(5.dp).size(8.dp)
                .background(chartColor(game, entry.difficulty, false), MochiCapsule)
                .border(1.dp, Color.White, MochiCapsule))
            if (marker != null) {
                val gradient = remember(accent) {
                    Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.78f)))
                }
                if (completed) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp).background(gradient))
                val tint = when {
                    mai && marker.startsWith("FC") -> Color(0xFF33BF33)
                    mai && (marker.startsWith("AP") || marker.startsWith("FDX")) -> Color(0xFFFF9900)
                    mai -> Color(0xFFFFD900)
                    marker == "FB" -> Color(0xFF369BBC)
                    marker == "ABFB" -> accent
                    marker == "彩 FC" -> Color(0xFFB47BE1)
                    marker == "铂 FC" -> Color(0xFFB7C4D6)
                    marker == "金 FC" -> Color(0xFFD4A72C)
                    marker.startsWith("SSS") || marker.startsWith("AJ") -> Color(0xFFE2B93B)
                    else -> Color(0xFFFF8F00)
                }
                val panel = tint.copy(alpha = 0.13f).compositeOver(surface.copy(alpha = 1f))
                val ink = if (MochiTheme.colorScheme.isDark) tint
                    else Color(tint.red * 0.6f, tint.green * 0.6f, tint.blue * 0.6f)
                Text(gameLabel(marker), color = ink, maxLines = 1,
                    style = MochiTheme.textStyles.footnote.copy(fontSize = 7.sp, lineHeight = 9.sp,
                        fontWeight = if (mai) FontWeight.Bold else FontWeight.Black),
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .background(panel, RoundedCornerShape(topStart = 5.dp, bottomEnd = radius))
                        .padding(start = 4.dp, end = 5.dp, top = 2.dp, bottom = 2.dp))
            }
        }
    }
}
