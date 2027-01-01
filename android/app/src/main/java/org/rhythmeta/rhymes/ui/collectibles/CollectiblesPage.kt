package org.rhythmeta.rhymes.ui.collectibles

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import org.rhythmeta.rhymes.ui.components.ChuniTitleRibbon
import org.rhythmeta.rhymes.ui.components.displayName
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val maiCategories get() = collectibleKinds.zip(listOf(appString(R.string.text_titles), appString(R.string.text_icons), appString(R.string.text_nameplates), appString(R.string.text_frames), appString(R.string.text_travel_companions), appString(R.string.text_partners)))
private val maiTiers get() = listOf(null to appString(R.string.text_all), "Normal" to appString(R.string.text_normal), "Bronze" to appString(R.string.text_bronze), "Silver" to appString(R.string.text_silver), "Gold" to appString(R.string.text_gold), "Rainbow" to appString(R.string.text_rainbow))
private val chuniCategories get() = chuniCollectibleKinds.zip(listOf(
    R.string.text_titles, R.string.text_nameplates, R.string.chuni_characters, R.string.chuni_accessories,
    R.string.chuni_map_icons, R.string.chuni_system_voices, R.string.chuni_ui_frames,
).map { appString(it) })
private val chuniTiers get() = listOf(
    null to appString(R.string.text_all), "normal" to appString(R.string.text_normal),
    "aj" to "ALL JUSTICE", "character" to appString(R.string.chuni_characters),
    "version" to appString(R.string.chuni_versions), "other" to appString(R.string.text_other),
)
internal val Collectible.displayName get() = if (isTitle || name.isNotBlank()) name else appString(R.string.text_unnamed)

@Composable
internal fun CollectiblesPage(
    records: List<Collectible>, game: Game, chuni: ChuniCollectionState?, back: () -> Unit, staticData: () -> Unit, show: (Collectible, String) -> Unit,
) {
    val context = LocalContext.current
    val categories = when (game) {
        Game.MAIMAI -> maiCategories
        Game.CHUNITHM -> chuniCategories
        Game.ONGEKI -> listOf(
            "card" to R.string.og_cards, "title" to R.string.text_titles, "ogPlate" to R.string.text_nameplates,
            "costume" to R.string.og_costumes, "attachment" to R.string.og_attachments,
            "navVoice" to R.string.chuni_system_voices, "profileVoice" to R.string.og_voice,
        ).map { it.first to appString(it.second) }
    }
    val titleKind = if (chuni != null) "trophy" else "title"
    val store = remember(game) {
        context.getSharedPreferences("${game.name.lowercase()}_collectibles", Context.MODE_PRIVATE)
    }
    val titleTiers = when (game) {
        Game.MAIMAI -> maiTiers
        Game.CHUNITHM -> chuniTiers
        Game.ONGEKI -> maiTiers.filterNot { it.first == "Bronze" }.toMutableList().apply {
            add(3, "Platinum" to appString(R.string.og_platinum))
        }
    }
    val cardTiers = listOf(null to appString(R.string.text_all)) + listOf("N", "R", "SR", "SR+", "SSR").map { it to it }
    val initialKind = store.getString("kind", null)?.takeIf { kind -> categories.any { it.first == kind } } ?: categories.first().first
    var query by remember(store) {
        mutableStateOf(CollectibleQuery(
            kind = initialKind,
            text = store.getString("query", null).orEmpty(),
            rarity = store.getString("rarity", null)?.takeIf { value -> (if (initialKind == "card") cardTiers else titleTiers).any { it.first == value } },
            byName = store.getBoolean("byName", false), ascending = store.getBoolean("ascending", false),
        ))
    }
    val tiers = if (query.kind == "card") cardTiers else titleTiers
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
        val wide = query.kind in listOf(titleKind, "ogPlate", "costume", "profileVoice", "plate", "frame", "namePlate")
        val columns = ((maxWidth - 22.dp) / (if (wide) 320.dp else 110.dp)).toInt().coerceAtLeast(1)
        RhymesLazyPage(appString(R.string.text_collectible_search), listState = list, contentSpacing = 10.dp,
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
                        update(query.copy(kind = kind, rarity = query.rarity.takeIf { kind == query.kind }))
                    }) { Symbol("layers", label = appString(R.string.text_collectible_category)) }
                }
            }, searchBar = {
                MochiSearchBar(query.text, { update(query.copy(text = it)) },
                    placeholder = appString(R.string.text_name_description_unlock_condition_or_id), cancelText = appString(R.string.text_cancel))
            },
        ) {
            if (chuni != null && chuni.failed) item("retry") {
                MochiEmptyState(appString(if (records.size <= 1) R.string.chuni_load_error else R.string.chuni_cached),
                    Modifier.fillMaxWidth(), action = {
                        MochiButton(onClick = chuni::retry) { Text(appString(R.string.text_retry)) }
                    })
            }
            if (records.isEmpty() && chuni != null) {
                if (!chuni.failed) item { MochiProgressBar(modifier = Modifier.fillMaxWidth()) }
                return@RhymesLazyPage
            }
            if (records.isEmpty()) {
                item { MochiEmptyState(appString(if (game == Game.ONGEKI) R.string.og_download else R.string.text_download_or_update_the_maimai_library_first), Modifier.fillMaxWidth().padding(top = 36.dp),
                    action = { MochiButton(onClick = staticData) { Text(appString(R.string.text_game_data)) } }) }
                return@RhymesLazyPage
            }
            if (query.kind == titleKind || query.kind == "card") item("tiers") {
                MochiChipGroup(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    tiers.forEach { (tier, label) ->
                        MochiChip(label, selected = query.rarity == tier, onClick = { update(query.copy(rarity = tier)) })
                    }
                }
            }
            val results = matches ?: return@RhymesLazyPage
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
                        else key(item.key) { CollectibleCard(item, game, "grid", Modifier.weight(1f), show) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectibleCard(
    item: Collectible, game: Game, origin: String, modifier: Modifier, show: (Collectible, String) -> Unit,
) {
    val from = "collectible:$origin:${item.key}"
    val surface = MochiDefaults.groupedContainer()
    MochiSurface(modifier.mochiNavSource(from, 16.dp, surface), shape = RoundedCornerShape(16.dp),
        color = surface, onClick = { show(item, from) }) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (item.isTitle) {
                CollectibleTitle(item, game)
            } else {
                if (!item.textOnly) CollectibleArtwork(item, from)
                Text(item.displayName, maxLines = if (item.textOnly || item.card != null) 2 else 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.subhead)
            }
            Text(item.idLabel, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun Modifier.sharedCollectibleArtwork(source: String?, card: Boolean): Modifier =
    if (source == null) this else mochiNavSharedElement(
        "collectible-art:$source",
        // Both card endpoints have the same texture bounds. Keep the source opaque
        // under the incoming print instead of blending two translucent images.
        contentScale = if (card) ContentScale.Crop else ContentScale.Fit,
    )

@Composable
internal fun CollectibleArtwork(item: Collectible, source: String?, large: Boolean = false, onLoaded: () -> Unit = {}) {
    val ratio = when (item.kind) {
        "card" -> 768f / 1052f
        "ogPlate" -> 1080f / 296f
        "namePlate" -> 576f / 228f
        "plate" -> 720f / 116f
        "frame" -> 1080f / 452f
        else -> 1f
    }
    val size = if (large && ratio == 1f) Modifier.size(210.dp) else Modifier.fillMaxWidth().aspectRatio(ratio)
    val url = item.imageUrl
    var missing by remember(url) { mutableStateOf(url == null) }
    val artwork = if (missing) size else size.sharedCollectibleArtwork(source, item.card != null)
    Box(artwork, contentAlignment = Alignment.Center) {
        if (url != null) CollectibleImage(url, item.displayName, Modifier.fillMaxSize(), onLoaded) { missing = true }
        if (missing) Text(appString(R.string.text_image_unavailable), style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun CollectibleTitle(item: Collectible, game: Game, modifier: Modifier = Modifier) {
    if (game == Game.ONGEKI) {
        OngekiTitleRibbon(item, modifier)
    } else if (item.kind == "title") {
        TitleRibbon(item.displayName, item.rare, modifier)
    } else {
        val image = item.image
        if (image != null && image.startsWith("data:image/png;base64,")) {
            val bytes by produceState<ByteArray?>(null, image) {
                value = withContext(Dispatchers.Default) {
                    item.trophyImageBytes()
                }
            }
            // The lower half of the 608 × 148 trophy texture contains two masks.
            coil.compose.AsyncImage(
                bytes, item.displayName, modifier.fillMaxWidth().aspectRatio(608f / 74f),
                alignment = Alignment.TopCenter, contentScale = ContentScale.Crop,
            )
        } else {
            ChuniTitleRibbon(item.displayName, item.rare, modifier)
        }
    }
}

internal fun Collectible.trophyImageBytes(): ByteArray? {
    val source = image?.takeIf { it.startsWith("data:image/png;base64,") } ?: return null
    return runCatching { android.util.Base64.decode(source.substringAfter(','), android.util.Base64.DEFAULT) }.getOrNull()
}

@Composable
private fun OngekiTitleRibbon(item: Collectible, modifier: Modifier) {
    val background = when (item.rare) {
        "Silver" -> R.drawable.og_title_silver
        "Gold" -> R.drawable.og_title_gold
        "Platinum" -> R.drawable.og_title_platinum
        "Rainbow" -> R.drawable.og_title_rainbow
        else -> R.drawable.og_title_normal
    }
    val height = if (item.rare == "Rainbow") 58f else 60f
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(392f / height), contentAlignment = Alignment.Center) {
        Image(painterResource(background), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        val unit = maxWidth / 392
        val fontSize = with(LocalDensity.current) { (unit * 24).toSp() }
        BasicText(item.name, Modifier.padding(horizontal = unit * 18).basicMarquee(),
            style = TextStyle(color = Color(0xFF222335), fontWeight = FontWeight.Bold, fontSize = fontSize),
            maxLines = 1, softWrap = false)
    }
}
