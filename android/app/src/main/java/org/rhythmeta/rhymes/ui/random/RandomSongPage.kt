package org.rhythmeta.rhymes.ui.random

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.CatalogFilterSheet
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongCard
import org.rhythmeta.rhymes.ui.catalog.SongPreferences
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.points
import org.rhythmeta.rhymes.ui.catalog.songScope
import org.rhythmeta.rhymes.ui.catalog.withScope
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.rememberMochiHaptics

internal class RandomSongSession(private val preferences: SongPreferences) {
    val defaults = RandomSongQuery.defaults(preferences.game)
    var filter by mutableStateOf(defaults.withScope(preferences.randomScope))
        private set

    fun updateFilter(value: CatalogFilters) {
        if (value.songScope != filter.songScope) preferences.randomScope = value.songScope
        filter = value
    }

    var count by mutableIntStateOf(3)
    var resultIds by mutableStateOf(emptyList<String>())
}

private const val ReelSteps = 20

private class Reel(fillers: List<CatalogSong>) {
    val songs = List(ReelSteps) { fillers.random() }
    val position = Animatable(0f)
}

@Composable
internal fun RandomSongPage(
    profile: Profile, session: RandomSongSession, history: List<Play>, favorites: Set<String>,
    back: () -> Unit, showSong: (String, String) -> Unit,
) {
    val game = profile.game
    val catalog = LocalCatalogs.current[game]
    LaunchedEffect(session, catalog) {
        if (game == Game.MAIMAI) session.updateFilter(session.filter.forCatalog(catalog))
    }
    val songs = catalog?.songs?.get(profile.server).orEmpty()
    val byId = remember(songs) { songs.associateBy { it.id } }
    val pool = remember(songs, session.filter, favorites) {
        RandomSongQuery.filter(songs, session.filter, favorites)
    }
    val results = remember(catalog, profile, session.resultIds) {
        if (catalog == null) emptyList() else {
            val version = profile.versionLabel(catalog.versions)
            session.resultIds.mapNotNull { byId[it]?.asRow(profile, catalog, version) }
        }
    }
    val scores = remember(history) {
        history.filterNot { it.historyOnly }.groupBy { it.chart }.mapValues { (_, plays) -> plays.maxBy { it.result.points() }.result }
    }
    val sheet = rememberMochiSheetState()
    val canAct = pageActionGuard(sheet)
    val colors = MochiTheme.colorScheme
    val haptics = rememberMochiHaptics()
    val reduceMotion = mochiReduceMotion()
    var reels by remember(session, catalog) { mutableStateOf<List<Reel>?>(null) }
    val spinning = reels != null
    fun finish() {
        reels = null
        haptics.longPress()
    }
    fun draw() {
        if (!canAct()) return
        if (reels != null) {
            finish()
            return
        }
        val picks = RandomSongQuery.draw(pool, session.count)
        if (picks.isEmpty()) return
        session.resultIds = picks.map { it.id }
        if (reduceMotion) {
            finish()
            return
        }
        // Use downloaded art for the animation when possible. Only the pool determines the outcome.
        val local = songs.filter { catalog?.covers?.get(it.imageName)?.model?.value?.startsWith("/") == true }
        val fillers = local.ifEmpty { songs.shuffled().take(12) }
        reels = List(picks.size) { Reel(fillers) }
    }
    val active = reels
    LaunchedEffect(active) {
        if (active == null) return@LaunchedEffect
        coroutineScope {
            active.forEachIndexed { index, reel ->
                launch {
                    reel.position.animateTo(ReelSteps.toFloat(), tween(2000 + index * 400, easing = FastOutSlowInEasing))
                }
            }
        }
        if (reels === active) finish()
    }
    MochiLazyLargeTitleScaffold(
        title = if (game == Game.MAIMAI) appString(R.string.text_random_song_detail) else appString(R.string.text_random_song),
        navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
        actions = {
            MochiBarIconButton({ if (canAct()) sheet.show() }, enabled = songs.isNotEmpty()) {
                Symbol("list-filter", if (session.filter != session.defaults) colors.primary else colors.onSurface, label = appString(R.string.text_filter))
            }
        },
        contentSpacing = 10.dp,
    ) {
        if (catalog == null || songs.isEmpty()) {
            item {
                MochiEmptyState(if (game == Game.MAIMAI) appString(R.string.text_catalog_data_is_required) else appString(R.string.text_download_the_song_list_first),
                    Modifier.padding(top = 64.dp), icon = { Symbol("music", size = 44) })
            }
            return@MochiLazyLargeTitleScaffold
        }
        item("draw") {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                MochiSegmentedControl(session.count - 3, { index ->
                    if (session.count != index + 3) {
                        reels = null
                        session.resultIds = emptyList()
                        session.count = index + 3
                    }
                }, persistentListOf(appString(R.string.text_value_3_songs), appString(R.string.text_value_4_songs)), Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(), MochiRoundedRectangle(24.dp))
                    .padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(session.count) { index ->
                        SongReel(Modifier.weight(1f), session.count == 4, catalog,
                            active?.getOrNull(index), results.getOrNull(index))
                    }
                }
                MochiButton(onClick = ::draw, enabled = spinning || pool.isNotEmpty(), modifier = Modifier.fillMaxWidth(.78f)) {
                    MorphSymbol(if (spinning) "fast-forward" else "dices", colors.onPrimary, 20)
                    Spacer(Modifier.width(8.dp))
                    MochiBlurText(if (spinning) appString(R.string.text_skip_now) else appString(R.string.text_spin_now), color = colors.onPrimary)
                }
            }
        }
        if (!spinning && results.isNotEmpty()) {
            item("results") { MochiListSectionHeader(appString(R.string.text_results)) }
            results.forEachIndexed { index, row ->
                val from = "random:$index:${row.source}"
                item(from) { SongCard(row, game, scores, source = from) { if (canAct()) showSong(row.source, from) } }
            }
        }
    }
    MochiSheet(state = sheet, onDismiss = {}) {
        CatalogFilterSheet(catalog, game, session.filter, session::updateFilter,
            { session.updateFilter(session.defaults) }) { sheet.hide() }
    }
}

@Composable
private fun SongReel(
    modifier: Modifier, compact: Boolean, catalog: InstalledCatalog, reel: Reel?, result: SongRow?,
) {
    val colors = MochiTheme.colorScheme
    val height = if (compact) 92.dp else 112.dp
    val jacket = Modifier.size(if (compact) 64.dp else 78.dp).clip(MochiRoundedRectangle(12.dp))
    Box(modifier.height(height).clip(MochiRoundedRectangle(15.dp)).background(colors.onSurface.copy(alpha = .045f)),
        contentAlignment = Alignment.Center) {
        if (result == null) {
            Symbol("circle-help", colors.onSurfaceVariant, 28)
            return@Box
        }
        // Keep the winning jacket mounted throughout the spin, including a manual skip.
        Box(Modifier.matchParentSize().graphicsLayer {
            translationY = if (reel == null) 0f else (ReelSteps - reel.position.value) * size.height
        }, contentAlignment = Alignment.Center) {
            Jacket(result, jacket)
        }
        if (reel != null) {
            val first by remember(reel) { derivedStateOf { reel.position.value.toInt() } }
            for (i in first..minOf(first + 3, reel.songs.lastIndex)) key(reel, i) {
                val cover = catalog.covers[reel.songs[i].imageName]
                val model = cover?.model?.collectAsState()?.value
                Box(Modifier.matchParentSize().graphicsLayer {
                    translationY = (i - reel.position.value) * size.height
                }, contentAlignment = Alignment.Center) {
                    if (model == null) Symbol("disc-3", colors.onSurfaceVariant)
                    else AsyncImage(model, null, jacket, contentScale = ContentScale.Crop)
                }
            }
        }
    }
}
