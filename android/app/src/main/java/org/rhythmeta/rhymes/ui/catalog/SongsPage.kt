package org.rhythmeta.rhymes.ui.catalog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.collections.immutable.toPersistentList
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.JacketImage
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import org.rhythmeta.rhymes.ui.components.RhymesCompactLazyPage
import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import ui.feice.mochi.theme.MochiTheme

private fun List<SongRow>.byRelease(game: Game?, ascending: Boolean): List<SongRow> {
    val (known, unknown) = partition { it.song?.versionOrder != null }
    val byDate = compareBy<SongRow>({ it.song?.versionOrder }, { it.song?.releaseDate.orEmpty() })
    val comparator = if (game == Game.CHUNITHM) byDate.thenBy { it.title } else byDate
    val ordered = known.sortedWith(if (ascending) comparator else comparator.reversed())
    return if (game == Game.CHUNITHM && ascending) unknown + ordered else ordered + unknown
}

internal fun CatalogSong.asRow(profile: Profile, catalog: InstalledCatalog, latest: String = profile.versionLabel(catalog.versions),
    collectionItem: BackupCollectionItem? = null, actualChart: CatalogChart? = null,
): SongRow {
    val versionLabel = version?.let { catalog.versions.badge(profile.game, it) }
    val summary = listOfNotNull(artist.takeIf { it.isNotBlank() }, versionLabel).joinToString(" · ")
    val constant = if (actualChart == null) charts.mapNotNull { it.constant }.maxOrNull()
        else actualChart.constant ?: actualChart.filterLevel
    return SongRow(title, summary, constant,
        versionLabel != null && versionLabel == latest, imageName?.let { catalog.covers[it] },
        song = this, badge = versionLabel, collectionItem = collectionItem, actualChart = actualChart)
}

@Composable
internal fun SongsPage(
    profile: Profile?, history: List<Play>, staticData: () -> Unit,
    showSong: (String) -> Unit, favorites: Set<String>, profiles: () -> Unit,
    restoreIme: Boolean = false, onRestoreImeHandled: () -> Unit = {},
) {
    val catalog = LocalCatalogs.current[profile?.game]
    val tracks = remember(catalog, profile) {
        if (catalog == null || profile == null) emptyList()
        else {
            val latest = profile.versionLabel(catalog.versions)
            catalog.songs[profile.server].orEmpty().map { it.asRow(profile, catalog, latest) }
        }
    }
    val songs = remember(tracks, history) {
        tracks + history.filter { it.songId == null }.distinctBy { it.chart }.map { it.asRow() }
    }
    SongBrowser(profile, history, staticData, favorites, songs, appString(R.string.text_songs_detail), { showSong(it.source) },
        profiles = profiles, restoreIme = restoreIme, onRestoreImeHandled = onRestoreImeHandled)
}

@Composable
internal fun SongBrowser(
    profile: Profile?, history: List<Play>, staticData: () -> Unit, favorites: Set<String>,
    songs: List<SongRow>, title: String, showSong: (SongRow) -> Unit,
    profiles: () -> Unit = {}, restoreIme: Boolean = false, onRestoreImeHandled: () -> Unit = {},
    back: (() -> Unit)? = null, remove: ((BackupCollectionItem) -> Unit)? = null,
    extraActions: @Composable RowScope.(expanded: Boolean, onExpandedChange: (Boolean) -> Unit) -> Unit = { _, _ -> },
) {
    val catalog = LocalCatalogs.current[profile?.game]
    val inFolder = remove != null
    val bestScores = remember(history) {
        history.filterNot { it.historyOnly }.groupBy { it.chart }.mapValues { (_, plays) -> plays.maxBy { it.result.points() }.result }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(restoreIme) {
        if (!restoreIme) return@LaunchedEffect
        withFrameNanos { }
        searchFocus.requestFocus()
        withFrameNanos { }
        keyboard?.show()
        onRestoreImeHandled()
    }
    val app = LocalContext.current.applicationContext as RhymesApplication
    val communityStore = app.communityAliases
    LaunchedEffect(communityStore) { communityStore.sync() }
    val session by app.cloud.api.session.collectAsState()
    val userId = session?.user?.id
    LaunchedEffect(profile?.game, userId) {
        if (profile != null && profile.game != Game.ONGEKI && userId != null) {
            try {
                communityStore.refreshPersonal(profile.game, userId)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Offline search keeps using the last available aliases.
            }
        }
    }
    val communityAliases = communityStore.searchable(profile?.game ?: Game.MAIMAI, userId)
    val preferences = remember(app, profile?.game, inFolder, app.preferenceRevision) {
        profile?.let { if (inFolder) SongPreferences(app, it.game, collections = true) else app.songPreferences.getValue(it.game) }
    }
    LaunchedEffect(preferences, catalog) {
        if (preferences?.game == Game.MAIMAI) preferences.update(preferences.filter.forCatalog(catalog))
    }
    val filter = preferences?.filter
    val sheet = rememberMochiSheetState()
    val grid = preferences?.grid ?: false
    val sort = preferences?.sort ?: SongSort.TIME
    val ascending = preferences?.ascending ?: false
    var sorting by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val canAct = pageActionGuard(sheet) { sorting || managing || grid != (preferences?.grid ?: false) }
    val openSong: (SongRow) -> Unit = { if (canAct()) showSong(it) }
    val searchIndex = remember(songs, catalog, communityAliases) {
        lazy {
            val ids = buildSet {
                addAll(catalog?.aliases?.keys.orEmpty())
                addAll(communityAliases.keys)
            }
            val aliases = buildMap {
                ids.forEach { id ->
                    val merged = (catalog?.aliases?.get(id).orEmpty() + communityAliases[id].orEmpty())
                        .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
                    if (merged.isNotEmpty()) put(id, merged)
                }
            }
            CatalogSearchIndex(songs.mapNotNull { it.song }, aliases, catalog?.aliasIndex ?: CatalogAliasIndex(emptyList()))
        }
    }
    var results by remember(songs, profile?.id) { mutableStateOf<List<SongRow>?>(null) }
    LaunchedEffect(songs, query, sort, ascending, filter, favorites, profile?.game, searchIndex) {
        val input = query
        results = withContext(Dispatchers.Default) {
            val search = CatalogSearch.prepare(input)
            val filtered = songs.filter { row ->
                val matchesText = if (row.song != null) {
                    search.normalized.isEmpty() || searchIndex.value.matches(row.song, search)
                } else {
                    CatalogSearch.matchesFields(listOf(row.title, row.subtitle), search)
                }
                matchesText && when {
                    filter == null -> true
                    row.song != null -> filter.matches(row.song, favorites, row.actualChart)
                    row.collectionItem != null -> !filter.playableOnly && !filter.hideDeleted &&
                        (!filter.favoritesOnly || row.collectionItem.songId in favorites) &&
                        filter.categories.isEmpty() && filter.versions.isEmpty() &&
                        (filter.types.isEmpty() || row.collectionItem.chartType.lowercase() in filter.types) &&
                        (filter.difficulties.isEmpty() || row.collectionItem.difficulty.lowercase() in filter.difficulties)
                    else -> filter.matchesManual(requireNotNull(row.play))
                }
            }
            when (sort) {
                SongSort.TIME -> filtered.byRelease(profile?.game, ascending)
                SongSort.TITLE -> if (ascending) filtered.sortedBy { it.title.lowercase() }
                    else filtered.sortedByDescending { it.title.lowercase() }
                SongSort.CONSTANT -> if (ascending) filtered.sortedBy { it.constant ?: Double.POSITIVE_INFINITY }
                    else filtered.sortedByDescending { it.constant }
                SongSort.DEFAULT -> if (ascending) filtered else filtered.asReversed()
            }
        }
    }
    val entries = results.orEmpty()
    val colors = MochiTheme.colorScheme
    val listState = rememberLazyListState()
    val zoom = remember(preferences, grid) { SongGridZoom(listState) }
    val columns = zoom.previewColumns ?: preferences?.gridColumns ?: 5
    // Mochi places the title and search bar in a single leading item.
    val firstSong = if (catalog == null) 2 else 1
    val layoutIcon: @Composable () -> Unit = {
        MorphSymbol(if (grid) "list" else "grid-2x2", label = if (grid) appString(R.string.text_list_view) else appString(R.string.text_grid_view))
    }
    val toggleLayout: () -> Unit = { if (canAct()) preferences?.toggleGrid() }
    val controls: @Composable RowScope.() -> Unit = {
        if (inFolder) MochiBarGroupItem(toggleLayout, enabled = preferences != null, content = layoutIcon)
        MochiBarGroupDropdownItem(
            expanded = sorting,
            onExpandedChange = { if (!it || canAct()) sorting = it },
            items = SongSort.entries.map { MochiItem(if (inFolder && it == SongSort.CONSTANT) appString(R.string.best50_export_filter_level) else it.label, checked = sort == it) }
                .toPersistentList().adding(MochiItem(if (ascending) appString(R.string.text_ascending) else appString(R.string.text_descending), divider = true)),
            onItemClick = { index ->
                val option = SongSort.entries.getOrNull(index)
                if (option == null) preferences?.reverseOrder() else preferences?.setOrder(option)
                sorting = false
            },
        ) {
            MorphSymbol(if (ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = appString(R.string.text_sort))
        }
        MochiBarGroupItem({ if (canAct()) sheet.show() }, enabled = profile != null) {
            Symbol("list-filter", if (preferences?.active == true) colors.primary else colors.onSurface, label = appString(R.string.text_filter))
        }
        extraActions(managing) { if (!it || canAct()) managing = it }
    }
    val gestures = if (grid && entries.isNotEmpty()) zoom.gestures(firstSong, entries.size, preferences) else Modifier
    val spacing = if (grid) gridGap(columns) else 8.dp
    val search: @Composable () -> Unit = {
        MochiSearchBar(
            query, { query = it },
            modifier = Modifier.focusRequester(searchFocus),
            placeholder = appString(R.string.text_search_songs_artists_or_aliases), cancelText = appString(R.string.text_cancel),
        )
    }
    val content: LazyListScope.() -> Unit = rows@{
        if (profile == null) {
            item {
                MochiEmptyState(appString(R.string.text_create_a_profile_first_detail),
                    Modifier.fillMaxWidth().padding(top = 52.dp),
                    icon = { Symbol("music", size = 42) },
                    action = { MochiButton(onClick = profiles) { Text(appString(R.string.text_go_to_profiles)) } })
            }
            return@rows
        }
        if (catalog == null) item {
            MochiListSection {
                MochiListRow(appString(R.string.text_download_library, games[profile.game.ordinal]), onClick = { if (canAct()) staticData() },
                    leading = { Symbol("download") }, chevron = true, subtitle = appString(R.string.text_manage_bundles_in_game_data))
            }
        }
        if (results == null) return@rows
        if (inFolder && songs.isEmpty()) item {
            MochiEmptyState(appString(R.string.text_no_charts_yet), Modifier.fillMaxWidth().padding(top = 52.dp),
                message = appString(R.string.text_expand_a_difficulty_in_song_details_and), icon = { Symbol("folder-heart", size = 38) })
        } else if (entries.isEmpty()) item {
            MochiEmptyState(when {
                catalog == null -> appString(R.string.text_library_not_downloaded)
                songs.isEmpty() -> appString(R.string.text_no_songs)
                else -> appString(R.string.text_no_matching_songs)
            },
                Modifier.fillMaxWidth().padding(top = 52.dp),
                message = if (songs.isEmpty()) appString(R.string.text_download_the_library_in_game_data) else if (inFolder && query.isBlank() && filter?.songScope != SongScope.ALL)
                    appString(if (profile?.game == Game.ONGEKI) R.string.show_unplayable else R.string.song_scope_hint) else appString(R.string.text_try_another_title_or_filter),
                icon = { Symbol("music", size = 42) }, action = {
                    MochiButton(onClick = {
                        if (!canAct()) return@MochiButton
                        if (songs.isEmpty()) staticData() else { query = ""; preferences?.reset() }
                    }) { Text(if (songs.isEmpty()) appString(R.string.text_game_data) else appString(R.string.text_clear_filters)) }
                })
        }
        if (grid) items(
            count = (entries.size + columns - 1) / columns,
            contentType = { COVER_ROW },
        ) { index ->
            SongGridRow(entries, index * columns, columns, profile.game, bestScores,
                zoom, openSong, remove)
        } else items(entries, key = { it.source }) { row ->
            SongItemMenu(row, remove) {
                SongCard(row, profile.game, bestScores) { openSong(row) }
            }
        }
    }
    if (inFolder) {
        // Keep the folder name with the search field in the same scrolling header.
        RhymesCompactLazyPage("", modifier = gestures, listState = listState, contentSpacing = spacing,
            navigationIcon = { MochiBackButton(onClick = { if (canAct()) back?.invoke() }) },
            actions = { MochiBarGroup(content = controls) },
            searchBar = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(title, style = MochiTheme.textStyles.largeTitle, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, minFontScale = .7f)
                    search()
                }
            }, content = content)
    } else {
        RhymesLazyPage(title, modifier = gestures, listState = listState, contentSpacing = spacing,
            navigationIcon = { MochiBarIconButton(toggleLayout, enabled = preferences != null, content = layoutIcon) },
            actions = { MochiBarGroup(content = controls) }, searchBar = search, content = content)
    }
    if (preferences != null) {
        MochiSheet(state = sheet, onDismiss = {}) {
            CatalogFilterSheet(catalog, preferences.game, preferences.filter,
                preferences::update, preferences::reset) { sheet.hide() }
        }
    }
}

@Composable
internal fun SongItemMenu(
    row: SongRow, remove: ((BackupCollectionItem) -> Unit)?, modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val item = row.collectionItem
    if (item == null || remove == null) content(modifier)
    else key(item.id) {
        MochiContextMenu(
            modifier = modifier,
            items = listOf(MochiItem(appString(R.string.text_remove_from_collection), icon = { Symbol("trash-2", it) }, onClick = { remove(item) })),
        ) { content(Modifier.fillMaxSize()) }
    }
}

internal class SongRow(
    val title: String, val subtitle: String, val constant: Double?, val isNew: Boolean,
    val jacket: CatalogCover? = null, val song: CatalogSong? = null, val play: Play? = null, val badge: String? = null,
    val collectionItem: BackupCollectionItem? = null, val actualChart: CatalogChart? = null,
) {
    val source = collectionItem?.let { "collection-chart:${it.id}" } ?: song?.let { "catalog:${it.id}" } ?: "manual:${requireNotNull(play).chart}"
}

internal fun Play.asRow() = SongRow(title,
    listOf(appString(R.string.text_manual_entry), chartType, difficulty, if (isNew) appString(R.string.best50_export_new_title) else appString(R.string.best50_export_old_title))
        .filter(String::isNotEmpty).joinToString(" · "), constant, isNew, play = this)

@Composable
internal fun Jacket(row: SongRow, modifier: Modifier) {
    val model = row.jacket?.model?.collectAsState()?.value
    Box(modifier, contentAlignment = Alignment.Center) {
        if (model == null && row.song == null) {
            Text(row.title, modifier = Modifier.padding(4.dp), style = MochiTheme.textStyles.footnote, maxLines = 2)
        } else if (model == null) Symbol("disc-3", size = 28, label = row.title)
        else JacketImage(model, row.title, Modifier.fillMaxSize())
    }
}

internal fun ResultValue.points() = when (this) {
    is ResultValue.Mai -> achievement
    is ResultValue.Chuni -> score.toDouble()
    is ResultValue.Ongeki -> score.toDouble()
}
