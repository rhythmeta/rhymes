package org.rhythmeta.rhymes.ui.profile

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
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.PlayerAvatar
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

internal suspend fun storeProfile(
    original: Profile?, draft: Profile, cropped: Bitmap?, avatars: AvatarFiles,
    save: suspend ((Library) -> Library) -> Unit,
) {
    val newFile = cropped?.let { avatars.write(it) }
    val updated = draft.copy(avatarFile = newFile ?: draft.avatarFile)
    try {
        save { if (original == null) it.add(updated) else it.edit(updated) }
    } catch (e: Exception) {
        avatars.remove(newFile)
        throw e
    }
    if (original?.avatarFile != updated.avatarFile) avatars.remove(original?.avatarFile)
}

@Composable
internal fun ProfileScreen(
    library: Library,
    createRequested: Boolean,
    importTarget: ImportTarget? = null,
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
    var initialTarget by rememberSaveable { mutableStateOf(importTarget) }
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
            storeProfile(original, draft, cropped, avatars, save)
            sheet.hide()
        }
    }

    val groups = remember(library.profiles) { library.profiles.groupBy { it.game } }
    MochiLazyLargeTitleScaffold(appString(R.string.text_profiles_detail),
        navigationIcon = { MochiBackButton(onClick = back) },
        actions = {
            MochiBarIconButton({ edit(null) }, enabled = !busy) { Symbol("plus", label = appString(R.string.text_new_profile)) }
        }) {
        if (library.profiles.isEmpty()) item {
            MochiEmptyState(appString(R.string.text_no_profiles), Modifier.fillMaxWidth().padding(top = 64.dp),
                message = appString(R.string.text_create_a_profile_to_get_started),
                icon = { Symbol("users-round", size = 48) },
                action = { MochiButton({ edit(null) }) { Text(appString(R.string.text_create_profile)) } })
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
    MochiSheet(state = sheet, onDismiss = { showEditor = false; editingId = null; initialTarget = null }) {
        key(editingId) {
            ProfileEditor(editing, avatars, busy, cancel = { sheet.hide() }, save = ::store, importTarget = initialTarget)
        }
    }
    val deleting = library.profiles.find { it.id == deletingId }
    MochiDialog(visible = deleting != null, onDismissRequest = { deletingId = null },
        title = appString(R.string.text_delete_profile),
        message = deleting?.let { appString(R.string.text_this_permanently_deletes_the_profile_avatar_and, it.name) },
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { deletingId = null },
            MochiDialogAction(appString(R.string.text_delete), MochiDialogActionRole.Destructive, enabled = !busy) {
                deletingId = null
                if (deleting != null) commit {
                    save { it.delete(deleting.id) }
                    avatars.remove(deleting.avatarFile)
                }
            },
        ))
    MochiDialog(visible = failed, onDismissRequest = { failed = false },
        title = appString(R.string.text_could_not_save_profile), message = appString(R.string.text_check_available_storage_and_retry),
        actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { failed = false }))
}

@Composable
private fun ProfileRow(
    profile: Profile, active: Boolean, activate: () -> Unit, edit: () -> Unit, delete: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val actions = buildList {
        if (!active) {
            add(MochiSwipeAction(appString(R.string.text_delete), colors.error, delete, contentColor = colors.onError))
        }
        add(MochiSwipeAction(appString(R.string.text_edit), colors.primary, edit, contentColor = colors.onPrimary))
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
