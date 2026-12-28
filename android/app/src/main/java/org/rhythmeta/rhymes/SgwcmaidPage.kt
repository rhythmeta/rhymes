package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun SgwcmaidPage(
    service: SgwcmaidImport, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit, code: String, changeCode: (String) -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val latestCode by rememberUpdatedState(code)
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    var binding by remember(player.id) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var confirm by remember(player.id) { mutableStateOf(false) }
    var province by remember { mutableStateOf(service.province) }
    val provinces by produceState(emptyList<SgwcmaidProvince>(), service) { value = service.provinces() }
    var target by remember { mutableStateOf<Profile?>(null) }
    val busy = target != null
    LaunchedEffect(player.id, revision) { binding = service.playerName(player.id) }

    fun start(token: String?) {
        if (target != null || catalog == null) return
        focus.clearFocus()
        target = player
        notice = null
        scope.launch {
            var saving = false
            try {
                val batch = service.fetch(player, catalog, player.versionLabel(catalog.versions), token)
                if (token != null && SgwcmaidDeepLink.extractCode(latestCode) == token) changeCode("")
                saving = true
                lateinit var result: ImportSummary
                ensureActive()
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, summary) = batch.merge(library)
                        result = summary
                        merged
                    }
                }
                val title = when {
                    result.updated > 0 -> "导入完成"
                    result.fetched == 0 -> "未获取到成绩"
                    result.fetched == result.skipped -> "未匹配到谱面"
                    else -> "没有新成绩"
                }
                notice = ImportNotice(title, "${player.name} · maimai · 国服", result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (saving) "无法保存成绩，请检查目标档案和存储空间。" else when ((e as? DirectImportException)?.code) {
                    "sgwcmaid_not_configured", "chime_keychip_missing" -> "当前客户端缺少 SGWCMAID 配置。"
                    "chime_code_invalid_or_expired", "invalid_sgwcmaid" -> "代码无效或过期，请重新扫码。"
                    "chime_code_already_used" -> "此代码已使用，请重新扫码。"
                    "sgwcmaid_binding_invalid" -> "找不到绑定的玩家，请解除绑定后重新扫码。"
                    "game_account_already_logged_in", "game_login_100" -> "玩家仍在机台登录中，请结束游戏后稍候再试。"
                    else -> "请检查网络和机台地区，使用新的 SGWCMAID 代码重试。"
                }
                notice = ImportNotice("导入失败", message)
            } finally {
                revision++
                target = null
            }
        }
    }

    MochiLargeTitleScaffold(title = "通过 SGWCMAID 导入", navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("SGWCMAID", subtitle = "从「扫描」页识别二维码或在下方粘贴代码，更新国服最佳成绩和游玩次数。",
                leading = { Symbol("qr-code") })
        }
        MochiListSectionHeader("你正在操作")
        HomeProfileCard(player, best, profiles, activate, {})
        notice?.let { ImportResultCard(it) }
        if (busy) {
            MochiListSection {
                MochiListRow("正在导入成绩…", subtitle = target?.name,
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
            return@MochiLargeTitleScaffold
        }
        if (catalog?.songs?.get(Server.CN).isNullOrEmpty()) {
            MochiListSection { MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true) }
            return@MochiLargeTitleScaffold
        }
        binding?.let { name ->
            MochiListSection(header = "已绑定玩家", footer = "快速导入通过 Rival 更新达成率和 DX 分数，保留已有的 FC、FS 和游玩次数。") {
                MochiListRow(name.ifBlank { "SGWCMAID 玩家" }, leading = { Symbol("user") })
                MochiListRow("解除绑定", leading = { Symbol("unlink") }, onClick = { confirm = true })
            }
            ImportButton("快速导入", "refresh-cw") { start(null) }
        }
        if (provinces.isNotEmpty()) {
            MochiListSection(header = "机台地区") {
                OptionRow("地区", "map-pin", listOf("自动（全部地区）") + provinces.map { it.name },
                    provinces.indexOfFirst { it.id == province } + 1) { index ->
                    province = provinces.getOrNull(index - 1)?.id
                    service.province = province
                }
            }
        }
        val token = remember(code) { SgwcmaidDeepLink.extractCode(code) }
        MochiListSection(header = "SGWCMAID 代码", footer = if (code.isNotBlank() && token == null) "请输入完整的 SGWCMAID 代码或机台二维码链接。" else null) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                MochiTextField(code, { changeCode(it.take(8192)) }, Modifier.fillMaxWidth(), placeholder = "粘贴代码或二维码链接")
            }
        }
        ImportButton("导入成绩", "download", enabled = token != null) { token?.let { start(it) } }
    }
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = "解除玩家绑定？",
        message = "仅解除当前档案的绑定，保留已导入的成绩。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction("解除绑定", MochiDialogActionRole.Destructive) {
                confirm = false
                scope.launch {
                    try {
                        service.unbind(player.id)
                        binding = null
                        notice = null
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { notice = ImportNotice("解除绑定失败", "请稍后重试。") }
                }
            },
        ))
}

@Composable
internal fun SgwcmaidProfilePicker(
    profiles: List<Profile>, activate: suspend (String) -> Boolean, back: () -> Unit, create: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    MochiLargeTitleScaffold("通过 SGWCMAID 导入", navigationIcon = { MochiBackButton(onClick = back) }) {
        MochiListSection(header = "请选择 maimai 国服档案", footer = if (failed) "档案切换失败，请重试。" else null) {
            profiles.forEach { profile ->
                MochiListRow(profile.name, subtitle = profile.title.takeIf { it.isNotBlank() },
                    leading = { PlayerAvatar(profile.avatarFile, 36.dp) },
                    onClick = { scope.launch { failed = !activate(profile.id) } })
            }
            if (profiles.isEmpty()) MochiListRow("创建档案", onClick = create, chevron = true)
        }
    }
}
