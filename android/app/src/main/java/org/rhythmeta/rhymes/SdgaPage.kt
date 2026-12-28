package org.rhythmeta.rhymes

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

private enum class NfcStatus { Idle, Listening, Done, Failed, Unsupported, Disabled }

/**
 * International-server (`SDGA`) score import.
 *
 * The credential is a card identifier, not a QR code: `IDm [PMm]` for a FeliCa card or a
 * 20-digit `AccessCode [M1 UID]`. The country/arcade pickers choose which cabinet's keychip
 * performs the login; leaving them on automatic rotates through the whole catalog.
 */
@Composable
internal fun SdgaPage(
    service: SdgaImport, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val app = context.applicationContext as RhymesApplication

    var credential by rememberSaveable(player.id) { mutableStateOf("") }
    var extra by rememberSaveable(player.id) { mutableStateOf("") }
    var country by remember(player.id) { mutableStateOf(service.country) }
    var placeId by remember(player.id) { mutableStateOf(service.placeId) }
    var places by remember(player.id) { mutableStateOf(service.places(country)) }
    var saved by remember(player.id) { mutableStateOf(service.savedCredential(player.id)) }
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    var target by remember { mutableStateOf<Profile?>(null) }
    var confirmForget by remember(player.id) { mutableStateOf(false) }

    var egress by remember { mutableStateOf<EgressIp?>(null) }
    var egressLoading by remember { mutableStateOf(false) }
    var egressFailed by remember { mutableStateOf(false) }
    var egressRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(egressRevision) {
        egressLoading = true
        val info = runCatching { app.egress.resolve(force = egressRevision > 0) }.getOrNull()
        egress = info
        egressFailed = info == null
        egressLoading = false
    }

    var nfcListening by remember { mutableStateOf(false) }
    var nfcStatus by remember { mutableStateOf(NfcStatus.Idle) }
    // Reader mode is tied to the foreground screen: leaving it must stop the radio and
    // reset the button, otherwise the next screen would show "stop reading" for nothing.
    val nfcScanner = rememberNfcCardScanner { result ->
        when (result) {
            is NfcCardRead.Credential -> {
                credential = result.card
                extra = result.extra.orEmpty()
            }
            is NfcCardRead.MifareUid -> extra = result.uid
            NfcCardRead.Unsupported -> nfcStatus = NfcStatus.Failed
        }
        if (result !is NfcCardRead.Unsupported) nfcStatus = NfcStatus.Done
        nfcListening = false
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                nfcScanner?.stop()
                nfcListening = false
                if (nfcStatus == NfcStatus.Listening) nfcStatus = NfcStatus.Idle
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun toggleNfc() {
        val scanner = nfcScanner ?: return
        if (nfcListening) {
            scanner.stop()
            nfcListening = false
            nfcStatus = NfcStatus.Idle
            return
        }
        if (!scanner.supported) {
            nfcStatus = NfcStatus.Unsupported
            return
        }
        if (!scanner.enabled) {
            nfcStatus = NfcStatus.Disabled
            return
        }
        nfcListening = scanner.start()
        nfcStatus = if (nfcListening) NfcStatus.Listening else NfcStatus.Failed
    }

    val busy = target != null
    val kind = remember(credential) { service.credentialKind(credential) }
    val ready = !catalog?.songs?.get(Server.INTL).isNullOrEmpty()

    fun start(quick: Boolean) {
        if (target != null || catalog == null || !ready) return
        if (!quick && kind == null) return
        focus.clearFocus()
        target = player
        notice = null
        scope.launch {
            var saving = false
            try {
                val version = player.versionLabel(catalog.versions)
                val batch = if (quick) {
                    service.fetchSaved(player, catalog, version)
                } else {
                    service.fetch(player, catalog, version, credential, extra)
                }
                ensureActive()
                saving = true
                lateinit var result: ImportSummary
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, summary) = batch.merge(library)
                        result = summary
                        merged
                    }
                }
                credential = ""
                extra = ""
                saved = service.savedCredential(player.id)
                val title = when {
                    result.updated > 0 -> "导入完成"
                    result.fetched == 0 -> "未获取到成绩"
                    result.fetched == result.skipped -> "未匹配到谱面"
                    else -> "没有新成绩"
                }
                notice = ImportNotice(title, "${player.name} · maimai · 国际服", result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (saving) "无法保存成绩，请检查目标档案和存储空间。" else sdgaError(e)
                notice = ImportNotice("导入失败", message)
            } finally {
                target = null
            }
        }
    }

    MochiLargeTitleScaffold(title = "通过 SDGA 导入", navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("SDGA", subtitle = "输入实体卡 IDm 或 Access Code，更新国际服最佳成绩。",
                leading = { Symbol("globe") })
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
        if (!ready) {
            MochiListSection { MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true) }
            return@MochiLargeTitleScaffold
        }
        if (!service.isConfigured) {
            MochiListSection {
                MochiListRow("当前客户端缺少 SDGA 配置", subtitle = "无法进行国际服导入，请使用包含部署配置的客户端版本。",
                    leading = { Symbol("circle-alert") })
            }
            return@MochiLargeTitleScaffold
        }

        MochiListSection(header = "网络出口", footer = "国际服会按地区限制访问，请确认当前出口后再试。") {
            val info = egress
            val subtitle = info?.let {
                listOfNotNull(
                    it.countryCode?.let { code -> "${RegionNames.displayName(code)} ($code)" },
                    it.isp?.takeIf { isp -> isp.isNotBlank() },
                ).joinToString(" · ").takeIf { text -> text.isNotBlank() }
            }
            MochiListRow(
                title = when {
                    info != null -> info.address
                    egressLoading -> "正在检查出口地址…"
                    egressFailed -> "无法读取出口地址"
                    else -> "正在检查出口地址…"
                },
                subtitle = subtitle,
                leading = { Symbol("globe") },
                trailing = { Symbol("refresh-cw", size = 18) },
                onClick = { egressRevision++ },
            )
        }

        if (service.countries.isNotEmpty()) {
            MochiListSection(header = "机台地区", footer = "自动会轮换全部地区和机厅；选择具体地区时优先使用该地区的机台。") {
                val countryLabels = listOf("自动（全部地区）") + service.countries.map { RegionNames.displayName(it) }
                OptionRow("国家或地区", "globe", countryLabels, service.countries.indexOf(country) + 1) { index ->
                    country = if (index == 0) null else service.countries[index - 1]
                    service.selectCountry(country)
                    places = service.places(country)
                    placeId = null
                    notice = null
                }
                if (places.isNotEmpty()) {
                    val placeLabels = listOf("自动（全部机厅）") + places.map { it.displayName }
                    val placeIndex = places.indexOfFirst { it.placeId == placeId } + 1
                    OptionRow("机厅", "map-pin", placeLabels, placeIndex.coerceAtLeast(0)) { index ->
                        placeId = if (index == 0) null else places[index - 1].placeId
                        service.selectPlace(placeId)
                        notice = null
                    }
                }
            }
        }

        saved?.let { credential ->
            MochiListSection(header = "已保存的凭据", footer = "凭据加密保存在本机，仅用于当前档案快速导入。") {
                MochiListRow(
                    title = credential.playerName.ifBlank { "已保存的玩家" },
                    subtitle = listOfNotNull(
                        credential.masked,
                        credential.extra.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    leading = { Symbol("user") },
                )
                MochiListRow("忘记凭据", leading = { Symbol("unlink") }, onClick = { confirmForget = true })
            }
            ImportButton("快速导入", "refresh-cw") { start(quick = true) }
        }

        MochiListSection(header = "卡片凭据",
            footer = "16 位 IDm 或 20 位 Access Code。PMm / M1 UID 可填在第二个输入框，Aime 卡可留空。") {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                MochiTextField(credential, { credential = it.take(128); notice = null },
                    Modifier.fillMaxWidth(), placeholder = "IDm 或 Access Code")
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                val extraLabel = when (kind) {
                    SdgaCredentialKind.IDM -> "PMm（16 位，Aime 卡可留空）"
                    SdgaCredentialKind.ACCESS_CODE -> "M1 UID（8 位，可选）"
                    null -> "PMm / M1 UID（可选）"
                }
                MochiTextField(extra, { extra = it.take(64); notice = null },
                    Modifier.fillMaxWidth(), placeholder = extraLabel)
            }
        }
        ImportButton(
            if (nfcListening) "停止读卡" else "读取实体卡（NFC）", "nfc",
            primary = false, enabled = nfcScanner?.supported == true,
        ) { toggleNfc() }
        val nfcMessage = when (nfcStatus) {
            NfcStatus.Listening -> "请将实体卡贴近手机背面的 NFC 感应区…"
            NfcStatus.Failed -> "未读取到可用卡片，请重试。"
            NfcStatus.Unsupported -> "此设备不支持 NFC，请手动输入卡片信息。"
            NfcStatus.Disabled -> "NFC 已关闭，请在系统设置中开启后重试。"
            NfcStatus.Idle, NfcStatus.Done -> null
        }
        if (nfcMessage != null) {
            MochiListSection {
                MochiListRow(nfcMessage, leading = { Symbol("info") },
                    onClick = if (nfcStatus == NfcStatus.Disabled) {
                        {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                            }
                        }
                    } else null,
                    chevron = nfcStatus == NfcStatus.Disabled)
            }
        }
        ImportButton("导入成绩", "download", enabled = kind != null) { start(quick = false) }
    }

    MochiDialog(visible = confirmForget, onDismissRequest = { confirmForget = false },
        title = "忘记已保存的凭据？",
        message = "仅删除当前档案保存的卡片凭据，已导入的成绩不受影响。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirmForget = false },
            MochiDialogAction("忘记凭据", MochiDialogActionRole.Destructive) {
                confirmForget = false
                service.forgetCredential(player.id)
                saved = null
                notice = null
            },
        ))
}

private fun sdgaError(error: Exception): String {
    val code = (error as? DirectImportException)?.code ?: error.message.orEmpty()
    return when {
        code == "sdga_not_configured" -> "当前客户端缺少国际服配置。"
        code == "sdga_invalid_credential" -> "无法识别凭据，请输入 16 位 IDm 或 20 位 Access Code。"
        code == "sdga_pmm_required" -> "此 IDm 还需要填写 16 位 PMm。"
        code == "sdga_no_access_code" -> "AiMeDB 没有找到该卡对应的 Access Code。请检查 IDm 和 PMm，或确认卡片已注册国际服。"
        code == "sdga_no_account_no_uid" -> "未找到该 Access Code 对应的账号。请检查 20 位数字；如果卡片有 M1 UID，请填写。"
        code == "sdga_no_account" -> "该卡片没有关联账号。"
        code == "sdga_locked" -> "该卡片已被锁定或封禁。"
        code == "sdga_no_response" -> "AiMeDB 已接受连接但没有响应。当前网络出口可能被拒绝，或节点屏蔽了 22345 端口。"
        code == "sdga_network" || code == "sdga_bad_response" -> "无法连接 AiMeDB。如开启代理，请让 aime.naominet.jp 直连，或使用允许 TCP 22345 的节点。"
        code == "game_network" -> "无法连接国际服游戏服务器，请检查网络或代理。"
        code == "game_empty_response" || code.startsWith("game_empty_text_") -> "服务器返回了空响应，通常是当前网络出口被地区限制。"
        code == "sdga_no_cabinet" -> "所选地区没有可用机台。"
        code == "game_account_already_logged_in" || code == "game_login_100" -> "玩家仍在线机台登录中，请结束游戏后稍候再试。"
        code.startsWith("game_login_") -> "登录失败（代码 ${code.removePrefix("game_login_")}），请稍后再试。"
        code == "sdga_no_saved_credential" -> "没有已保存的凭据，请重新输入。"
        code == "game_preview_error" -> "获取玩家信息失败，请稍后再试。"
        code.startsWith("game_pagination_") -> "获取成绩失败，请稍后再试。"
        code.startsWith("game_bad_json_") -> "服务器返回的数据格式异常。"
        code.startsWith("game_http_") -> "服务器返回异常，请稍后再试。"
        else -> "请检查网络、卡片凭据和机台地区后重试。"
    }
}

@Composable
internal fun SdgaProfilePicker(
    profiles: List<Profile>, activate: suspend (String) -> Boolean, back: () -> Unit, create: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    MochiLargeTitleScaffold("通过 SDGA 导入", navigationIcon = { MochiBackButton(onClick = back) }) {
        MochiListSection(header = "请选择 maimai 国际服档案", footer = if (failed) "档案切换失败，请重试。" else null) {
            profiles.forEach { profile ->
                MochiListRow(profile.name, subtitle = profile.title.takeIf { it.isNotBlank() },
                    leading = { PlayerAvatar(profile.avatarFile, 36.dp) },
                    onClick = { scope.launch { failed = !activate(profile.id) } })
            }
            if (profiles.isEmpty()) MochiListRow("创建档案", onClick = create, chevron = true)
        }
    }
}
