package org.rhythmeta.rhymes.ui.home

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.best.LocalBestPreferences
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.overpower.overPowerPercent
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal data class HomeTool(val id: String, val icon: String, val title: String, val subtitle: String)

internal fun homeTools(mai: Boolean, ongeki: Boolean = false) = buildList {
    add(HomeTool("scores", "search", appString(R.string.text_scores), appString(R.string.text_browse_all_scores)))
    add(HomeTool("random", "dices", appString(R.string.text_random_song), appString(R.string.text_pick_a_song_with_a_slot_machine)))
    add(HomeTool("recommend", "trending-up", appString(R.string.text_rating_targets), if (mai) appString(R.string.text_constant_analysis) else appString(R.string.text_see_targets_and_potential_gains)))
    add(HomeTool("constants", "grid-2x2", appString(R.string.text_chart_constants),
        if (mai) appString(R.string.text_create_and_share_constant_chart_images) else appString(R.string.text_browse_charts_by_constant)))
    if (!mai) add(HomeTool("overpower", "zap", "OVER POWER", appString(R.string.text_track_all_songs_and_new_songs)))
    add(HomeTool("plate", "list-checks", appString(R.string.text_plate_progress), appString(R.string.text_version_plate_progress)))
    val dan = HomeTool("dan", "medal", appString(R.string.text_dan_course), appString(R.string.text_view_dan_exam_songs_for_each_version))
    if (mai) add(dan)
    add(HomeTool("aliases", "users", appString(R.string.text_community_aliases), appString(R.string.text_review_public_aliases_and_vote_up_down)))
    add(HomeTool("collections", "folder-heart", appString(R.string.text_collections), appString(R.string.text_organize_charts_into_custom_collections)))
    if (!mai) add(dan)
    add(HomeTool("collectibles", "library", appString(R.string.text_collectible_search), appString(if (ongeki) R.string.og_hint else if (mai) R.string.text_find_titles_icons_nameplates_and_more_by else R.string.chuni_collectible_hint)))
}

private fun decodeOrder(raw: String?): List<String> =
    raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

private fun decodeSpans(raw: String?): Map<String, Int> =
    raw?.split(',')?.mapNotNull { entry ->
        val pieces = entry.split(':', limit = 2)
        if (pieces.size != 2) return@mapNotNull null
        val id = pieces[0].trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val span = pieces[1].trim().toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        id to span
    }?.toMap().orEmpty()

private fun encodeSpans(spans: Map<String, Int>): String =
    spans.entries.joinToString(",") { "${it.key}:${it.value}" }

@Composable
internal fun HomePage(
    profile: Profile?, best: Best?, allProfiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean,
    saveProfile: suspend (Profile) -> Unit,
    profiles: () -> Unit,
    openBest: () -> Unit, openAliases: () -> Unit, openCollections: () -> Unit, openRandom: () -> Unit, openPlate: () -> Unit, openConstants: () -> Unit,
    openScores: () -> Unit, openRecommendations: () -> Unit, opReport: OverPowerReport?, openOverPower: () -> Unit,
    openDan: () -> Unit, openCollectibles: () -> Unit, open: (String) -> Unit,
) {
    val game = profile?.game ?: Game.MAIMAI
    val mai = game == Game.MAIMAI
    val container = MochiDefaults.groupedContainer()
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val gridRowHeight = homeToolHeight()
    val defaults = remember(game) {
        homeTools(mai, game == Game.ONGEKI).filter { game != Game.ONGEKI || it.id in setOf("scores", "random", "recommend", "constants", "plate", "aliases", "collections", "collectibles") }
    }
    val store = remember(game) {
        context.getSharedPreferences("home_grid_${game.name.lowercase()}", Context.MODE_PRIVATE)
    }
    val revision = (context.applicationContext as RhymesApplication).preferenceRevision
    var order by remember(game, revision) { mutableStateOf(decodeOrder(store.getString("order", null))) }
    var spans by remember(game, revision) { mutableStateOf(decodeSpans(store.getString("spans", null))) }
    var editing by rememberSaveable(game) { mutableStateOf(false) }
    val orderedTools = remember(defaults, order) {
        val byId = defaults.associateBy { it.id }
        val seen = hashSetOf<String>()
        buildList {
            for (id in order) {
                val tool = byId[id] ?: continue
                if (seen.add(id)) add(tool)
            }
            for (tool in defaults) if (seen.add(tool.id)) add(tool)
        }
    }

    MochiLargeTitleScaffold(
        title = appString(R.string.text_home),
        scrollState = scrollState,
        contentSpacing = 14.dp,
        actions = {
            MochiBarIconButton(onClick = { editing = !editing }) {
                MorphSymbol(if (editing) "check" else "pencil",
                    label = if (editing) appString(R.string.text_done) else appString(R.string.text_arrange_cards))
            }
        },
    ) {
        HomeProfileCard(
            profile = profile,
            best = best,
            profiles = allProfiles,
            activateProfile = activateProfile,
            onOpenProfiles = profiles,
            saveProfile = saveProfile,
        )
        val settings = LocalBestPreferences.current?.settings ?: BestSettings.defaults(game)
        MochiListSection(Modifier.mochiNavSource(Page.BEST.name, 24.dp, container)) {
            MochiListRow(title = appString(R.string.text_view_best, settings.old + settings.recent + if (game == Game.ONGEKI) 50 else 0), onClick = openBest, chevron = true,
                subtitle = if (game == Game.ONGEKI) appString(R.string.text_player_rating_based_on_b_n_p, settings.old, settings.recent, 50) else if (mai) appString(R.string.text_dx_rating_based_on_b_b, settings.old, settings.recent) else appString(R.string.text_player_rating_based_on_b_n, settings.old, settings.recent),
                leading = { Symbol("trophy") })
        }
        MochiEditableGrid(
            items = orderedTools.toImmutableList(),
            key = { it.id },
            onMove = { from, to ->
                if (from != to && from in orderedTools.indices && to in orderedTools.indices) {
                    val next = orderedTools.toMutableList().apply { add(to, removeAt(from)) }
                    order = next.map { it.id }
                    store.edit().putString("order", order.joinToString(",")).apply()
                }
            },
            editing = editing,
            span = { spans[it.id] ?: 1 },
            onSpanChange = { tool, count ->
                val value = count.coerceAtLeast(1)
                if (spans[tool.id] != value) {
                    spans = spans + (tool.id to value)
                    store.edit().putString("spans", encodeSpans(spans)).apply()
                }
            },
            onItemClick = if (editing) null else { tool: HomeTool ->
                when (tool.id) {
                    "aliases" -> openAliases()
                    "collections" -> openCollections()
                    "random" -> openRandom()
                    "plate" -> openPlate()
                    "constants" -> openConstants()
                    "overpower" -> openOverPower()
                    "dan" -> openDan()
                    "collectibles" -> openCollectibles()
                    "scores" -> openScores()
                    "recommend" -> openRecommendations()
                    else -> open(tool.title)
                }
            },
            scrollState = scrollState,
            rowHeight = gridRowHeight,
            actionLabels = MochiGridActionLabels(appString(R.string.text_move_earlier), appString(R.string.text_move_later), appString(R.string.text_widen_by_one_column), appString(R.string.text_narrow_by_one_column)),
        ) { tool, _ ->
            HomeToolCard(tool, opReport,
                modifier = Modifier.fillMaxSize()
                    .then(when (tool.id) {
                        "aliases" -> Modifier.mochiNavSource(Page.ALIASES.name, 24.dp, container)
                        "scores" -> Modifier.mochiNavSource(Page.SCORES.name, 24.dp, container)
                        "recommend" -> Modifier.mochiNavSource(Page.RECOMMEND.name, 24.dp, container)
                        "overpower" -> Modifier.mochiNavSource(Page.OVERPOWER.name, 24.dp, container)
                        "dan" -> Modifier.mochiNavSource(Page.DAN.name, 24.dp, container)
                        "collectibles" -> Modifier.mochiNavSource(Page.COLLECTIBLES.name, 24.dp, container)
                        "plate" -> Modifier.mochiNavSource(Page.PLATE.name, 24.dp, container)
                        "constants" -> Modifier.mochiNavSource(Page.CONSTANTS.name, 24.dp, container)
                        "collections" -> Modifier.mochiNavSource(Page.COLLECTIONS.name, 24.dp, container)
                        "random" -> Modifier.mochiNavSource(Page.RANDOM.name, 24.dp, container)
                        else -> Modifier
                    }),
            )
        }
    }
}

@Composable
internal fun homeToolHeight(): androidx.compose.ui.unit.Dp {
    val type = MochiTheme.textStyles
    return with(LocalDensity.current) {
        val bodyLine = type.body.lineHeight
        val footnoteLine = type.footnote.lineHeight
        if (bodyLine.isSp && footnoteLine.isSp) {
            maxOf(128.dp, 26.dp + 10.dp + bodyLine.toDp() + 2.dp + footnoteLine.toDp() * 2 + 32.dp)
        } else {
            128.dp
        }
    }
}

@Composable
internal fun HomeToolCard(tool: HomeTool, opReport: OverPowerReport?, modifier: Modifier) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Symbol(tool.icon, size = 26)
        Column(
            modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = tool.title,
                style = type.body.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (tool.id == "overpower" && opReport != null && opReport.all.recordedCount > 0)
                    appString(R.string.op_home, overPowerPercent(opReport.all.points.percent)) else tool.subtitle,
                style = type.footnote,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
