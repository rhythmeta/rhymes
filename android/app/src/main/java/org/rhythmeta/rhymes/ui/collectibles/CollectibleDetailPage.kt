package org.rhythmeta.rhymes.ui.collectibles

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.SongCard
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.activeArtworkSource
import org.rhythmeta.rhymes.ui.components.TitleRibbon
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.song.jacketMenuItems
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun CollectibleDetailPage(
    entry: Collectible, catalog: InstalledCatalog, profile: Profile, history: List<Play>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, showItem: (Collectible, String?) -> Unit,
    artworkSource: String?, showSong: (String, String, String?) -> Unit, unlisted: (CollectibleSong) -> Unit,
) {
    val context = LocalContext.current
    val toast = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val colors = MochiTheme.colorScheme
    val translation = entry.translations["zh-Hans"]
    val description = remember(entry) { entry.descriptionText() }
    val associated = remember(entry, catalog) { entry.relatedItems(catalog.collectibles).groupBy { it.kind } }
    val refs = remember(entry) { entry.relatedSongs() }
    val songs by produceState<List<Pair<CollectibleSong, Pair<CatalogSong, String?>?>>>(emptyList(), refs, catalog, profile.server) {
        if (refs.isNotEmpty()) value = withContext(Dispatchers.Default) {
            val lookup = CollectibleSongLookup(catalog.songs[profile.server].orEmpty())
            refs.map { it to lookup.resolve(it) }
        }
    }
    val scores = remember(history, refs) {
        if (refs.isEmpty()) emptyMap() else history.filterNot { it.historyOnly }.groupBy { it.chart }
            .mapValues { (_, plays) -> plays.maxBy { it.result.pointsValue }.result }
    }
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(appString(R.string.text_collectible_details), value))
        toast.show(appString(R.string.text_copied))
    }
    var busy by remember { mutableStateOf(false) }
    val title = entry.kind == "title"
    val selected = if (title) profile.title == entry.name else profile.avatarFile?.startsWith("icon-${entry.id}-") == true
    val field = if (title) appString(R.string.text_titles) else appString(R.string.text_icons)
    val list = rememberLazyListState()
    val activeArtwork = activeArtworkSource(artworkSource, list, rememberMochiNavSettled())
    MochiLazyLargeTitleScaffold(appString(R.string.text_collectible_details), listState = list,
        navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        item {
            MochiListSection {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val nameModifier = Modifier.clickable { copy(entry.displayName) }
                    if (title) TitleRibbon(entry.displayName, entry.rare, nameModifier)
                    else {
                        MochiContextMenu(
                            items = jacketMenuItems(entry.imageUrl, entry.displayName) { toast.show(it) },
                            enabled = entry.imageUrl != null, shape = RoundedCornerShape(12.dp), cornerRadius = 12.dp,
                        ) { CollectibleArtwork(entry, activeArtwork, large = true) }
                        Text(entry.displayName, modifier = nameModifier, style = MochiTheme.textStyles.navTitle)
                    }
                    Text("ID ${entry.id}", modifier = Modifier.clickable { copy(entry.id.toString()) },
                        color = colors.onSurfaceVariant, style = MochiTheme.textStyles.subhead)
                }
            }
        }
        if (entry.kind == "partner") item("partner:${entry.id}") { PartnerSection(entry.id, toast) }
        if (title || entry.kind == "icon") item {
            MochiButton(onClick = {
                busy = true
                scope.launch {
                    try {
                        applyCollectible(context, profile.id, entry, save)
                        toast.show(appString(R.string.text_updated, field))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        toast.show(appString(R.string.text_could_not_update, field))
                    } finally {
                        busy = false
                    }
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !selected && !busy) {
                if (busy) MochiActivityIndicator(size = 18.dp)
                Text(if (selected) appString(R.string.text_current, field) else appString(R.string.text_set_as_current, field))
            }
        }
        if (title) item { CollectibleInfo(appString(R.string.text_original_text), entry.name, translation?.name, ::copy) }
        if (description.isNotBlank()) item { CollectibleInfo(appString(R.string.text_description), description, entry.descriptionText(translation), ::copy) }
        entry.condition?.takeIf { it.isNotBlank() }?.let { condition ->
            item { CollectibleInfo(appString(R.string.text_how_to_unlock), condition, translation?.condition, ::copy) }
        }
        listOf("partner" to appString(R.string.text_related_partners), "chara" to appString(R.string.text_related_travel_companions)).forEach { (kind, label) ->
            val related = associated[kind].orEmpty()
            if (related.isNotEmpty()) item {
                MochiListSection(header = label) {
                    val surface = MochiDefaults.groupedContainer()
                    related.forEach { other ->
                        val from = other.imageUrl?.let { "collectible:related:${entry.key}:${other.key}" }
                        MochiListRow(other.displayName, subtitle = "ID ${other.id}", chevron = true,
                            modifier = if (from == null) Modifier else Modifier.mochiNavSource(from, 16.dp, surface),
                            leadingStyle = MochiListLeadingStyle.Tile,
                            leadingSize = if (kind == "partner") 72.dp else 56.dp,
                            leading = { CollectibleArtwork(other, from) },
                            onClick = { showItem(other, from) })
                    }
                }
            }
        }
        if (songs.isNotEmpty()) item { MochiListSectionHeader(appString(R.string.text_related_songs)) }
        itemsIndexed(songs) { index, (ref, match) ->
            if (match == null) {
                MochiListSection {
                    MochiListRow(ref.title.ifBlank { "ID ${ref.id}" }, chevron = true, onClick = { unlisted(ref) },
                        subtitle = listOfNotNull(ref.id?.let { "ID $it" }, appString(R.string.text_not_in_the_current_catalog)).joinToString(" · "))
                }
            } else {
                val row = remember(match, profile, catalog) { match.first.asRow(profile, catalog) }
                val from = "collectible-song:${entry.key}:$index"
                SongCard(row, Game.MAIMAI, scores, from) { showSong(row.source, from, match.second) }
            }
        }
    }
    MochiToastHost(toast)
}

private suspend fun applyCollectible(
    context: Context, profileId: String, entry: Collectible, save: suspend ((Library) -> Library) -> Unit,
) {
    if (entry.kind == "title") {
        save { library -> library.edit(library.profiles.first { it.id == profileId }.copy(title = entry.name)) }
        return
    }
    val artwork = requireNotNull(CollectibleImages.resolve(context, requireNotNull(entry.imageUrl)))
    val request = ImageRequest.Builder(context).data(artwork).allowHardware(false).build()
    val bitmap = requireNotNull(context.imageLoader.execute(request).drawable).toBitmap()
    val avatars = AvatarFiles(context)
    withContext(NonCancellable) {
        val file = avatars.write(bitmap, entry.id)
        var previous: String? = null
        try {
            save { library ->
                val owner = library.profiles.first { it.id == profileId }
                previous = owner.avatarFile
                library.edit(owner.copy(avatarFile = file))
            }
        } catch (error: Exception) {
            avatars.remove(file)
            throw error
        }
        avatars.remove(previous)
    }
}

@Composable
private fun CollectibleInfo(label: String, original: String, translation: String?, copy: (String) -> Unit) {
    MochiListSection(header = label) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(original, modifier = Modifier.fillMaxWidth().clickable { copy(original) })
            if (!translation.isNullOrBlank() && translation != original) {
                Text(translation, modifier = Modifier.fillMaxWidth().clickable { copy(translation) },
                    color = MochiTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun UnlistedSongPage(
    ref: CollectibleSong, records: List<Collectible>, back: () -> Unit, show: (Collectible, String) -> Unit,
) {
    val linked by produceState<List<Collectible>>(emptyList(), ref, records) {
        value = withContext(Dispatchers.Default) { ref.linkedItems(records) }
    }
    MochiLazyLargeTitleScaffold(appString(R.string.text_song_details), navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 10.dp) {
        item {
            MochiListSection {
                MochiListRow(ref.title, subtitle = listOfNotNull(ref.id?.let { "ID $it" }, appString(R.string.text_not_in_the_current_catalog)).joinToString(" · "))
            }
        }
        if (linked.isNotEmpty()) item { MochiListSectionHeader(appString(R.string.text_related_collectibles)) }
        items(linked, key = { it.key }) { item ->
            val from = "unlisted:${item.key}"
            val surface = MochiDefaults.groupedContainer()
            MochiSurface(Modifier.fillMaxWidth().mochiNavSource(from, 16.dp, surface),
                shape = RoundedCornerShape(16.dp), color = surface, onClick = { show(item, from) }) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.kind == "title") TitleRibbon(item.displayName, item.rare) else Text(item.displayName)
                    Text("ID ${item.id}", style = MochiTheme.textStyles.footnote)
                    item.condition?.takeIf { it.isNotBlank() }?.let { condition ->
                        Text(condition)
                        item.translations["zh-Hans"]?.condition?.takeIf { it.isNotBlank() && it != condition }?.let {
                            Text(it, color = MochiTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
