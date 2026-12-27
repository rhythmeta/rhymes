package org.rhythmeta.rhymes

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.Role
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.effect.content.MochiBlurText
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun CommunityAliasPage(
    profile: Profile?, api: RhythmetaClient, store: CommunityAliases, back: () -> Unit,
    login: () -> Unit, showSong: (String, String) -> Unit,
) {
    val game = profile?.game ?: Game.MAIMAI
    val catalog = LocalCatalogs.current[game]
    val session by api.session.collectAsState()
    val user = session?.user
    val songs = remember(profile, catalog) {
        catalog?.songs?.get(profile?.server ?: Server.JP).orEmpty().associateBy { it.id }
    }
    val toast = rememberMochiToastState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    key(game, user?.id, user?.isAdmin) {
        val scope = rememberCoroutineScope()
        val board = remember { AliasBoardState(game, user, api, store) { toast.show(it) } }
        var pulling by remember { mutableStateOf(false) }
        LaunchedEffect(board) { board.refresh(false) }
        val candidates = remember(board.candidates, songs) {
            board.candidates.groupBy { it.songIdentifier }.entries.sortedBy { songs[it.key]?.title?.lowercase() ?: it.key }
        }
        val rows = store.approved[game].orEmpty()
        val approved = remember(rows, songs) {
            rows.sortedByDescending { it.approvedAt.orEmpty() }.groupBy { it.songIdentifier }
                .entries.sortedWith(compareByDescending<Map.Entry<String, List<CommunityAliasSyncRow>>> {
                    it.value.first().approvedAt.orEmpty()
                }.thenBy { songs[it.key]?.title?.lowercase() ?: it.key.lowercase() })
        }
        MochiLazyLargeTitleScaffold(
            title = "社区别名", listState = list, contentSpacing = 16.dp,
            navigationIcon = { MochiBackButton(onClick = back) },
            onRefresh = {
                pulling = true
                try {
                    board.refresh()
                } finally {
                    pulling = false
                }
            },
        ) {
            item("tabs") {
                MochiSegmentedControl(tab, {
                    tab = it
                    scope.launch { list.scrollToItem(0) }
                }, persistentListOf("候选", "已通过"), Modifier.fillMaxWidth())
            }
            board.syncError?.let { error ->
                item("sync-error") {
                    AliasMessage("别名同步失败", "$error\n已有的本地别名仍可使用。", "重新同步") {
                        scope.launch { board.sync(true) }
                    }
                }
            }
            if (tab == 0) {
                if (user == null) item("login") {
                    AliasMessage("需要登录", "登录后可以投稿和参与社区别名投票。", "登录 Rhythmeta", login)
                }
                board.error?.let { error ->
                    item("error") {
                        AliasMessage("加载或投票失败", error, "重试") { scope.launch { board.load() } }
                    }
                }
                if (!pulling && (board.updating != null || (candidates.isEmpty() && board.loading))) item("candidate-progress") {
                    MochiProgressBar(Modifier.fillMaxWidth())
                }
                if (user != null && !board.loading && candidates.isEmpty() && board.error == null) item {
                    AliasMessage("当前没有投票中的候选别名", "新的候选别名会在公示期显示于此。")
                }
                candidates.forEach { (id, entries) ->
                    mochiListSection("candidates:${id.length}:$id") {
                        row("header") { AliasHeader(profile, catalog, songs[id], id, entries.size, showSong) }
                        rows(entries.size, key = { entries[it].candidateId }) { index ->
                            val candidate = entries[index]
                            CandidateRow(candidate, user != null && !board.busy, board.updating == candidate.candidateId,
                                user?.isAdmin == true && !board.syncing) { support, moderate ->
                                scope.launch { board.update(candidate, support, moderate) }
                            }
                        }
                    }
                }
                if (board.more) item("more") {
                    MochiButton(onClick = { scope.launch { board.load(true) } },
                        enabled = !board.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (board.loading) "正在加载…" else "加载更多")
                    }
                }
            } else {
                if (approved.isEmpty() && board.syncing && !pulling) item {
                    MochiProgressBar(Modifier.fillMaxWidth())
                }
                if (approved.isEmpty() && !board.syncing) item {
                    AliasMessage("暂无已通过的别名", "通过审核的社区别名会显示在这里。")
                }
                approved.forEach { (id, entries) ->
                    mochiListSection("approved:${id.length}:$id") {
                        row("header") { AliasHeader(profile, catalog, songs[id], id, entries.size, showSong) }
                        rows(entries.size, key = { "alias:${entries[it].aliasText}" }) { index ->
                            val alias = entries[index]
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AliasTitle(alias.aliasText, Modifier.weight(1f))
                                    if ((id to alias.aliasText.lowercase()) in board.mine) {
                                        MochiBadge("我投稿的")
                                    }
                                }
                                aliasDate(alias.approvedAt, true)?.let { AliasCaption(it) }
                            }
                        }
                    }
                }
            }
        }
    }
    MochiToastHost(toast)
}

@Composable
private fun AliasHeader(
    profile: Profile?, catalog: InstalledCatalog?, song: CatalogSong?, id: String, count: Int,
    open: (String, String) -> Unit,
) {
    val row = remember(profile, catalog, song) {
        if (profile != null && catalog != null) song?.asRow(profile, catalog) else null
    }
    val from = "alias:$id"
    val jacket = Modifier.size(46.dp).clip(MochiRoundedRectangle(10.dp))
    MochiListRow(
        title = row?.displayTitle ?: song?.title ?: id,
        modifier = Modifier.mochiNavSource(from, 18.dp, MochiDefaults.groupedContainer()),
        subtitle = "$count 个候选别名",
        leadingStyle = MochiListLeadingStyle.Tile, leadingSize = 46.dp,
        leading = { if (row != null) Jacket(row, jacket) else Symbol("music") },
        onClick = row?.let { { open(it.source, from) } }, chevron = row != null,
    )
}

@Composable
private fun AliasTitle(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold))
}

@Composable
private fun AliasCaption(value: String) {
    Text(value, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AliasMessage(title: String, message: String, action: String? = null, click: () -> Unit = {}) {
    if (action == null) {
        MochiEmptyState(title, Modifier.padding(top = 48.dp), message = message,
            icon = { Symbol("messages-square", size = 44) })
    } else {
        MochiListSection {
            MochiListRow(title, subtitle = message, leading = { Symbol(if (action == "登录 Rhythmeta") "user-round" else "cloud-off") })
            MochiListRow(action, onClick = click, chevron = true)
        }
    }
}

@Composable
private fun CandidateRow(
    row: AliasCandidate, enabled: Boolean, updating: Boolean, admin: Boolean,
    update: (support: Boolean, moderate: Boolean) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    var approve by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AliasTitle(row.aliasText, Modifier.weight(1f))
            AliasCaption("截止 ${aliasDate(row.voteCloseAt, false) ?: "--"}")
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            for (support in listOf(true, false)) {
                val selected = row.myVote == if (support) 1 else -1
                val colors = MochiTheme.colorScheme
                val accent = if (support) colors.primary else colors.error
                val tint = when {
                    selected -> if (support) colors.onPrimary else colors.onError
                    !enabled && !updating -> colors.onSurfaceVariant
                    else -> accent
                }
                val label = (if (selected) "取消" else "") + if (support) "支持" else "反对"
                Row(Modifier.weight(1f).clip(MochiCapsule)
                    .background(if (selected) accent else accent.copy(alpha = .10f))
                    .combinedClickable(enabled = enabled, interactionSource = null,
                        indication = mochiPressIndication(MochiCapsule), role = Role.Button,
                        onClick = { update(support, false) },
                        onLongClick = if (admin) ({ approve = support; confirm = true }) else null)
                    .heightIn(min = 42.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                    Symbol(if (support) "thumbs-up" else "thumbs-down", tint, 17)
                    val style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold)
                    val count = if (support) row.supportCount else row.opposeCount
                    MochiBlurText("$label $count", color = tint, style = style, maxLines = 1, minFontScale = .8f)
                }
            }
        }
    }
    if (admin) MochiDialog(visible = confirm, onDismissRequest = { confirm = false },
        title = if (approve) "直接通过这个别名？" else "直接拒绝这个别名？", message = row.aliasText,
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction(if (approve) "设为通过" else "设为拒绝", enabled = enabled) {
                confirm = false
                update(approve, true)
            },
        ))
}

private fun aliasDate(value: String?, approved: Boolean): String? = value?.let {
    runCatching {
        val formatter = if (approved) DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        Instant.parse(it).atZone(ZoneId.systemDefault()).format(formatter)
    }.getOrNull()
}
