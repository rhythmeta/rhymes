package org.rhythmeta.rhymes.ui.collectibles

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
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
import androidx.compose.ui.graphics.rememberGraphicsLayer
import org.rhythmeta.rhymes.ui.song.imageMenuItems
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.*
import kotlinx.collections.immutable.persistentListOf
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.SongCard
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.activeArtworkSource
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.song.jacketMenuItems
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun CollectibleDetailPage(
    entry: Collectible, records: List<Collectible>, catalog: InstalledCatalog?, profile: Profile, history: List<Play>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit, showItem: (Collectible, String?) -> Unit,
    artworkSource: String?, showSong: (String, String, String?) -> Unit, unlisted: (CollectibleSong) -> Unit,
) {
    val context = LocalContext.current
    val toast = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val colors = MochiTheme.colorScheme
    val translation = entry.translations[collectibleLanguage()]
    val description = remember(entry) { entry.descriptionText() }
    val associated = remember(entry, records) { entry.relatedItems(records).groupBy { it.kind } }
    val songs by produceState<List<Pair<CollectibleSong, Pair<CatalogSong, String?>?>>>(emptyList(), entry, catalog, profile.server) {
        value = withContext(Dispatchers.Default) { catalog.collectibleSongs(entry, profile.server) }
    }
    val scores = remember(history, songs, profile.id) {
        if (songs.isEmpty()) emptyMap() else history.filter { !it.historyOnly && it.profileId == profile.id }.groupBy { it.chart }
            .mapValues { (_, plays) -> plays.maxBy { it.result.pointsValue }.result }
    }
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(appString(R.string.text_collectible_details), value))
        toast.show(appString(R.string.text_copied))
    }
    var busy by remember { mutableStateOf(false) }
    val cardPreferences = if (entry.card != null) remember(context) {
        context.getSharedPreferences("ongeki_collectibles", Context.MODE_PRIVATE)
    } else null
    var printMode by remember(cardPreferences) {
        mutableIntStateOf(cardPreferences?.getInt("printMode", 1) ?: 1)
    }
    val cardSheet = rememberMochiSheetState()
    val patches = rememberCardPatches(entry.card?.let { entry.id })
    val settingsKey = "appearance.$printMode"
    val defaults = CardAppearance.defaults(printMode)
    var cardAppearance by remember(cardPreferences, settingsKey) {
        mutableStateOf(CardAppearance(cardPreferences?.getInt(settingsKey, defaults.value) ?: defaults.value))
    }
    // A related card can change the preference while this detail is still on the stack.
    if (cardPreferences != null) DisposableEffect(cardPreferences, settingsKey) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (key == "printMode") printMode = store.getInt(key, 1)
            if (key == settingsKey) cardAppearance = CardAppearance(store.getInt(key, defaults.value))
        }
        cardPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { cardPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val title = entry.isTitle
    val appearance = profile.previewAppearance ?: ChuniPreviewAppearance()
    val previewItem = entry.kind == "ogPlate" || entry.kind == "namePlate" || entry.kind == "characters"
    val field = appString(when (entry.kind) {
        "namePlate", "ogPlate" -> R.string.chuni_preview_plate
        "characters" -> R.string.chuni_preview_character
        "icon" -> R.string.text_icons
        else -> R.string.text_titles
    })
    @Composable
    fun selectionButton(variant: ChuniIllustration? = null) {
        val selected = when {
            previewItem -> appearance.withItem(entry, variant) == appearance
            entry.kind == "trophy" -> profile.trophyId == entry.id && profile.title == entry.name
            title -> profile.title == entry.name
            else -> profile.avatarFile?.startsWith("icon-${entry.id}-") == true
        }
        MochiButton(onClick = {
            busy = true
            scope.launch {
                try {
                    applyCollectible(context, profile.id, entry, variant, save)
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
    val list = rememberLazyListState()
    val settled = rememberMochiNavSettled()
    // Keep the complete card recorded while idle so a back gesture has a layer on frame one.
    val activeArtwork = activeArtworkSource(artworkSource, list, settled.takeIf { entry.card == null })
    RhymesLazyPage(appString(R.string.text_collectible_details), listState = list,
        navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        if (entry.card != null && entry.imageUrl != null) item("card-art") {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                val layer = rememberGraphicsLayer()
                val export = remember(entry.imageUrl, layer) { CardExport(layer) }
                val printed = printMode != 0
                val effective = cardAppearance.forArtwork(layered = patches.isNotEmpty())
                val actions = if (printed || !effective.original) {
                    imageMenuItems(entry.displayName, { export.png(context, entry.id) }) { toast.show(it) }
                } else jacketMenuItems(entry.imageUrl, entry.displayName) { toast.show(it) }
                MochiContextMenu(
                    items = actions,
                    shape = RoundedCornerShape(16.dp), cornerRadius = 16.dp,
                ) {
                    PrintedCard(entry, activeArtwork, printed, foil = printMode == 2, export = export, settings = effective, patches = patches)
                }
            }
        }
        item {
            MochiListSection {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val nameModifier = Modifier.clickable { copy(entry.displayName) }
                    if (title) CollectibleTitle(entry, profile.game, nameModifier)
                    else {
                        if (!entry.textOnly && (entry.card == null || entry.imageUrl == null)) MochiContextMenu(
                            items = jacketMenuItems(entry.imageUrl, entry.displayName) { toast.show(it) },
                            enabled = entry.imageUrl != null, shape = RoundedCornerShape(12.dp), cornerRadius = 12.dp,
                        ) { CollectibleArtwork(entry, activeArtwork, large = true) }
                        if (entry.card != null && entry.imageUrl != null) {
                            MochiSegmentedControl(printMode, { mode ->
                                cardPreferences?.edit()?.putInt("printMode", mode)?.apply()
                            }, persistentListOf(
                                appString(R.string.og_original), appString(R.string.og_standard), appString(R.string.og_foil)
                            ), Modifier.fillMaxWidth())
                            MochiButton({ cardSheet.show() }, Modifier.fillMaxWidth(), style = MochiButtonStyle.Tonal) {
                                Text(appString(R.string.og_customize))
                            }
                        }
                        Text(entry.displayName, modifier = nameModifier, style = MochiTheme.textStyles.navTitle)
                        translation?.name?.takeIf { it.isNotBlank() && it != entry.name }?.let { name ->
                            Text(name, modifier = Modifier.clickable { copy(name) }, color = colors.onSurfaceVariant,
                                style = MochiTheme.textStyles.subhead)
                        }
                    }
                    Text(entry.idLabel, modifier = Modifier.clickable { copy(entry.id.toString()) },
                        color = colors.onSurfaceVariant, style = MochiTheme.textStyles.subhead)
                }
            }
        }
        if (title || entry.kind == "icon" || previewItem) item { selectionButton() }
        entry.card?.let { card ->
            item { CollectibleInfo(appString(R.string.og_power), card.powerText, null, ::copy) }
            item { CollectibleInfo(appString(R.string.og_skill), card.skill.summary, translation?.card?.skill?.summary, ::copy) }
            item { CollectibleInfo(appString(R.string.og_enhanced), card.enhanced.summary, translation?.card?.enhanced?.summary, ::copy) }
        }
        if (entry.voices.isNotEmpty()) item {
            SystemVoices(entry.voices, entry.voiceLabels, toast,
                appString(if (entry.kind == "profileVoice") R.string.og_voice else R.string.chuni_system_voices))
        }
        entry.chuni?.let { extra ->
            extra.illustrator?.takeIf { it.isNotBlank() }?.let { name ->
                item { CollectibleInfo(appString(R.string.chuni_illustrator), name, translation?.illustrator, ::copy) }
            }
            items(extra.variants) { variant ->
                variant.url?.let {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChuniArtwork(it, "Rank ${variant.rank} · ${variant.charaName}", toast)
                        selectionButton(variant)
                    }
                }
            }
            extra.texture?.let { url ->
                item { ChuniArtwork(url, appString(R.string.chuni_texture), toast) }
            }
        }
        if (entry.kind == "partner") item("partner:${entry.id}") { PartnerSection(entry.id, toast) }
        if (title) item { CollectibleInfo(appString(R.string.text_original_text), entry.name, translation?.name, ::copy) }
        if (description.isNotBlank()) item { CollectibleInfo(appString(R.string.text_description), description, entry.descriptionText(translation), ::copy) }
        entry.condition?.takeIf { it.isNotBlank() }?.let { condition ->
            item { CollectibleInfo(appString(R.string.text_how_to_unlock), condition, translation?.condition, ::copy) }
        }
        listOf(
            "characters" to appString(R.string.chuni_related_characters),
            "systemVoice" to appString(R.string.chuni_related_voices),
            "mapIcon" to appString(R.string.chuni_related_map_icons),
            "partner" to appString(R.string.text_related_partners),
            "chara" to appString(R.string.text_related_travel_companions),
        ).forEach { (kind, label) ->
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
        entry.chuni?.takeIf { it.voices.isNotEmpty() }?.let { extra ->
            item { SystemVoices(extra.voices, extra.labels, toast) }
        }
        if (songs.isNotEmpty()) item { MochiListSectionHeader(appString(R.string.text_related_songs)) }
        itemsIndexed(songs) { index, (ref, match) ->
            if (match == null || catalog == null) {
                MochiListSection {
                    MochiListRow(ref.title.ifBlank { "ID ${ref.id}" }, chevron = true, onClick = { unlisted(ref) },
                        subtitle = listOfNotNull(ref.id?.let { "ID $it" }, appString(R.string.text_not_in_the_current_catalog)).joinToString(" · "))
                }
            } else {
                val row = remember(match, profile, catalog) { match.first.asRow(profile, catalog) }
                val from = "collectible-song:${entry.key}:$index"
                SongCard(row, profile.game, scores, from) { showSong(row.source, from, match.second) }
            }
        }
    }
    if (cardPreferences != null) MochiSheet(cardSheet, onDismiss = {}) {
        CardCustomization(printMode, cardAppearance, patches, { value ->
            cardPreferences.edit().putInt(settingsKey, value.value).apply()
        }) { cardSheet.hide() }
    }
    MochiToastHost(toast)
}

private suspend fun applyCollectible(
    context: Context, profileId: String, entry: Collectible, variant: ChuniIllustration?,
    save: suspend ((Library) -> Library) -> Unit,
) {
    if (entry.kind == "ogPlate") {
        requireNotNull(CollectibleImages.resolve(context, requireNotNull(entry.imageUrl)))
        save { library ->
            val owner = library.profiles.first { it.id == profileId }
            require(owner.game == Game.ONGEKI)
            library.edit(owner.copy(previewAppearance = ChuniPreviewAppearance(namePlateId = entry.id)))
        }
        return
    }
    if (entry.kind == "characters" || entry.kind == "namePlate") {
        val selected = ChuniPreviewAppearance().withItem(entry, variant)
        val url = if (entry.kind == "characters") selected.characterUrl else selected.namePlateUrl
        if (url != null) requireNotNull(CollectibleImages.resolve(context, url))
        save { library ->
            val owner = library.profiles.first { it.id == profileId }
            require(owner.game == Game.CHUNITHM)
            val current = owner.previewAppearance ?: ChuniPreviewAppearance()
            library.edit(owner.copy(previewAppearance = current.withItem(entry, variant)))
        }
        return
    }
    if (entry.isTitle) {
        save { library ->
            val owner = library.profiles.first { it.id == profileId }
            library.edit(owner.copy(title = entry.name, trophyId = entry.id.takeIf { entry.kind == "trophy" }))
        }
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
    ref: CollectibleSong, records: List<Collectible>, game: Game, back: () -> Unit, show: (Collectible, String) -> Unit,
) {
    val language = collectibleLanguage()
    val linked by produceState<List<Collectible>>(emptyList(), ref, records) {
        value = withContext(Dispatchers.Default) { ref.linkedItems(records, game == Game.ONGEKI) }
    }
    RhymesLazyPage(appString(R.string.text_song_details), navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 10.dp) {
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
                    if (item.isTitle) CollectibleTitle(item, game) else Text(item.displayName)
                    Text("ID ${item.id}", style = MochiTheme.textStyles.footnote)
                    item.condition?.takeIf { item.kind != "trophy" && it.isNotBlank() }?.let { condition ->
                        Text(condition)
                        item.translations[language]?.condition?.takeIf { it.isNotBlank() && it != condition }?.let {
                            Text(it, color = MochiTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChuniArtwork(url: String, name: String, toast: MochiToastState) {
    MochiListSection(header = name) {
        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            MochiContextMenu(items = jacketMenuItems(url, name) { toast.show(it) },
                shape = RoundedCornerShape(12.dp), cornerRadius = 12.dp) {
                var failed by remember(url) { mutableStateOf(false) }
                if (failed) Text(appString(R.string.text_image_unavailable))
                else CollectibleImage(url, name, Modifier.size(240.dp)) { failed = true }
            }
        }
    }
}
