package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

internal data class ImportNotice(val title: String, val message: String, val summary: ImportSummary? = null, val showMatched: Boolean = false, val showDuplicates: Boolean = false)
private typealias ShowNotice = (ImportNotice?) -> Unit

internal class ImportSession(val api: ScoreImport) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    var target by mutableStateOf<Profile?>(null)
        private set
    var connected by mutableStateOf(api.connected())
        private set
    var phase by mutableStateOf("")
        private set
    var deviceCode by mutableStateOf("")
        private set
    var browserUrl by mutableStateOf<String?>(null)
    val busy get() = target != null
    var saving by mutableStateOf(false)
        private set
    var deviceUrl by mutableStateOf<String?>(null)
        private set

    fun cancel() {
        if (!saving) job?.cancel()
    }

    fun disconnect(profile: Profile, report: ShowNotice) = perform(profile, report) {
        phase = "正在解除授权"
        withContext(Dispatchers.IO) { api.disconnect() }
    }

    fun start(profile: Profile, catalog: InstalledCatalog, save: suspend ((Library) -> Library) -> Unit,
              code: String? = null, report: ShowNotice) = perform(profile, report) {
        if (!connected) {
            phase = "正在请求授权"
            if (api.source == ScoreSource.FISH) {
                api.authorizeFish { url, userCode ->
                    phase = "等待水鱼授权"
                    deviceCode = userCode
                    deviceUrl = url
                    browserUrl = url
                }
                deviceUrl = null
                deviceCode = ""
                browserUrl = null
            } else if (code == null) {
                browserUrl = api.beginSnow()
                return@perform
            } else {
                api.exchange(code)
            }
            connected = true
        }
        phase = "正在获取成绩"
        val batch = withContext(Dispatchers.Default) {
            api.fetch(profile, catalog, profile.versionLabel(catalog.versions))
        }
        ensureActive()
        saving = true
        phase = "正在保存成绩"
        lateinit var result: ImportSummary
        save { current ->
            val (next, summary) = batch.merge(current)
            result = summary
            next
        }
        val title = when {
            result.updated > 0 -> "导入完成"
            result.fetched == 0 -> "未获取到成绩"
            result.skipped == result.fetched -> "未匹配到谱面"
            else -> "没有新成绩"
        }
        report(ImportNotice(title, "${profile.name} · ${games[profile.game.ordinal]} · ${profile.server.displayName}", result))
    }

    private fun perform(profile: Profile, report: ShowNotice, work: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        report(null)
        target = profile
        job = scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                browserUrl = null
                throw e
            } catch (e: Exception) {
                browserUrl = null
                val error = when (e) {
                    is DivingFishException -> e.code
                    is LxnsException -> e.code
                    else -> null
                }
                val message = when (error) {
                    "invalid_grant", "unauthorized", "missing_pkce", "expired_token" -> "授权已失效，请重新授权。"
                    "invalid_client", "unauthorized_client", "invalid_scope", "forbidden" -> "请检查应用的客户端 ID 和成绩读取权限。"
                    "access_denied" -> "授权已被拒绝。"
                    "invalid_code" -> "请检查粘贴的授权码。"
                    "player_missing" -> "该账户没有对应游戏的玩家数据。"
                    "rate_limited" -> "请求过于频繁，请稍后重试。"
                    "invalid_response" -> "查分器返回的数据格式异常。"
                    else -> if (saving) "无法保存成绩，请检查目标档案和存储空间。" else "无法完成请求，请检查网络后重试。"
                }
                report(ImportNotice("操作失败", message))
            } finally {
                connected = api.connected()
                deviceUrl = null
                deviceCode = ""
                phase = ""
                saving = false
                target = null
            }
        }
    }
}

@Composable
internal fun ScoreImportPage(
    session: ImportSession, player: Profile?, best: Best?, allProfiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, profiles: () -> Unit, staticData: () -> Unit,
) {
    val fish = session.api.source == ScoreSource.FISH
    val name = if (fish) "水鱼查分器" else "落雪咖啡屋"
    val target = session.target
    val catalog = LocalCatalogs.current[player?.game]
    val focus = LocalFocusManager.current
    var code by remember(session, player?.id, session.connected) { mutableStateOf("") }
    val feedback = remember(session, player?.id) { mutableStateOf<ImportNotice?>(null) }
    val report: ShowNotice = { feedback.value = it }
    var confirm by remember { mutableStateOf(false) }
    val browser = rememberMochiBrowserState()
    LaunchedEffect(session.browserUrl) {
        val url = session.browserUrl
        if (url != null) browser.open(url) else if (browser.isVisible) browser.dismiss()
    }
    MochiLargeTitleScaffold(title = name, navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow(title = if (session.connected) "已授权" else "尚未授权",
                subtitle = if (target != null && target.id != player?.id) "本次任务仍归属 ${target.name} · ${games[target.game.ordinal]} · ${target.server.displayName}。"
                    else "授权可在本机所有档案间复用，成绩仅导入下方档案。",
                leading = { Symbol(if (fish) "fish" else "snowflake", size = 28) })
        }
        MochiListSectionHeader("你正在操作")
        if (player == null) {
            MochiListSection {
                MochiListRow("请选择或创建玩家档案", onClick = profiles, chevron = true)
            }
        } else {
            HomeProfileCard(
                profile = player, best = best, profiles = allProfiles,
                activateProfile = activateProfile, onOpenProfiles = profiles,
            )
        }
        feedback.value?.let { ImportResultCard(it) }
        if (session.busy) {
            MochiListSection {
                MochiListRow(session.phase, leading = { MochiActivityIndicator(size = 22.dp) },
                    subtitle = session.deviceCode.takeIf { it.isNotEmpty() }?.let { "设备验证码  $it" })
            }
            session.deviceUrl?.let { url ->
                ImportButton("返回授权页面", "globe", primary = false) { session.browserUrl = url }
            }
            if (!session.saving) MochiButton(onClick = session::cancel, modifier = Modifier.fillMaxWidth(),
                style = MochiButtonStyle.Tonal) { Text("取消") }
        } else {
            if (player == null) return@MochiLargeTitleScaffold
            if (catalog == null || catalog.songs[player.server].isNullOrEmpty()) {
                MochiListSection {
                    MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true)
                }
                return@MochiLargeTitleScaffold
            }
            val linked = session.connected
            if (!linked && !fish) {
                MochiListSection(header = "授权码", footer = "在内置浏览器完成授权，复制授权码后返回此处粘贴。") {
                    Box(Modifier.fillMaxWidth().padding(14.dp)) {
                        MochiTextField(code, { code = it.take(4096) }, Modifier.fillMaxWidth(), placeholder = "粘贴落雪授权码")
                    }
                }
            }
            if (!linked && !fish) {
                ImportButton("打开授权页面", "globe", primary = false) {
                    focus.clearFocus()
                    code = ""
                    val pending = session.api.pendingUrl()
                    if (pending != null) session.browserUrl = pending
                    else session.start(player, catalog, save, report = report)
                }
            }
            ImportButton(if (linked) "快速导入" else "授权并导入", if (linked) "refresh-cw" else "download",
                enabled = linked || fish || code.isNotBlank()) {
                focus.clearFocus()
                session.start(player, catalog, save, code.takeIf { !linked && !fish }, report)
            }
            if (linked) {
                ImportButton("解除授权", "unlink", primary = false) { confirm = true }
            }
        }
    }
    MochiBrowserSheet(browser, onDismiss = { session.browserUrl = null })
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = "解除${name}授权？",
        message = "本机所有档案都需要重新授权。已经导入的成绩会保留。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction("解除授权", MochiDialogActionRole.Destructive) {
                confirm = false
                if (player != null) session.disconnect(player, report)
            },
        ))

}

@Composable
internal fun ImportResultCard(notice: ImportNotice) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val summary = notice.summary
    MochiListSection {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    summary == null -> Symbol("circle-alert", colors.error)
                    summary.updated > 0 -> Symbol("circle-check", colors.primary)
                    else -> Symbol("info", colors.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(notice.title, style = type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface)
                    Text(notice.message, style = type.footnote, color = colors.onSurfaceVariant)
                }
            }
            if (summary != null) {
                Row(Modifier.fillMaxWidth()) {
                    val counts = buildList {
                        add((if (notice.showMatched) "读取" else "获取") to summary.fetched)
                        if (notice.showMatched) add("匹配" to summary.fetched - summary.skipped)
                        add("更新" to summary.updated)
                        if (notice.showDuplicates) add("重复" to summary.fetched - summary.skipped - summary.updated)
                        add((if (notice.showDuplicates) "未匹配" else "跳过") to summary.skipped)
                    }
                    for ((label, count) in counts) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(count.toString(), style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (label == "更新" && count > 0) colors.primary else colors.onSurface)
                            Text(label, style = type.footnote, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (summary.skipped > 0) {
                    Text("部分成绩无效或未匹配到谱面，请检查曲库是否为最新版本。",
                        style = type.footnote, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun ImportButton(label: String, icon: String, primary: Boolean = true, enabled: Boolean = true, click: () -> Unit) {
    val colors = MochiTheme.colorScheme
    MochiButton(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        style = if (primary) MochiButtonStyle.Filled else MochiButtonStyle.Tonal) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(icon, if (primary) colors.onPrimary else colors.primary, 20)
            Text(label)
        }
    }
}
