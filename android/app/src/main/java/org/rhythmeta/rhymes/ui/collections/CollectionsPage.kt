package org.rhythmeta.rhymes.ui.collections

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.SongBrowser
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.chartColor
import org.rhythmeta.rhymes.ui.catalog.chartHorizontalBrush
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.navigation.pageActionGuard
import org.rhythmeta.rhymes.ui.profile.ProfileEditor
import org.rhythmeta.rhymes.ui.profile.ProfileListRow
import org.rhythmeta.rhymes.ui.profile.ProfileSheetLayout
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun FolderNameDialog(
    visible: Boolean, folders: List<BackupCollection>, busy: Boolean, dismiss: () -> Unit,
    original: BackupCollection? = null, confirmLabel: String = appString(R.string.text_done), confirm: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    LaunchedEffect(visible) {
        if (visible) draft = original?.name.orEmpty()
    }
    val name = draft.trim()
    val duplicate = folders.any { it.name == name && it.id != original?.id }
    MochiDialog(
        visible = visible, onDismissRequest = dismiss,
        title = if (original == null) appString(R.string.text_new_collection) else appString(R.string.text_rename_collection),
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel),
            MochiDialogAction(confirmLabel, enabled = !busy && name.isNotEmpty() && !duplicate) { confirm(name) },
        ),
    ) {
        MochiTextField(draft, { draft = it }, Modifier.fillMaxWidth(), placeholder = appString(R.string.text_collection_name),
            maxLength = 200, error = if (duplicate) appString(R.string.text_name_already_in_use) else null)
    }
}

@Composable
internal fun CollectionsPage(
    profile: Profile, library: Library, catalog: InstalledCatalog?,
    history: List<Play>, favorites: Set<String>, staticData: () -> Unit, folderId: String?,
    toast: MochiToastState, link: String?, consumeLink: () -> Unit, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, openFolder: (String) -> Unit, openSong: (String, String, String?) -> Unit,
) {
    val game = profile.game
    val folders = library.collections[game].orEmpty()
    val (grouped, tracks) = rememberFolderContents(library, profile, catalog)
    val folder = folders.find { it.id == folderId }
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<BackupCollection?>(null) }
    fun edit(target: BackupCollection? = null) {
        editTarget = target
        editing = true
    }
    var adding by remember { mutableStateOf(false) }
    val profileSheet = rememberMochiSheetState()
    var incomingFolder by remember { mutableStateOf<SharedFolder?>(null) }
    var pendingFolder by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingFolder, folders) {
        val id = pendingFolder
        if (id != null && folders.any { it.id == id }) {
            pendingFolder = null
            openFolder(id)
            toast.show(appString(R.string.text_collection_imported))
        }
    }
    var busy by remember { mutableStateOf(false) }
    var deletionTarget by remember { mutableStateOf<BackupCollection?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var removal by remember { mutableStateOf<BackupCollectionItem?>(null) }
    fun perform(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                toast.show(failure)
            } finally { busy = false }
        }
    }
    suspend fun add(source: SharedFolder, prepare: (Library) -> Library = { it }): String {
        val id = UUID.randomUUID().toString()
        save { prepare(it).addFolder(source, id, System.currentTimeMillis()) { UUID.randomUUID().toString() } }
        return id
    }
    fun importFolder(incoming: String? = null) = perform(appString(R.string.text_could_not_import_collection_try_again)) {
        val text = incoming ?: withContext(Dispatchers.IO) {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }
        if (text.isNullOrBlank()) {
            toast.show(appString(R.string.text_no_collection_link_or_share_code_on))
            return@perform
        }
        val source = try {
            withContext(Dispatchers.Default) { SongCollectionCodec.decode(text) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            toast.show(appString(R.string.text_collection_import_failed), appString(R.string.text_check_that_the_link_or_code_is))
            return@perform
        }
        if (source.game != game) {
            incomingFolder = source
            profileSheet.show()
            return@perform
        }
        pendingFolder = add(source)
    }
    LaunchedEffect(link, busy, incomingFolder) {
        if (link != null && !busy && incomingFolder == null) {
            editing = false
            adding = false
            consumeLink()
            importFolder(link)
        }
    }
    MochiSheet(state = profileSheet, onDismiss = { incomingFolder = null }) {
        incomingFolder?.let { source ->
            val targets = remember(source) { library.profiles.filter { it.game == source.game } }
            val failure = appString(R.string.text_could_not_import_collection_try_again)
            if (targets.isEmpty()) {
                val avatars = remember(context) { AvatarFiles(context.applicationContext) }
                ProfileEditor(null, avatars, busy, cancel = { profileSheet.hide() }, importGame = source.game,
                    save = { draft, photo ->
                        perform(failure) {
                            withContext(NonCancellable) {
                                val file = photo?.let { avatars.write(it) }
                                try {
                                    pendingFolder = add(source) { it.add(draft.copy(avatarFile = file)) }
                                } catch (e: Exception) {
                                    avatars.remove(file)
                                    throw e
                                }
                            }
                            profileSheet.hide()
                        }
                    })
            } else {
                ProfileSheetLayout(appString(R.string.text_choose_a_profile, games[source.game.ordinal]), { profileSheet.hide() }, busy) {
                    MochiListSection(header = appString(R.string.text_switch_to_this_profile_and_import, source.name)) {
                        targets.forEach { target ->
                            ProfileListRow(target) {
                                perform(failure) {
                                    pendingFolder = add(source) { data ->
                                        data.select(target.id).also { require(it.active?.game == source.game) }
                                    }
                                    profileSheet.hide()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    fun share(target: BackupCollection, copy: Boolean) = perform(appString(R.string.text_could_not_share_check_collection_size)) {
        val code = withContext(Dispatchers.Default) {
            val charts = grouped[target.id].orEmpty().map { SharedChart(it.songId, it.chartType, it.difficulty) }
            SongCollectionCodec.encode(SharedFolder(game, target.name, charts))
        }
        if (copy) {
            clipboard.setPrimaryClip(ClipData.newPlainText(target.name, code))
            toast.show(appString(R.string.text_share_code_copied))
        } else {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://dash.rhythmeta.org/collection/$code")
            context.startActivity(Intent.createChooser(intent, appString(R.string.text_share_collection)))
        }
    }
    if (folderId == null) {
        val canAct = pageActionGuard(profileSheet) { adding || editing || deleting }
        RhymesLazyPage(appString(R.string.text_collections), navigationIcon = { MochiBackButton(onClick = { if (canAct()) back() }) },
            actions = {
                MochiBarIconDropdown(expanded = adding, onExpandedChange = { if (!it || canAct()) adding = it && !busy },
                    items = persistentListOf(MochiItem(appString(R.string.text_import_from_clipboard)), MochiItem(appString(R.string.text_new_collection))),
                    onItemClick = {
                        adding = false
                        if (it == 0) importFolder() else edit()
                    }) { Symbol("plus", label = appString(R.string.text_add_collection)) }
            }) {
            if (folders.isEmpty()) item {
                MochiEmptyState(appString(R.string.text_no_collections_yet), Modifier.fillMaxWidth().padding(top = 48.dp),
                    message = appString(R.string.text_create_a_collection_then_add_charts_from), icon = { Symbol("folder-heart", size = 42) },
                    action = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MochiButton(onClick = { edit() }, enabled = !busy) { Text(appString(R.string.text_new_collection)) }
                            MochiButton(onClick = { importFolder() }, enabled = !busy, style = MochiButtonStyle.Tonal) {
                                Text(appString(R.string.text_import_from_clipboard))
                            }
                        }
                    })
            } else {
                val ordered = folders.sortedBy { it.sortIndex }
                mochiListSection(key = "collections") {
                    rows(ordered.size, key = { ordered[it].id }) { index ->
                        val target = ordered[index]
                        val entries = grouped[target.id].orEmpty()
                        val colors = MochiTheme.colorScheme
                        MochiSwipeRow(
                            actions = listOf(
                                MochiSwipeAction(appString(R.string.text_delete), colors.error, {
                                    deletionTarget = target
                                    deleting = true
                                }, contentColor = colors.onError),
                                MochiSwipeAction(appString(R.string.text_rename), colors.primary, { edit(target) },
                                    contentColor = colors.onPrimary),
                            ),
                            leadingActions = listOf(
                                MochiSwipeAction(appString(R.string.text_share), colors.primary, { share(target, false) },
                                    contentColor = colors.onPrimary),
                                MochiSwipeAction(appString(R.string.text_copy), colors.secondary, { share(target, true) },
                                    contentColor = colors.onSecondary),
                            ),
                            fullSwipe = false,
                            dividerInset = MochiListDefaults.RowPadding + 52.dp + MochiListDefaults.LeadingGap,
                        ) {
                            FolderRow(target, entries, tracks, catalog, profile) { if (canAct()) openFolder(target.id) }
                        }
                    }
                }
            }
        }
    } else if (folder != null) {
        fun remove(item: BackupCollectionItem?) {
            deletionTarget = folder
            removal = item
            deleting = true
        }
        val entries = grouped[folder.id].orEmpty()
        val rows = remember(entries, tracks, catalog, profile) {
            val latest = catalog?.let { profile.versionLabel(it.versions) }
            entries.map { entry ->
                val song = tracks[entry.songId]
                val chart = song?.charts?.find {
                    it.type.equals(entry.chartType, true) && it.difficulty.equals(entry.difficulty, true)
                }
                if (song != null && catalog != null && latest != null && chart != null)
                    song.asRow(profile, catalog, latest, entry, chart)
                else SongRow(entry.songId, appString(R.string.text_chart_not_found, gameLabel(entry.chartType.uppercase()), entry.difficulty.uppercase()),
                    null, false, collectionItem = entry)
            }
        }
        SongBrowser(profile, history, staticData, favorites, rows, title = folder.name,
            back = back, remove = ::remove,
            showSong = { row ->
                val item = requireNotNull(row.collectionItem)
                if (row.song == null) remove(item) else openSong(item.songId, row.source, row.actualChart?.type)
            },
            extraActions = { menu, setMenu ->
                MochiBarGroupDropdownItem(expanded = menu, onExpandedChange = setMenu,
                    items = persistentListOf(MochiItem(appString(R.string.text_share_link)), MochiItem(appString(R.string.text_copy_share_code)), MochiItem(appString(R.string.text_rename)),
                        MochiItem(appString(R.string.text_delete_collection), divider = true)),
                    onItemClick = {
                        setMenu(false)
                        when (it) {
                            0 -> share(folder, false)
                            1 -> share(folder, true)
                            2 -> edit(folder)
                            3 -> remove(null)
                        }
                    }) { Symbol("ellipsis", label = appString(R.string.text_manage_collections)) }
            })
    } else LaunchedEffect(folderId) { back() }

    FolderNameDialog(editing, folders, busy, { editing = false }, original = editTarget) { name ->
        val targetId = editTarget?.id
        perform(appString(R.string.text_could_not_save_try_again)) {
            if (targetId == null) add(SharedFolder(game, name, emptyList()))
            else save { data ->
                val updated = data.collections[game].orEmpty().map {
                    if (it.id == targetId) it.copy(name = name, updatedAt = System.currentTimeMillis()) else it
                }
                data.copy(collections = data.collections + (game to updated))
            }
        }
    }
    val target = deletionTarget
    val item = removal
    MochiDialog(visible = deleting, onDismissRequest = { deleting = false },
        title = if (item == null) appString(R.string.text_delete_collection_detail) else appString(R.string.text_remove_chart),
        message = if (item == null) appString(R.string.text_and_all_its_entries_will_be_deleted, target?.name)
            else "${tracks[item.songId]?.title ?: item.songId} · ${gameLabel(item.chartType)} · ${item.difficulty}",
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { deleting = false },
            MochiDialogAction(if (item == null) appString(R.string.text_delete) else appString(R.string.text_remove)) {
                deleting = false
                if (target != null) perform(appString(R.string.text_could_not_delete_try_again)) {
                    save { it.removeFromFolder(game, target.id, item?.id, System.currentTimeMillis()) }
                    if (item == null && folderId != null) back()
                }
            }))
}

internal data class FolderContents(
    val grouped: Map<String, List<BackupCollectionItem>>,
    val tracks: Map<String, CatalogSong>,
)

@Composable
internal fun rememberFolderContents(library: Library, profile: Profile, catalog: InstalledCatalog?): FolderContents {
    val all = library.collectionItems[profile.game].orEmpty()
    val grouped = remember(all) {
        all.groupBy { it.collectionId }.mapValues { (_, items) -> items.sortedBy { it.position } }
    }
    val tracks = remember(catalog, profile.server) {
        catalog?.songs?.get(profile.server).orEmpty().associateBy { it.id }
    }
    return remember(grouped, tracks) { FolderContents(grouped, tracks) }
}

@Composable
internal fun FolderRow(
    folder: BackupCollection, entries: List<BackupCollectionItem>, tracks: Map<String, CatalogSong>,
    catalog: InstalledCatalog?, profile: Profile, checked: Boolean? = null, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val previews = remember(entries, tracks, catalog, profile, checked == null) {
        if (catalog == null) emptyList() else entries.asSequence()
            .mapNotNull { entry ->
                val song = tracks[entry.songId] ?: return@mapNotNull null
                if (!song.playable || song.imageName !in catalog.covers) return@mapNotNull null
                val chart = if (profile.game == Game.CHUNITHM && checked == null) song.charts.find {
                    it.type.equals(entry.chartType, true) && it.difficulty.equals(entry.difficulty, true)
                } else null
                song.asRow(profile, catalog, actualChart = chart)
            }
            .distinctBy { it.song?.imageName }
            .take(4).toList()
    }
    MochiListRow(
        title = folder.name, subtitle = appString(R.string.text_charts, entries.size),
        onClick = onClick, enabled = enabled, chevron = checked == null,
        leadingStyle = MochiListLeadingStyle.Tile, leadingSize = 52.dp,
        leading = { FolderPreview(previews) },
        trailing = if (checked == null) null else ({ MochiCheckbox(checked, onCheckedChange = null, enabled = enabled) }),
    )
}

@Composable
private fun FolderJacket(row: SongRow, modifier: Modifier) {
    val level = row.actualChart?.level()
    val frame = if (level == "WE" || level == "ULT") {
        val brush = chartHorizontalBrush(level, chartColor(Game.CHUNITHM, level, dark = false))
        Modifier.border(2.dp, brush, MochiRoundedRectangle(5.dp))
    } else Modifier
    Jacket(row, modifier.then(frame))
}

@Composable
private fun FolderPreview(rows: List<SongRow>) {
    Box(Modifier.size(52.dp).clip(MochiRoundedRectangle(10.dp)), contentAlignment = Alignment.Center) {
        when (rows.size) {
            0 -> Symbol("folder-heart", size = 28)
            1 -> FolderJacket(rows.first(), Modifier.fillMaxSize())
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                // Split two covers vertically, then subdivide each column as more covers appear.
                repeat(2) { column ->
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        FolderJacket(rows[column], Modifier.weight(1f).fillMaxWidth())
                        rows.getOrNull(column + 2)?.let { FolderJacket(it, Modifier.weight(1f).fillMaxWidth()) }
                    }
                }
            }
        }
    }
}
