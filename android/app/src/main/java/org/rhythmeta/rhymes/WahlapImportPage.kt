package org.rhythmeta.rhymes

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.wahlap.NetLinks
import org.rhythmeta.rhymes.wahlap.WahlapCapture
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun WahlapImportPage(
    client: WahlapClient,
    player: Profile?,
    best: Best?,
    profiles: List<Profile>,
    activate: suspend (String) -> Boolean,
    save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit,
    openProfiles: () -> Unit,
    staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.CHUNITHM]
    val switchableProfiles = remember(profiles) {
        profiles.filter { it.game == Game.CHUNITHM && it.server == Server.CN }
    }
    MochiLargeTitleScaffold(title = "从 NET 导入", navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow(
                title = "CHUNITHM NET",
                subtitle = "通过微信授权读取国服最佳成绩；只补充更好的成绩和灯牌，保留本地已有记录。",
                leading = { Symbol("shield-check") },
            )
        }
        MochiListSectionHeader("你正在操作")
        HomeProfileCard(player, best, switchableProfiles, activate, openProfiles)
        if (!WahlapImportPolicy.isEligible(player)) {
            MochiListSection(
                header = "需要 CHUNITHM 国服档案",
                footer = "当前档案为 ${player?.let { "${it.name} · ${games[it.game.ordinal]} · ${it.server.displayName}" } ?: "未选择"}。",
            ) {
                MochiListRow("选择或创建档案", leading = { Symbol("users-round") },
                    onClick = openProfiles, chevron = true)
            }
            return@MochiLargeTitleScaffold
        }
        val target = player ?: return@MochiLargeTitleScaffold
        key(target.id) {
            WahlapImportContent(client, target, catalog, save, staticData)
        }
    }
}

@Composable
private fun WahlapImportContent(
    client: WahlapClient,
    profile: Profile,
    catalog: InstalledCatalog?,
    save: suspend ((Library) -> Library) -> Unit,
    staticData: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestProfile by rememberUpdatedState(profile)
    val latestCatalog by rememberUpdatedState(catalog)
    val latestSave by rememberUpdatedState(save)
    val controller = remember(profile.id, client, scope) {
        WahlapImportController(client, scope) { _, payload ->
            val installed = latestCatalog ?: throw WahlapException("catalog_empty")
            val player = latestProfile
            val batch = WahlapImportPolicy.batch(
                payload, player, installed, player.versionLabel(installed.versions),
            )
            lateinit var summary: ImportSummary
            try {
                withContext(NonCancellable) {
                    latestSave { library ->
                        val (next, result) = batch.merge(library)
                        summary = result
                        next
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw WahlapException("save_failed")
            }
            WahlapImportResult(summary, batch.skippedTitles)
        }
    }
    LaunchedEffect(profile.id, profile.server) {
        controller.selectProfile(profile.id, profile.server)
    }
    var active by remember { mutableStateOf(true) }
    DisposableEffect(controller) {
        onDispose {
            active = false
            val session = controller.state.value
            controller.cancel()
            if (!session.busy || session.saving) WahlapCapture.stop(context)
        }
    }
    val state by controller.state.collectAsState()
    val phase by WahlapCapture.phase.collectAsState()
    val catalogReady = !catalog?.songs?.get(Server.CN).isNullOrEmpty()
    val ready = state.eligible && state.profileId == profile.id && catalogReady && active
    var captureError by remember(profile.id) { mutableStateOf<String?>(null) }
    var copied by remember(phase) { mutableStateOf(false) }
    var pendingProfile by remember(profile.id) { mutableStateOf<String?>(null) }

    fun stopCapture() {
        val session = controller.state.value
        controller.cancel()
        // 正在读取成绩时先让微信进度页收到取消结果，由抓取会话自行收尾。
        if (!session.busy || session.saving) WahlapCapture.stop(context)
    }

    fun launchCapture() {
        if (!ready || !active) return
        captureError = null
        copied = false
        WahlapCapture.start(
            context, controller.state,
            authUrlSupplier = { runBlocking { controller.authorizationUrl() } },
            onAuthCaptured = { url ->
                controller.captureAuthUrl(profile.id, url)
                controller.importScores()
            },
            onError = { message ->
                captureError = message
                stopCapture()
            },
        )
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingProfile
        pendingProfile = null
        if (!active || pending != profile.id) return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) launchCapture()
        else captureError = "未授予 VPN 权限，无法启动服务。"
    }

    fun requestStart() {
        if (!ready || pendingProfile != null || WahlapCapture.phase.value != WahlapCapture.Phase.Off) return
        controller.disconnect()
        captureError = null
        copied = false
        if (context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT) == null) {
            captureError = "无法打开微信，请确认已安装微信。"
            return
        }
        val intent = WahlapCapture.prepareIntent(context)
        if (intent == null) launchCapture()
        else {
            pendingProfile = profile.id
            permission.launch(intent)
        }
    }

    fun openWeChat() {
        if (phase != WahlapCapture.Phase.VpnActive) return
        runCatching {
            context.startActivity(checkNotNull(context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT)))
        }.onFailure {
            captureError = "无法打开微信，请确认已安装微信。"
            stopCapture()
        }
    }

    val waitingForWeChat = phase == WahlapCapture.Phase.VpnActive && !state.busy && !state.cancelled &&
        state.result == null && state.error == null && captureError == null
    val failure = captureError ?: state.error
    val result = state.result
    if (result != null) {
        val summary = result.summary
        val title = when {
            summary.updated > 0 -> "导入完成"
            summary.fetched == 0 -> "未获取到成绩"
            summary.skipped == summary.fetched -> "未匹配到谱面"
            else -> "没有新成绩"
        }
        ImportResultCard(ImportNotice(title, "${profile.name} · CHUNITHM · 国服", summary))
        if (result.skippedTitles.isNotEmpty()) {
            MochiListSection(
                header = "未匹配曲目",
                footer = "共 ${result.skippedTitles.size} 首。可能是曲库未更新，或 WORLD'S END 标题无法唯一匹配。",
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        result.skippedTitles.joinToString("\n"),
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (failure != null) ImportResultCard(ImportNotice("导入失败", failure))
    if (!catalogReady) {
        MochiListSection {
            MochiListRow("请先下载静态歌曲数据", subtitle = "需要 CHUNITHM 国服曲库来匹配 NET 成绩",
                leading = { Symbol("download") }, onClick = staticData, chevron = true)
        }
        return
    }
    MochiListSectionHeader("步骤 1 · 本地服务")
    MochiListSection(
        footer = if (phase == WahlapCapture.Phase.Off)
            "导入期间会临时启用本地 VPN，只处理微信授权，结束后自动关闭。" else null,
    ) {
        MochiListRow(
            title = when {
                state.busy && state.saving -> "正在保存成绩"
                state.busy -> "本地服务运行中"
                phase == WahlapCapture.Phase.VpnActive && waitingForWeChat -> "等待微信授权"
                phase == WahlapCapture.Phase.VpnActive -> "本地服务运行中"
                phase == WahlapCapture.Phase.Starting -> "正在启动本地服务…"
                else -> "本地服务未启动"
            },
            subtitle = when {
                state.busy && state.saving -> "正在将最佳成绩写入当前档案。"
                state.busy -> "正在读取六个难度页，请保持网络连接。"
                waitingForWeChat -> "请按下方链接在微信内完成授权。"
                phase == WahlapCapture.Phase.VpnActive -> "正在完成导入或关闭服务。"
                phase == WahlapCapture.Phase.Starting -> "正在建立本地 VPN 与抓取服务。"
                else -> "准备就绪后启动服务，再通过微信完成授权。"
            },
            leading = {
                if (phase == WahlapCapture.Phase.Starting || state.busy) {
                    MochiActivityIndicator(size = 22.dp)
                } else {
                    MorphSymbol(if (phase == WahlapCapture.Phase.VpnActive) "shield-check" else "shield")
                }
            },
        )
    }
    if (state.busy) {
        MochiListSection(header = "正在导入") {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiActivityIndicator(size = 20.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (state.saving) "正在保存成绩…" else "正在读取 NET 成绩",
                            style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Text(
                            if (state.saving) "正在写入当前档案，请稍候。"
                            else "已获取 ${state.page.coerceAtLeast(0)} / ${state.totalPages} 页",
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                MochiProgressBar(
                    progress = state.page.toFloat() / state.totalPages.coerceAtLeast(1),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else if (phase == WahlapCapture.Phase.Off) {
        ImportButton(
            if (result != null || failure != null) "重新启动服务" else "启动服务",
            "shield",
            enabled = ready && pendingProfile == null,
        ) { requestStart() }
    } else {
        ImportButton("停止服务", "x", primary = false) { stopCapture() }
    }
    if (state.busy && !state.saving) {
        ImportButton("取消导入", "x", primary = false) { stopCapture() }
    }
    if (waitingForWeChat) {
        MochiListSection(
            header = "步骤 2 · 微信授权",
            footer = "将链接发给微信「文件传输助手」，在微信里点击并完成授权，成绩会自动导入。\n如果微信提示连接超时，请先点「停止服务」。",
        ) {
            MochiListRow(
                title = if (copied) "已复制授权链接" else "复制授权链接",
                subtitle = NetLinks.ENTRY,
                leading = { MorphSymbol(if (copied) "check" else "copy") },
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("NET", NetLinks.ENTRY))
                    copied = true
                },
            )
            MochiListRow(
                title = "打开微信",
                subtitle = "发送给文件传输助手后，在微信内点击链接",
                leading = { Symbol("message-circle") },
                onClick = ::openWeChat,
            )
        }
    }
}
