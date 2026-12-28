package org.rhythmeta.rhymes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ProfileScreen(
    library: Library,
    createRequested: Boolean,
    back: () -> Unit,
    save: suspend ((Library) -> Library) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val avatars = remember(context) { AvatarFiles(context) }
    val scope = rememberCoroutineScope()
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val sheet = rememberMochiSheetState()
    var showEditor by rememberSaveable { mutableStateOf(createRequested) }
    LaunchedEffect(showEditor) { if (showEditor) sheet.show() }

    fun edit(profile: Profile?) {
        editingId = profile?.id
        showEditor = true
    }
    fun commit(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                // Finish the avatar and data update together even if the screen closes.
                withContext(NonCancellable) { operation() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    fun store(draft: Profile, cropped: Bitmap?) {
        val original = library.profiles.find { it.id == draft.id }
        commit {
            val newFile = cropped?.let { avatars.write(it) }
            val updated = draft.copy(avatarFile = newFile ?: draft.avatarFile)
            try {
                save { if (original == null) it.add(updated) else it.edit(updated) }
            } catch (e: Exception) {
                avatars.remove(newFile)
                throw e
            }
            if (original?.avatarFile != updated.avatarFile) avatars.remove(original?.avatarFile)
            sheet.hide()
        }
    }

    val groups = remember(library.profiles) { library.profiles.groupBy { it.game } }
    MochiLazyLargeTitleScaffold("玩家档案",
        navigationIcon = { MochiBackButton(onClick = back) },
        actions = {
            MochiBarIconButton({ edit(null) }, enabled = !busy) { Symbol("plus", label = "新建档案") }
        }) {
        if (library.profiles.isEmpty()) item {
            MochiEmptyState("暂无档案", Modifier.fillMaxWidth().padding(top = 64.dp),
                message = "创建一个用户档案以开始使用",
                icon = { Symbol("users-round", size = 48) },
                action = { MochiButton({ edit(null) }) { Text("创建档案") } })
        }
        for (game in Game.entries) {
            val profiles = groups[game] ?: continue
            mochiListSection(key = game.name, header = games[game.ordinal]) {
                rows(profiles.size, key = { profiles[it].id }) { index ->
                    val profile = profiles[index]
                    val active = profile.id == library.activeId
                    ProfileRow(
                        profile = profile,
                        active = active,
                        activate = { if (!active) commit { save { it.select(profile.id) } } },
                        edit = { edit(profile) },
                        delete = { deletingId = profile.id },
                    )
                }
            }
        }
    }

    val editing = library.profiles.find { it.id == editingId }
    MochiSheet(state = sheet, onDismiss = { showEditor = false; editingId = null }) {
        key(editingId) {
            ProfileEditor(editing, avatars, busy, cancel = { sheet.hide() }, save = ::store)
        }
    }
    val deleting = library.profiles.find { it.id == deletingId }
    MochiDialog(visible = deleting != null, onDismissRequest = { deletingId = null },
        title = "删除档案？",
        message = deleting?.let { "将删除「${it.name}」的档案、头像和全部本地成绩。此操作无法撤销。" },
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { deletingId = null },
            MochiDialogAction("删除", MochiDialogActionRole.Destructive, enabled = !busy) {
                deletingId = null
                if (deleting != null) commit {
                    save { it.delete(deleting.id) }
                    avatars.remove(deleting.avatarFile)
                }
            },
        ))
    MochiDialog(visible = failed, onDismissRequest = { failed = false },
        title = "档案保存失败", message = "请检查可用存储空间后重试。",
        actions = persistentListOf(MochiDialogAction("好") { failed = false }))
}

@Composable
private fun ProfileRow(
    profile: Profile, active: Boolean, activate: () -> Unit, edit: () -> Unit, delete: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val actions = buildList {
        if (!active) {
            add(MochiSwipeAction("删除", colors.error, delete, contentColor = colors.onError))
        }
        add(MochiSwipeAction("编辑", colors.primary, edit, contentColor = colors.onPrimary))
    }
    MochiSwipeRow(
        actions = actions,
        fullSwipe = false,
        dividerInset = MochiListDefaults.RowPadding + profileAvatarSize + MochiListDefaults.LeadingGap,
    ) {
        ProfileListRow(profile, active, activate)
    }
}

private val profileAvatarSize = 48.dp

@Composable
internal fun ProfileListRow(profile: Profile, active: Boolean = false, onClick: () -> Unit) {
    val colors = MochiTheme.colorScheme
    val badgeColor = when (profile.server) {
        Server.JP -> if (colors.isDark) Color(0xFFFF98A5) else Color(0xFFAB2845)
        Server.INTL -> if (colors.isDark) Color(0xFF91BEFF) else Color(0xFF245BAA)
        Server.CN -> if (colors.isDark) Color(0xFFFFB577) else Color(0xFF964509)
    }
    MochiListRow(
        title = profile.name,
        titleTrailing = {
            MochiBadge(
                profile.server.displayName,
                color = badgeColor.copy(alpha = 0.14f),
                contentColor = badgeColor,
            )
        },
        subtitle = listOf(profile.versionLabel(LocalCatalogs.current[profile.game]?.versions ?: VersionIndex.bundled), profile.title)
            .filter { it.isNotBlank() }.joinToString(" · "),
        selected = active,
        checked = active,
        onClick = onClick,
        leadingStyle = MochiListLeadingStyle.Tile,
        leadingSize = profileAvatarSize,
        leading = { PlayerAvatar(profile.avatarFile, profileAvatarSize) },
    )
}
