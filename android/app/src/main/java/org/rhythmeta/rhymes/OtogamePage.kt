package org.rhythmeta.rhymes

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.text.Normalizer
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun OtogamePage(
    client: OtogameClient, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[player.game]
    val browser = rememberMochiBrowserState()
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(client.connected) }
    var checking by remember { mutableStateOf<CompletableDeferred<String>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var taskProfile by remember { mutableStateOf<Profile?>(null) }
    var progress by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    val busy = job != null
    val verifying = busy && !connected

    fun runTask(login: Boolean) {
        if (job != null) return
        notice = null
        taskProfile = player
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (login) {
                    val pending = CompletableDeferred<String>()
                    checking = pending
                    val header = withTimeout(20_000) { pending.await() }
                    checking = null
                    client.verify(player.game, header)
                    return@launch
                }
                val data = catalog ?: return@launch
                progress = "正在获取游玩记录…"
                val batch = withContext(Dispatchers.Default) {
                    client.fetch(player, data, player.versionLabel(data.versions),
                        normalize = { Normalizer.normalize(it, Normalizer.Form.NFKC) }) { page, total ->
                        progress = "已获取 $page / $total 页"
                    }
                }
                ensureActive()
                saving = true
                progress = "正在保存成绩…"
                lateinit var summary: ImportSummary
                var ratingUpdates = 0
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, logs, ratings) = batch.merge(library)
                        summary = logs
                        ratingUpdates = ratings
                        merged
                    }
                }
                val title = when {
                    summary.updated > 0 -> "游玩记录已导入"
                    ratingUpdates > 0 -> "最佳成绩已更新"
                    summary.skipped > 0 && summary.skipped == summary.fetched -> "未匹配到谱面"
                    else -> "没有新的游玩记录"
                }
                val extra = if (ratingUpdates > 0) "\nDX Pass 另更新了 $ratingUpdates 张谱面的最佳成绩。" else ""
                notice = ImportNotice(title, "${player.name} · ${games[player.game.ordinal]} · 日服$extra",
                    summary, showDuplicates = true)
            } catch (_: TimeoutCancellationException) {
                notice = ImportNotice("未检测到登录状态", "请在登录页确认已进入游戏曲库，关闭后重新检测。")
            } catch (e: CancellationException) {
                throw e
            } catch (_: OtogameExpired) {
                client.disconnect()
                notice = ImportNotice("登录已失效", "请重新登录 Otogame。")
            } catch (_: Exception) {
                notice = when {
                    saving -> ImportNotice("保存失败", "请检查目标档案和剩余存储空间。")
                    login -> ImportNotice("登录检测失败", "请检查网络和对应游戏的登录状态后重试。")
                    else -> ImportNotice("同步失败", "无法获取 Otogame 游玩记录，请检查网络或重新登录。")
                }
            } finally {
                checking?.cancel()
                checking = null
                connected = client.connected
                saving = false
                taskProfile = null
                job = null
            }
        }
        job = task
        task.start()
    }

    MochiLargeTitleScaffold(title = "从 Otogame 导入", navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("Otogame", leading = { Symbol("history") },
                subtitle = if (player.game == Game.MAIMAI) "同步最近四页日服游玩记录。有 DX Pass Rating 数据时，也会更新最佳成绩。"
                    else "同步最近四页日服游玩记录，自动跳过重复记录。")
        }
        MochiListSectionHeader("你正在操作")
        HomeProfileCard(player, best, profiles, activate, {})
        notice?.let { ImportResultCard(it) }
        MochiListSection(header = "步骤 1 · 登录",
            footer = if (!connected) "登录后进入游戏曲库，关闭浏览器即可检测登录状态。"
                else "日服档案共用本次登录。断开连接会清除应用内的授权，浏览器仍可能保持登录。") {
            MochiListRow(when {
                verifying -> "正在检测登录状态…"
                connected -> "已登录 Otogame"
                else -> "打开 Otogame 登录页面"
            }, leading = {
                if (verifying) MochiActivityIndicator(size = 20.dp)
                else MorphSymbol(if (connected) "check" else "globe")
            }, enabled = !busy, chevron = !connected && !busy, onClick = if (connected) null else ({
                    notice = null
                    browser.open(player.game.otogameUrl)
                }))
            if (connected) {
                MochiListRow("断开连接", leading = { Symbol("unlink") }, enabled = !busy, onClick = {
                    client.disconnect()
                    connected = false
                    notice = null
                })
            } else if (verifying) {
                MochiListRow("取消检测", leading = { Symbol("x") }, onClick = { job?.cancel() })
            } else if (!busy) {
                MochiListRow("重新检测登录状态", leading = { Symbol("refresh-cw") }, onClick = { runTask(true) })
            }
        }
        if (busy && !verifying) {
            MochiListSection {
                MochiListRow(progress, leading = { MochiActivityIndicator(size = 22.dp) },
                    subtitle = taskProfile?.let { "${it.name} · ${games[it.game.ordinal]} · 日服" })
            }
            if (!saving) ImportButton("取消", "x", primary = false) { job?.cancel() }
        } else if (connected) {
            MochiListSectionHeader("步骤 2 · 导入")
            if (catalog?.songs?.get(Server.JP).isNullOrEmpty()) {
                MochiListSection { MochiListRow("请先下载静态歌曲数据", onClick = staticData, chevron = true) }
            } else {
                ImportButton("同步游玩记录", "refresh-cw") { runTask(false) }
            }
        }
    }
    checking?.let { pending -> OtogameSessionCheck(taskProfile?.game ?: player.game, pending) }
    MochiBrowserSheet(browser, onDismiss = { runTask(true) })
}

// The browser and this short-lived session check share WebView's origin storage.
// Only accept an authenticated game request from the same HTTPS origin, never account API requests.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OtogameSessionCheck(game: Game, pending: CompletableDeferred<String>) {
    AndroidView(
        modifier = Modifier.size(0.dp),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.url.scheme != "https" || request.url.host != "u.otogame.net"

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                        val uri = request.url
                        if (uri.scheme == "https" && uri.host == "u.otogame.net" && uri.port in listOf(-1, 443)
                            && uri.path?.startsWith("/api/game/") == true) {
                            val auth = request.requestHeaders.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
                            if (auth != null && auth.startsWith("Bearer ", true)) pending.complete(auth)
                        }
                        return null
                    }
                }
                loadUrl(game.otogameUrl)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}
