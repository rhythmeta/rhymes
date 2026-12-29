package org.rhythmeta.rhymes.ui.collectibles

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.TitleRibbon
import org.rhythmeta.rhymes.ui.components.displayName
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val categories get() = collectibleKinds.zip(listOf(appString(R.string.text_titles), appString(R.string.text_icons), appString(R.string.text_nameplates), appString(R.string.text_frames), appString(R.string.text_travel_companions), appString(R.string.text_partners)))
private val tiers get() = listOf(null to appString(R.string.text_all), "Normal" to appString(R.string.text_normal), "Bronze" to appString(R.string.text_bronze), "Silver" to appString(R.string.text_silver), "Gold" to appString(R.string.text_gold), "Rainbow" to appString(R.string.text_rainbow))
internal val Collectible.displayName get() = if (kind == "title" || name.isNotBlank()) name else appString(R.string.text_unnamed)

@Composable
internal fun CollectiblesPage(
    records: List<Collectible>, back: () -> Unit, staticData: () -> Unit, show: (Collectible, String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { context.getSharedPreferences("maimai_collectibles", Context.MODE_PRIVATE) }
    var query by remember {
        mutableStateOf(CollectibleQuery(
            kind = store.getString("kind", null)?.takeIf { it in collectibleKinds } ?: "title",
            text = store.getString("query", null).orEmpty(),
            rarity = store.getString("rarity", null)?.takeIf { value -> tiers.any { it.first == value } },
            byName = store.getBoolean("byName", false), ascending = store.getBoolean("ascending", false),
        ))
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun update(next: CollectibleQuery) {
        if (query == next) return
        query = next
        store.edit().putString("kind", next.kind).putString("query", next.text)
            .putString("rarity", next.rarity).putBoolean("byName", next.byName)
            .putBoolean("ascending", next.ascending).apply()
        scope.launch { list.scrollToItem(0) }
    }
    val requested = query
    val matches by produceState<List<Collectible>?>(null, records, requested) {
        value = withContext(Dispatchers.Default) { requested.filter(records) }
    }
    var sorting by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val options = remember(query.kind) { categories.map { MochiItem(it.second, checked = it.first == query.kind) }.toPersistentList() }
    val colors = MochiTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = query.kind in listOf("title", "plate", "frame")
        val columns = ((maxWidth - 22.dp) / (if (wide) 320.dp else 110.dp)).toInt().coerceAtLeast(1)
        MochiLazyLargeTitleScaffold(appString(R.string.text_collectible_search), listState = list, contentSpacing = 10.dp,
            navigationIcon = { MochiBackButton(onClick = back) },
            actions = {
                MochiBarGroup {
                    MochiBarGroupDropdownItem(sorting, { sorting = it }, persistentListOf(
                        MochiItem("ID", checked = !query.byName), MochiItem(appString(R.string.text_name), checked = query.byName),
                        MochiItem(if (query.ascending) appString(R.string.text_ascending) else appString(R.string.text_descending), divider = true),
                    ), onItemClick = {
                        sorting = false
                        update(if (it == 2) query.copy(ascending = !query.ascending) else query.copy(byName = it == 1))
                    }) { MorphSymbol(if (query.ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = appString(R.string.text_sort)) }
                    MochiBarGroupDropdownItem(choosing, { choosing = it }, options, onItemClick = {
                        choosing = false
                        val kind = categories[it].first
                        update(query.copy(kind = kind, rarity = query.rarity.takeIf { kind == "title" }))
                    }) { Symbol("layers", label = appString(R.string.text_collectible_category)) }
                }
            }, searchBar = {
                MochiSearchBar(query.text, { update(query.copy(text = it)) },
                    placeholder = appString(R.string.text_name_description_unlock_condition_or_id), cancelText = appString(R.string.text_cancel))
            },
        ) {
            if (records.isEmpty()) {
                item { MochiEmptyState(appString(R.string.text_download_or_update_the_maimai_library_first), Modifier.fillMaxWidth().padding(top = 36.dp),
                    action = { MochiButton(onClick = staticData) { Text(appString(R.string.text_game_data)) } }) }
                return@MochiLazyLargeTitleScaffold
            }
            if (query.kind == "title") item("tiers") {
                MochiChipGroup(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    tiers.forEach { (tier, label) ->
                        MochiChip(label, selected = query.rarity == tier, onClick = { update(query.copy(rarity = tier)) })
                    }
                }
            }
            val results = matches ?: return@MochiLazyLargeTitleScaffold
            item("summary") {
                val category = categories.first { it.first == query.kind }.second
                Text(appString(R.string.text_items, category, results.size), color = colors.onSurfaceVariant, style = MochiTheme.textStyles.footnote)
            }
            if (results.isEmpty()) item { MochiEmptyState(appString(R.string.text_no_matching_items)) }
            items((results.size + columns - 1) / columns, contentType = { "collectibleRow" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns) { column ->
                        val item = results.getOrNull(row * columns + column)
                        if (item == null) Spacer(Modifier.weight(1f))
                        else key(item.key) { CollectibleCard(item, "grid", Modifier.weight(1f), show) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectibleCard(
    item: Collectible, origin: String, modifier: Modifier, show: (Collectible, String) -> Unit,
) {
    val from = "collectible:$origin:${item.key}"
    val surface = MochiDefaults.groupedContainer()
    MochiSurface(modifier.mochiNavSource(from, 16.dp, surface), shape = RoundedCornerShape(16.dp),
        color = surface, onClick = { show(item, from) }) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (item.kind == "title") TitleRibbon(item.displayName, item.rare)
            else {
                CollectibleArtwork(item, from)
                Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.subhead)
            }
            Text("ID ${item.id}", style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CollectibleArtwork(item: Collectible, source: String?, large: Boolean = false) {
    val ratio = when (item.kind) {
        "plate" -> 720f / 116f
        "frame" -> 1080f / 452f
        else -> 1f
    }
    val size = if (large && ratio == 1f) Modifier.size(210.dp) else Modifier.fillMaxWidth().aspectRatio(ratio)
    val url = item.imageUrl
    var missing by remember(url) { mutableStateOf(url == null) }
    val artwork = if (missing || source == null) size else size.mochiNavSharedElement(
        "collectible-art:$source", contentScale = ContentScale.Fit,
    )
    Box(artwork, contentAlignment = Alignment.Center) {
        if (url != null) CollectibleImage(url, item.displayName, Modifier.fillMaxSize()) { missing = true }
        if (missing) Text(appString(R.string.text_image_unavailable), style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
    }
}
