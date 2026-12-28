package org.rhythmeta.rhymes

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
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun FolderNameDialog(
    visible: Boolean, folders: List<BackupCollection>, busy: Boolean, dismiss: () -> Unit,
    original: BackupCollection? = null, confirmLabel: String = "完成", confirm: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    LaunchedEffect(visible) {
        if (visible) draft = original?.name.orEmpty()
    }
    val name = draft.trim()
    val duplicate = folders.any { it.name == name && it.id != original?.id }
    MochiDialog(
        visible = visible, onDismissRequest = dismiss,
        title = if (original == null) "新建收藏夹" else "重命名收藏夹",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            MochiDialogAction(confirmLabel, enabled = !busy && name.isNotEmpty() && !duplicate) { confirm(name) },
        ),
    ) {
        MochiTextField(draft, { draft = it }, Modifier.fillMaxWidth(), placeholder = "收藏夹名称",
            maxLength = 200, error = if (duplicate) "名称已存在" else null)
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
            toast.show("收藏夹导入成功")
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
    fun importFolder(incoming: String? = null) = perform("收藏夹导入失败，请重试") {
        val text = incoming ?: withContext(Dispatchers.IO) {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        }
        if (text.isNullOrBlank()) {
            toast.show("剪贴板中没有收藏夹链接或分享码")
            return@perform
        }
        val source = try {
            withContext(Dispatchers.Default) { SongCollectionCodec.decode(text) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            toast.show("收藏夹导入失败", "请检查链接或分享码是否完整")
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
            val failure = "收藏夹导入失败，请重试"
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
                ProfileSheetLayout("选择 ${games[source.game.ordinal]} 档案", { profileSheet.hide() }, busy) {
                    MochiListSection(header = "选择后将切换档案并导入「${source.name}」") {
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
    fun share(target: BackupCollection, copy: Boolean) = perform("分享失败，请检查收藏夹大小") {
        val code = withContext(Dispatchers.Default) {
            val charts = grouped[target.id].orEmpty().map { SharedChart(it.songId, it.chartType, it.difficulty) }
            SongCollectionCodec.encode(SharedFolder(game, target.name, charts))
        }
        if (copy) {
            clipboard.setPrimaryClip(ClipData.newPlainText(target.name, code))
            toast.show("已复制分享码")
        } else {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://dash.rhythmeta.org/collection/$code")
            context.startActivity(Intent.createChooser(intent, "分享收藏夹"))
        }
    }
    if (folderId == null) {
        MochiLazyLargeTitleScaffold("收藏夹", navigationIcon = { MochiBackButton(onClick = back) },
            actions = {
                MochiBarIconDropdown(expanded = adding, onExpandedChange = { adding = it && !busy },
                    items = persistentListOf(MochiItem("从剪贴板导入"), MochiItem("新建收藏夹")),
                    onItemClick = {
                        adding = false
                        if (it == 0) importFolder() else edit()
                    }) { Symbol("plus", label = "添加收藏夹") }
            }) {
            if (folders.isEmpty()) item {
                MochiEmptyState("还没有收藏夹", Modifier.fillMaxWidth().padding(top = 48.dp),
                    message = "新建收藏夹后，可在歌曲详情中加入谱面。", icon = { Symbol("folder-heart", size = 42) },
                    action = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MochiButton(onClick = { edit() }, enabled = !busy) { Text("新建收藏夹") }
                            MochiButton(onClick = { importFolder() }, enabled = !busy, style = MochiButtonStyle.Tonal) {
                                Text("从剪贴板导入")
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
                                MochiSwipeAction("删除", colors.error, {
                                    deletionTarget = target
                                    deleting = true
                                }, contentColor = colors.onError),
                                MochiSwipeAction("重命名", colors.primary, { edit(target) },
                                    contentColor = colors.onPrimary),
                            ),
                            leadingActions = listOf(
                                MochiSwipeAction("分享", colors.primary, { share(target, false) },
                                    contentColor = colors.onPrimary),
                                MochiSwipeAction("复制", colors.secondary, { share(target, true) },
                                    contentColor = colors.onSecondary),
                            ),
                            fullSwipe = false,
                            dividerInset = MochiListDefaults.RowPadding + 52.dp + MochiListDefaults.LeadingGap,
                        ) {
                            FolderRow(target, entries, tracks, catalog, profile) { openFolder(target.id) }
                        }
                    }
                }
            }
        }
    } else if (folder != null) {
        var menu by remember { mutableStateOf(false) }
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
                else SongRow(entry.songId, "${entry.chartType.uppercase()} · ${entry.difficulty.uppercase()} · 谱面未找到",
                    null, false, collectionItem = entry)
            }
        }
        SongBrowser(profile, history, staticData, favorites, rows, title = folder.name,
            back = back, remove = ::remove,
            showSong = { row ->
                val item = requireNotNull(row.collectionItem)
                if (row.song == null) remove(item) else openSong(item.songId, row.source, row.actualChart?.type)
            },
            extraActions = {
                MochiBarGroupDropdownItem(expanded = menu, onExpandedChange = { menu = it },
                    items = persistentListOf(MochiItem("分享链接"), MochiItem("复制分享码"), MochiItem("重命名"),
                        MochiItem("删除收藏夹", divider = true)),
                    onItemClick = {
                        menu = false
                        when (it) {
                            0 -> share(folder, false)
                            1 -> share(folder, true)
                            2 -> edit(folder)
                            3 -> remove(null)
                        }
                    }) { Symbol("ellipsis", label = "管理收藏夹") }
            })
    } else LaunchedEffect(folderId) { back() }

    FolderNameDialog(editing, folders, busy, { editing = false }, original = editTarget) { name ->
        val targetId = editTarget?.id
        perform("保存失败，请重试") {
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
        title = if (item == null) "删除收藏夹？" else "移除谱面？",
        message = if (item == null) "将删除「${target?.name}」及其全部收藏，游玩记录会保留。"
            else "${tracks[item.songId]?.title ?: item.songId} · ${item.chartType} · ${item.difficulty}",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { deleting = false },
            MochiDialogAction(if (item == null) "删除" else "移除") {
                deleting = false
                if (target != null) perform("删除失败，请重试") {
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
        title = folder.name, subtitle = "${entries.size} 张谱面",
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
