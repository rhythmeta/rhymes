package org.rhythmeta.rhymes

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import ui.feice.mochi.theme.MochiTheme
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun AstroDxImportPage(
    player: Profile?, best: Best?, profiles: List<Profile>, activate: suspend (String) -> Boolean,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit,
    openProfiles: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val resolver = LocalContext.current.contentResolver
    val reader = remember { AstroDxCacheReader() }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val browser = rememberMochiBrowserState()
    var authorized by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<Profile?>(null) }
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember(player?.id) { mutableStateOf<ImportNotice?>(null) }
    fun refresh() { authorized = runCatching { reader.isAuthorized() }.getOrDefault(false) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun perform(target: Profile?, uri: Uri? = null) {
        if (busy) return
        busy = true
        importing = target
        notice = null
        scope.launch {
            var saving = false
            try {
                if (target == null) {
                    reader.authorize()
                    return@launch
                }
                check(target.game == Game.MAIMAI && catalog != null && !catalog.songs[target.server].isNullOrEmpty()) {
                    "catalog_empty"
                }
                val bytes = if (uri == null) reader.readAuthorized() else withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use {
                        AstroDxCacheCodec.readLimited(it, AstroDxCacheCodec.MAX_INPUT_BYTES)
                    } ?: error("cache_unreadable")
                }
                val batch = withContext(Dispatchers.Default) {
                    astroDxBatch(bytes, target, catalog, target.versionLabel(catalog.versions))
                }
                lateinit var result: ImportSummary
                ensureActive()
                saving = true
                withContext(NonCancellable) {
                    save { library ->
                        val (next, summary) = batch.merge(library)
                        result = summary
                        next
                    }
                }
                val title = when {
                    result.updated > 0 -> "导入完成"
                    result.fetched == 0 -> "存档中没有已玩成绩"
                    result.fetched == result.skipped -> "未匹配到谱面"
                    else -> "没有新成绩"
                }
                notice = ImportNotice(title, "${target.name} · maimai · ${target.server.displayName}", result, showMatched = true)
            } catch (_: TimeoutCancellationException) {
                notice = ImportNotice("连接超时", "请检查 Shizuku 是否正在运行，然后重试。")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = when {
                    saving -> ImportNotice("保存失败", "请检查目标档案和设备剩余存储空间后重试。")
                    target == null -> ImportNotice("授权失败", astroDxError(e))
                    else -> ImportNotice("导入失败", astroDxError(e))
                }
            } finally {
                refresh()
                busy = false
                importing = null
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = profiles.singleOrNull { it.id == pickingFor }
        pickingFor = null
        if (uri != null) {
            if (target != null) perform(target, uri)
            else notice = ImportNotice("导入失败", "目标档案已不存在，请重新选择。")
        }
    }
    MochiLargeTitleScaffold(title = "从 AstroDX 导入", navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("AstroDX", subtitle = "将本机存档中的最佳成绩合并到 maimai 档案，保留已有的更好成绩。",
                leading = { Symbol("download") })
        }
        MochiListSectionHeader("你正在操作")
        if (player == null) {
            MochiListSection {
                MochiListRow("请先创建 maimai 档案", onClick = openProfiles, chevron = true)
            }
            return@MochiLargeTitleScaffold
        }
        HomeProfileCard(player, best, profiles, activate, openProfiles)
        notice?.let { ImportResultCard(it) }
        if (busy) {
            MochiListSection {
                MochiListRow(if (importing == null) "等待 Shizuku 授权…" else "正在导入成绩…",
                    subtitle = importing?.let { "${it.name} · ${it.server.displayName}" },
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
        }
        MochiListSection(header = "步骤 1 · 授权") {
            MochiListRow(if (authorized) "Shizuku 已授权" else "授权 rhymes",
                leading = { MorphSymbol(if (authorized) "check" else "key-round") },
                enabled = !busy || authorized, onClick = if (authorized) null else ({ perform(null) }))
        }
        val colors = MochiTheme.colorScheme
        val help = LinkAnnotation.Clickable(
            tag = "shizuku",
            styles = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)),
        ) { browser.open("https://shizuku.rikka.app/") }
        BasicText(
            text = buildAnnotatedString {
                append("授权后，rhymes 会通过 Shizuku 只读访问本机 AstroDX 存档。 ")
                withLink(help) { append("什么是 Shizuku？") }
            },
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            style = MochiTheme.textStyles.footnote.copy(color = colors.onSurfaceVariant),
        )
        if (authorized) {
            MochiListSectionHeader("步骤 2 · 导入")
            if (catalog?.songs?.get(player.server).isNullOrEmpty()) {
                MochiListSection {
                    MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true)
                }
            } else {
                ImportButton("导入本机 AstroDX 存档", "download", enabled = !busy) { perform(player) }
                ImportButton("手动选择 AstroDX 存档 cache", "folder-open", primary = false, enabled = !busy) {
                    pickingFor = player.id
                    picker.launch(arrayOf("*/*"))
                }
            }
        }
    }
    MochiBrowserSheet(browser, onDismiss = {})
}

private fun astroDxError(error: Exception): String {
    val detail = generateSequence<Throwable>(error) { it.cause }.joinToString { it.message.orEmpty() }
    return when {
        "shizuku_unavailable" in detail -> "请安装或更新 Shizuku，启动服务后重试。"
        "shizuku_denied" in detail -> "请在 Shizuku 的应用授权管理中允许 rhymes 访问。"
        "cache_missing" in detail -> "未找到存档，请确认当前用户已运行 AstroDX 并保存成绩。"
        "cache_too_large" in detail -> "存档大小超出支持范围。"
        "cache_version" in detail -> "目前仅支持 AstroDX v3 和 v4 存档。"
        "catalog_empty" in detail -> "请先下载 maimai 曲库。"
        "cache_unreadable" in detail || error is SecurityException -> "无法读取存档，请检查文件访问权限。"
        else -> "请返回 AstroDX 选曲页面保存存档，检查文件后重试。"
    }
}
