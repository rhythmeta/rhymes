package org.rhythmeta.rhymes

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun ArchiveImportPage(
    profile: Profile, best: Best?, catalog: InstalledCatalog?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, openProfiles: () -> Unit, staticData: () -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf<Profile?>(null) }
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable(profile.id) { mutableStateOf<Uri?>(null) }
    var name by remember(selected) { mutableStateOf("") }
    var notice by remember(profile.id) { mutableStateOf<ImportNotice?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pickingFor == profile.id) {
            selected = uri
            notice = null
        }
        pickingFor = null
    }
    LaunchedEffect(selected) {
        val uri = selected ?: return@LaunchedEffect
        name = withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        }
    }
    val ready = !catalog?.songs?.get(profile.server).isNullOrEmpty()
    val busy = importing != null
    fun importFile() {
        val uri = selected ?: return
        if (importing != null || profile.game != Game.CHUNITHM || catalog == null || !ready) return
        importing = profile
        notice = null
        scope.launch {
            var failure = "无法读取文件，请重新选择存档。"
            try {
                val archive = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use(::readChuniArchive) ?: throw InvalidChuniArchive()
                }
                failure = "无法加载曲目索引，请检查网络连接后重试。"
                val batch = withContext(Dispatchers.Default) {
                    archive.batch(profile, catalog, profile.versionLabel(catalog.versions))
                }
                failure = "请检查目标档案和设备剩余存储空间后重试。"
                ensureActive()
                lateinit var result: ImportSummary
                withContext(NonCancellable) {
                    save { library ->
                        val (updated, summary) = batch.merge(library)
                        result = summary
                        updated
                    }
                }
                val title = when {
                    result.updated > 0 -> "导入完成"
                    result.fetched == result.skipped -> "未匹配到谱面"
                    else -> "没有新成绩"
                }
                notice = ImportNotice(title, "${profile.name} · CHUNITHM · ${profile.server.displayName}",
                    result, showMatched = true, showDuplicates = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: InvalidChuniArchive) {
                notice = ImportNotice("存档无效", "请选择包含游玩记录或最高成绩的 CHUNITHM 存档 JSON 文件。")
            } catch (_: Exception) {
                notice = ImportNotice("导入失败", failure)
            } finally {
                importing = null
            }
        }
    }

    MochiLargeTitleScaffold("存档导入", navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("CHUNITHM", subtitle = "将 JSON 存档中的游玩记录和最高成绩合并到当前档案。存档在本机读取，匹配谱面时需要联网获取曲目索引。",
                leading = { Symbol("file-input") })
        }
        MochiListSectionHeader("你正在操作")
        HomeProfileCard(profile, best, profiles, activate, openProfiles)
        MochiListSectionHeader("步骤 1 · 选择 JSON 文件")
        if (name.isNotBlank()) MochiListSection { MochiListRow(name, leading = { Symbol("file-text") }) }
        ImportButton("选择 JSON 文件", "file-input", primary = false, enabled = !busy) {
            pickingFor = profile.id
            picker.launch(arrayOf("application/json", "text/json", "text/plain", "application/octet-stream"))
        }
        MochiListSectionHeader("步骤 2 · 导入")
        if (!ready) MochiListSection {
            MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true)
        }
        importing?.let { target ->
            MochiListSection {
                MochiListRow("正在导入成绩…", subtitle = "${target.name} · ${target.server.displayName}",
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
        }
        ImportButton(if (busy) "正在导入…" else "导入成绩", "download",
            enabled = !busy && ready && selected != null, click = ::importFile)
        notice?.let { ImportResultCard(it) }
    }
}
