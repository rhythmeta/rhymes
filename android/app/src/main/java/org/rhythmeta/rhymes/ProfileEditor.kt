package org.rhythmeta.rhymes

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiDefaults
import java.util.UUID

private val serverOrder = listOf(Server.JP, Server.INTL, Server.CN)
private val serverNames = serverOrder.map { it.displayName }

@Composable
internal fun ProfileEditor(
    original: Profile?, avatars: AvatarFiles, busy: Boolean,
    cancel: () -> Unit, save: (Profile, Bitmap?) -> Unit,
    importGame: Game? = null,
) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var title by rememberSaveable { mutableStateOf(original?.title.orEmpty()) }
    var game by rememberSaveable { mutableStateOf(original?.game ?: importGame ?: Game.MAIMAI) }
    var server by rememberSaveable { mutableStateOf(original?.server ?: Server.CN) }
    val index = LocalCatalogs.current[game]?.versions ?: VersionIndex.bundled
    var version by rememberSaveable {
        mutableStateOf(original?.gameVersion?.takeIf { it.isNotBlank() }?.let { index.canonical(game, it) })
    }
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
    val versions = remember(index, game, original) {
        val names = index.options(game)
        val extra = original?.gameVersion?.takeIf { original.game == game && it.isNotBlank() }
            ?.let { index.canonical(game, it) }
        (names + listOfNotNull(extra)).distinct()
    }
    val autoLabel = game.automaticVersionLabel(server, index)
    val versionLabels = remember(index, game, versions, autoLabel) {
        listOf("自动 · $autoLabel") + versions.map { index.badge(game, it) }
    }
    ProfileSheetLayout(
        title = when {
            importGame != null -> "创建档案并导入收藏夹"
            original == null -> "创建档案"
            else -> "编辑档案"
        },
        cancel = cancel,
        busy = busy,
        actions = {
            val colors = MochiTheme.colorScheme
            MochiBarIconButton(
                onClick = { save(Profile(id, name.trim(), game, server, title.trim(), version, file), cropped) },
                enabled = name.isNotBlank() && !loading && !busy,
                colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
            ) { Symbol("check", tint = colors.onPrimary, label = "保存") }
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
                    Text(if (loading) "读取中…" else "更换头像")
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
                    ) { Text("清除头像") }
                }
            }
            if (failed) Text("无法读取照片，请重新选择。", color = MochiTheme.colorScheme.error)
        }
        MochiListSection(header = "基本信息") {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiTextField(name, { name = it.take(32) }, Modifier.fillMaxWidth(), placeholder = "名字")
                MochiTextField(title, { title = it }, Modifier.fillMaxWidth(), placeholder = "称号")
            }
        }
        MochiListSection(header = "游戏、服务器与版本") {
            if (original == null && importGame == null) {
                OptionRow("游戏", "gamepad-2", games, game.ordinal) {
                    if (game != Game.entries[it]) version = null
                    game = Game.entries[it]
                }
            } else {
                MochiListRow("游戏", value = games[game.ordinal], leading = { Symbol("gamepad-2") })
            }
            OptionRow("服务器", "globe", serverNames, serverOrder.indexOf(server)) {
                server = serverOrder[it]
            }
            OptionRow("版本", "history", versionLabels, versions.indexOf(version) + 1) {
                version = versions.getOrNull(it - 1)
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
                        Symbol("x", tint = MochiTheme.colorScheme.onSurface, label = "取消")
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
