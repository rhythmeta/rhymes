package org.rhythmeta.rhymes

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

class RhymesApplication : Application() {
    internal val sgwcmaid by lazy { SgwcmaidImport(this, AndroidSecretStore(this), BuildConfig.SGWCMAID_CONFIG) }
    internal val sdga by lazy { SdgaImport(this, AndroidSecretStore(this), BuildConfig.SDGA_CONFIG) }
    internal val egress by lazy { EgressIpService(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }) }
    internal val otogame by lazy { OtogameClient() }
    internal val wahlapClient by lazy { WahlapClient() }
    internal val imports by lazy {
        val secrets = AndroidSecretStore(this)
        ScoreSource.entries.associateWith { ImportSession(ScoreImport(it, secrets)) }
    }
    internal val ratingWidgets by lazy { RatingWidgets(this) }
    internal val cloud by lazy { CloudAccount(this) }
    internal val communityAliases by lazy { CommunityAliases(this) }
    internal val songPreferences by lazy { Game.entries.associateWith { SongPreferences(this, it) } }
    internal val scanFiles by lazy { ScanFiles(noBackupFilesDir.resolve("scanner")) }
    val updates by lazy { CatalogUpdates(noBackupFilesDir.resolve("catalog").path) }
}

internal val LocalCatalogs = compositionLocalOf<Map<Game, InstalledCatalog>> { emptyMap() }

@Composable
internal fun StaticDataPage(updates: CatalogUpdates, back: () -> Unit, scan: Boolean = false) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if (scan) 1 else 0) }
    val context = LocalContext.current
    val activity = LocalActivity.current as MainActivity
    fun download(action: () -> Unit) {
        action()
        CatalogService.start(context)
    }
    val mai by updates.status(Game.MAIMAI).collectAsState()
    val chuni by updates.status(Game.CHUNITHM).collectAsState()
    val states = listOf(mai, chuni)
    val checking = states.any { it.stage == UpdateStage.CHECKING || it.stage == UpdateStage.RESTORING }
    val busy = states.any { it.busy }
    val pending = states.filter { it.stage != UpdateStage.READY }
    val size = pending.takeIf { it.isNotEmpty() && it.all { state -> state.remote?.bytes != null } }
        ?.sumOf { it.remote?.bytes ?: 0L }
    LaunchedEffect(updates, tab) {
        if (tab != 0) return@LaunchedEffect
        activity.requestDownloadNotifications()
        updates.checkAll()
    }

    // Mochi calls onRefresh at the pull threshold, while the gesture is still active.
    val touching = remember { MutableStateFlow(false) }
    MochiLargeTitleScaffold(
        modifier = Modifier.pointerInput(touching) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        touching.value = event.changes.any { it.pressed }
                    }
                }
            } finally {
                touching.value = false
            }
        },
        title = "静态数据",
        navigationIcon = { MochiBackButton(onClick = back) },
        onRefresh = if (busy || tab != 0) null else {
            {
                touching.first { !it }
                updates.checkAll()
            }
        },
        contentSpacing = 16.dp,
    ) {
        MochiSegmentedControl(tab, { tab = it }, persistentListOf("曲库", "扫描"), Modifier.fillMaxWidth())
        if (tab == 1) {
            ScanResources((context.applicationContext as RhymesApplication).scanFiles)
            return@MochiLargeTitleScaffold
        }
        Action(when {
            checking -> "正在检查版本…"
            busy -> "正在更新 · ${states.count { it.stage == UpdateStage.READY }} / 2 已就绪"
            pending.isEmpty() -> "全部已是最新"
            size != null -> "全部更新  ·  ${size.fileSize()}"
            else -> "全部更新"
        }, enabled = !busy && pending.isNotEmpty(), click = { download(updates::updateAll) })
        if (!activity.notificationsEnabled) {
            MochiListSection {
                MochiListRow("开启下载通知", subtitle = "前往系统设置，允许在通知栏显示下载进度",
                    chevron = true, onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    })
            }
        }
        Game.entries.forEach { game ->
            BundleSection(game, states[game.ordinal], updates, ::download)
        }
    }
}

@Composable
private fun BundleSection(game: Game, status: BundleStatus, updates: CatalogUpdates, download: (() -> Unit) -> Unit) {
    val covers by updates.covers(game).collectAsState()
    val title = games[game.ordinal]
    val local = status.installed
    val remote = status.remote
    val stage = status.stage
    val message = when (stage) {
        UpdateStage.RESTORING -> "正在读取本地曲库"
        UpdateStage.IDLE -> "等待检查"
        UpdateStage.CHECKING -> "正在检查版本"
        UpdateStage.AVAILABLE -> if (local == null) "可下载" else "发现新版本"
        UpdateStage.DOWNLOADING -> "正在下载"
        UpdateStage.VERIFYING -> "正在校验和解析曲库"
        UpdateStage.APPLYING -> "正在应用更新"
        UpdateStage.READY -> "已是最新"
        UpdateStage.CANCELLED -> "已取消下载"
        UpdateStage.FAILED -> status.error ?: "更新失败"
    }
    val action = when {
        stage == UpdateStage.FAILED || stage == UpdateStage.CANCELLED -> "重试"
        stage == UpdateStage.READY -> "重新下载"
        local == null -> "下载"
        else -> "更新"
    }
    val downloading = stage == UpdateStage.DOWNLOADING
    val buttonState = when {
        downloading && status.progress != null -> MochiDownloadState.Loading(requireNotNull(status.progress))
        status.busy -> MochiDownloadState.Waiting
        else -> MochiDownloadState.Idle
    }
    MochiListSection {
        MochiListRow(
            title = title,
            subtitle = message,
            trailing = {
                MochiDownloadButton(
                    state = buttonState, label = action,
                    modifier = Modifier.semantics { contentDescription = if (downloading) "取消下载 $title" else "$action $title" },
                    enabled = !status.busy || downloading,
                    onClick = {
                        if (downloading) updates.cancel(game)
                        else download { updates.update(game, reinstall = stage == UpdateStage.READY) }
                    },
                )
            },
        )
        if (downloading || stage == UpdateStage.VERIFYING || stage == UpdateStage.APPLYING) {
            val bytes = listOfNotNull(status.downloaded.fileSize(), status.total?.fileSize()).joinToString(" / ")
            TransferRow(bytes, if (downloading) status.bytesPerSecond.speed() else null,
                if (downloading) status.progress else null)
        }
        MochiListRow("本地 Bundle", subtitle = local?.manifest?.version ?: "未安装")
        val count = "${covers.saved} / ${covers.total} 张"
        if (covers.active) {
            TransferRow("本地封面  $count", covers.bytesPerSecond.speed(), covers.fraction)
        } else {
            MochiListRow("本地封面", subtitle = if (local == null) "未安装" else count,
                trailing = {
                    if (covers.failed > 0) {
                        MochiDownloadButton(state = MochiDownloadState.Idle, label = "重试", enabled = !status.busy,
                            onClick = { download { updates.retryCovers(game) } })
                    }
                })
        }
        if (remote != null) {
            MochiListRow("最新 Bundle", subtitle = remote.version, value = remote.bytes?.fileSize())
        }
    }
}

@Composable
private fun TransferRow(detail: String, speed: String?, progress: Float?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val style = MochiTheme.textStyles.subhead.copy(fontFeatureSettings = "tnum")
            Text(detail, modifier = Modifier.weight(1f), style = style)
            if (speed != null) Text(speed, style = style, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        if (progress == null) MochiProgressBar(modifier = Modifier.fillMaxWidth())
        else MochiProgressBar(progress, Modifier.fillMaxWidth())
    }
}

internal fun Long.speed(): String = if (this < 1_000) "$this B/s" else "${fileSize()}/s"

private fun Long.fileSize(): String = if (this >= 1_000_000)
    "%.2f MB".format(Locale.ROOT, this / 1_000_000.0) else "${this / 1_000} KB"

@Composable
private fun ScanResources(files: ScanFiles) {
    val states by files.states.collectAsState()
    val busy = states.values.any { it.progress != null } || states.size < ScanPack.entries.size
    if (states.size == ScanPack.entries.size && ScanPack.Runtime.assets.isNotEmpty()) {
        Game.entries.forEach { game ->
            val missing = requiredPacks(game).filter { states[it]?.ready != true }
            if (missing.isNotEmpty()) {
                Action("下载 ${games[game.ordinal]} 所需资源 · ${missing.sumOf { it.bytes }.fileSize()}", enabled = !busy) {
                    missing.forEach { files.change(it) }
                }
            }
        }
    }
    val colors = MochiTheme.colorScheme
    var deletionTarget by remember { mutableStateOf<ScanPack?>(null) }
    var confirming by remember { mutableStateOf(false) }
    val groups = remember {
        listOf(
            "依赖" to listOf(ScanPack.Runtime),
            "模型" to listOf(ScanPack.Ocr, ScanPack.Mai, ScanPack.Chuni),
        )
    }
    groups.forEach { (title, packs) ->
        MochiListSection(header = title) {
            packs.forEach { pack ->
                val status = states[pack]
                val percent = status?.progress
                if (status?.ready == true) {
                    val subtitle = "已安装 · ${pack.assets.sumOf { it.size.toLong() }.fileSize()}"
                    if (busy) {
                        MochiListRow(pack.label, subtitle = subtitle)
                    } else {
                        MochiSwipeRow(
                            actions = listOf(MochiSwipeAction("删除", colors.error, {
                                deletionTarget = pack
                                confirming = true
                            }, contentColor = colors.onError)),
                            fullSwipe = false,
                            dividerInset = MochiListDefaults.RowPadding,
                        ) {
                            MochiListRow(pack.label, subtitle = subtitle)
                        }
                    }
                } else {
                    MochiListRow(pack.label, subtitle = when {
                        status == null -> "正在校验"
                        pack.assets.isEmpty() -> "当前设备不支持"
                        percent != null -> "正在下载 · $percent%"
                        else -> status.error ?: pack.bytes.fileSize()
                    }, trailing = {
                        MochiDownloadButton(state = if (percent != null) MochiDownloadState.Loading(percent / 100f)
                            else MochiDownloadState.Idle, label = if (status?.error == null) "下载" else "重试",
                            enabled = pack.assets.isNotEmpty() && (!busy || percent != null),
                            onClick = { if (percent != null) files.cancel(pack) else files.change(pack) })
                    })
                }
            }
        }
    }
    deletionTarget?.let { pack ->
        val affected = when (pack) {
            ScanPack.Runtime, ScanPack.Ocr -> "maimai 和 CHUNITHM"
            ScanPack.Mai -> "maimai"
            ScanPack.Chuni -> "CHUNITHM"
        }
        MochiDialog(
            visible = confirming, onDismissRequest = { confirming = false },
            title = "删除「${pack.label}」？",
            message = "删除后，需重新下载该资源才能使用 $affected 的扫描查歌和成绩识别功能。已保存的成绩不受影响。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirming = false },
                MochiDialogAction("删除", MochiDialogActionRole.Destructive,
                    enabled = !busy && states[pack]?.ready == true) {
                    confirming = false
                    files.change(pack, remove = true)
                },
            ),
        )
    }
}
