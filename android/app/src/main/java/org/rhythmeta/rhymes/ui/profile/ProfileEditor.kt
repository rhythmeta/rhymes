package org.rhythmeta.rhymes.ui.profile

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.PlayerAvatar
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val serverOrder = listOf(Server.JP, Server.INTL, Server.CN)
private val serverNames = serverOrder.map { it.displayName }

@Composable
internal fun ProfileEditor(
    original: Profile?, avatars: AvatarFiles, busy: Boolean,
    cancel: () -> Unit, save: (Profile, Bitmap?) -> Unit,
    importGame: Game? = null,
    importTarget: ImportTarget? = null,
) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(original?.title.orEmpty()) }
    var game by rememberSaveable { mutableStateOf(original?.game ?: importTarget?.game ?: importGame ?: Game.MAIMAI) }
    var server by rememberSaveable { mutableStateOf(original?.server ?: importTarget?.server ?: if (game == Game.ONGEKI) Server.JP else Server.CN) }
    val index = LocalCatalogs.current[game]?.versions ?: VersionIndex.bundled
    var version by rememberSaveable {
        mutableStateOf(original?.gameVersion?.takeIf { it.isNotBlank() }?.let { index.canonical(game, it) })
    }
    var japanese by rememberSaveable { mutableStateOf(original?.showJapaneseVersions ?: false) }
    var japaneseDates by rememberSaveable { mutableStateOf(original?.showJapaneseDates ?: false) }
    val china = server == Server.CN
    var cleared by rememberSaveable { mutableStateOf(false) }
    var cropped by remember { mutableStateOf<Bitmap?>(null) }
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            failed = false
            try {
                source = avatars.decodePhoto(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                loading = false
            }
        }
    }
    val file = original?.avatarFile?.takeUnless { cleared }
    val versions = remember(index, game, server, original) {
        val names = index.serverOptions(game, server)
        val extra = original?.gameVersion?.takeIf { original.game == game && original.server == server && it.isNotBlank() }
            ?.let { index.canonical(game, it) }
        (names + listOfNotNull(extra)).distinct()
    }
    val autoLabel = game.automaticVersionLabel(server, index)
    val versionLabels = remember(index, game, versions, autoLabel) {
        listOf(if (autoLabel.isBlank()) appString(R.string.text_auto) else appString(R.string.text_auto_detail, autoLabel)) + versions.map { index.serverBadge(game, server, it) }
    }
    ProfileSheetLayout(
        title = when {
            importGame != null -> appString(R.string.text_create_profile_and_import_collection)
            original == null -> appString(R.string.text_create_profile)
            else -> appString(R.string.text_edit_profile)
        },
        cancel = cancel,
        busy = busy,
        actions = {
            val colors = MochiTheme.colorScheme
            MochiBarIconButton(
                onClick = {
                    save(Profile(id, name.trim(), game, server, title.trim(), version, file,
                        previewAppearance = if (original == null && game == Game.ONGEKI)
                            ChuniPreviewAppearance(namePlateId = 1) else null,
                        showJapaneseVersions = game == Game.MAIMAI && china && japanese, showJapaneseDates = china && japaneseDates), cropped)
                },
                enabled = name.isNotBlank() && !loading && !busy,
                colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
            ) { Symbol("check", tint = colors.onPrimary, label = appString(R.string.text_save)) }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerAvatar(file, 88.dp, cropped)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MochiButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = !busy && !loading, style = MochiButtonStyle.Tonal) {
                    Text(if (loading) appString(R.string.text_reading) else appString(R.string.text_change_avatar))
                }
                if (file != null || cropped != null) {
                    val red = MochiTheme.colorScheme.error
                    MochiButton(
                        onClick = {
                            cropped = null
                            cleared = true
                            failed = false
                        },
                        enabled = !busy && !loading,
                        style = MochiButtonStyle.Tonal,
                        colors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(
                            container = red.copy(alpha = 0.14f),
                            content = red,
                            pressedContainer = red.copy(alpha = 0.22f),
                            glow = red.copy(alpha = 0.16f),
                        ),
                    ) { Text(appString(R.string.text_remove_avatar)) }
                }
            }
            if (failed) Text(appString(R.string.text_cannot_read_photo_choose_another), color = MochiTheme.colorScheme.error)
        }
        MochiListSection(header = appString(R.string.text_basic_info)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiTextField(name, { name = it.take(32) }, Modifier.fillMaxWidth(), placeholder = appString(R.string.text_name_detail))
                MochiTextField(title, { title = it }, Modifier.fillMaxWidth(), placeholder = appString(R.string.text_titles))
            }
        }
        MochiListSection(header = appString(R.string.text_game_server_and_version)) {
            if (original == null && importGame == null && importTarget?.game == null) {
                val choices = Game.entries.filter { importTarget == null || it != Game.ONGEKI }
                OptionRow(appString(R.string.text_game), "gamepad-2", choices.map { games[it.ordinal] }, choices.indexOf(game)) {
                    if (game != choices[it]) version = null
                    game = choices[it]
                    if (server !in game.servers) server = game.servers.first()
                }
            } else {
                MochiListRow(appString(R.string.text_game), value = games[game.ordinal], leading = { Symbol("gamepad-2") })
            }
            if (importTarget?.server == null && game.servers.size > 1) {
                OptionRow(appString(R.string.text_server), "globe", serverNames, serverOrder.indexOf(server)) {
                    if (game == Game.MAIMAI && (server == Server.CN) != (serverOrder[it] == Server.CN)) version = null
                    server = serverOrder[it]
                }
            } else {
                MochiListRow(appString(R.string.text_server), value = serverNames[serverOrder.indexOf(server)], leading = { Symbol("globe") })
            }
            OptionRow(appString(R.string.text_version), "history", versionLabels, versions.indexOf(version) + 1) {
                version = versions.getOrNull(it - 1)
            }
        }
        if (china) {
            MochiListSection(header = appString(R.string.text_display)) {
                val regions = listOf(Server.CN.displayName, Server.JP.displayName)
                if (game == Game.MAIMAI) {
                    OptionRow(appString(R.string.song_release_region), "layers", regions, if (japanese) 1 else 0) {
                        japanese = it == 1
                    }
                }
                OptionRow(appString(R.string.song_date_region), "calendar-days", regions, if (japaneseDates) 1 else 0) {
                    japaneseDates = it == 1
                }
            }
        }
    }
    source?.let { bitmap ->
        AvatarCropEditor(bitmap, onDismiss = { source = null }, onApply = {
            cropped = it
        })
    }
}

@Composable
internal fun OptionRow(
    label: String, icon: String?, options: List<String>, index: Int,
    subtitle: String? = null, select: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val items = remember(options) { options.map { MochiItem(it) }.toImmutableList() }
    MochiListRow(label, subtitle = subtitle, leading = icon?.let { { Symbol(it) } }, onClick = { expanded = true }, trailing = {
        MochiDropdown(expanded, { expanded = it }, items, {
            expanded = false
            select(it)
        }, selectedIndex = index) {
            Text(options[index], Modifier.widthIn(max = 158.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            Symbol("chevrons-up-down", size = 15)
        }
    })
}

@Composable
internal fun ProfileSheetLayout(
    title: String,
    cancel: () -> Unit,
    busy: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(
                title = title,
                navigationIcon = {
                    MochiBarIconButton(onClick = cancel, enabled = !busy) {
                        Symbol("x", tint = MochiTheme.colorScheme.onSurface, label = appString(R.string.text_cancel))
                    }
                },
                actions = actions,
            )
        },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}
