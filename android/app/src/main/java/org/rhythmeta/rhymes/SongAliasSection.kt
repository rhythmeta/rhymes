package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiTheme

internal class SongAliasState(
    private val game: Game, val songId: String, val owner: String?,
    private val api: RhythmetaClient, private val store: CommunityAliases,
) {
    var draft by mutableStateOf("")
    var used by mutableStateOf<Int?>(null)
        private set
    var candidates by mutableStateOf(emptyList<AliasCandidate>())
        private set
    var failed by mutableStateOf(false)
        private set
    var sending by mutableStateOf(false)
        private set
    private var loading by mutableStateOf(false)
    private val current get() = owner == api.session.value?.user?.id
    val canSubmit get() = owner != null && current && !loading && !sending &&
        draft.trim().length in 1..CommunityAliasMaxLength && (used ?: 0) < CommunityAliasDailyQuota

    suspend fun refresh(force: Boolean = false) = coroutineScope {
        if (loading || sending || !current) return@coroutineScope
        failed = false
        launch { attempt { store.refresh(game, force) } }
        if (owner != null) refreshMine(owner)
    }

    private suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }

    private suspend fun refreshMine(user: String) {
        loading = true
        try {
            coroutineScope {
                launch { attempt { candidates = store.refreshPersonal(game, user, songId) } }
                launch { attempt { used = api.aliasDailyCount(game) } }
            }
        } finally {
            loading = false
        }
    }

    suspend fun submit(notify: (String) -> Unit) {
        val user = owner ?: return
        if (!canSubmit) return
        val alias = draft.trim()
        sending = true
        try {
            val result = api.submitAlias(game, songId, alias)
            if (!current) return
            val remaining = result.quotaRemaining
            used = when {
                remaining != null -> (CommunityAliasDailyQuota - remaining).coerceIn(0, CommunityAliasDailyQuota)
                result.status == "quota_exceeded" -> CommunityAliasDailyQuota
                else -> used
            }
            if (result.status == "created") {
                store.submitted(game, user, songId, alias)
                draft = ""
                notify(result.displayMessage)
                refreshMine(user)
            } else {
                val detail = result.similarAliases.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "\n相似别名：").orEmpty()
                notify(result.displayMessage + detail)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (current) notify("投稿失败，请稍后重试。")
        } finally {
            sending = false
        }
    }
}

@Composable
internal fun SongAliasSection(
    state: SongAliasState, approved: Int, openAliases: () -> Unit, login: () -> Unit,
    scope: CoroutineScope, notify: (String) -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val focus = LocalFocusManager.current
    var expanded by rememberSaveable(state.songId, state.owner) { mutableStateOf(false) }
    fun submit() {
        if (!state.canSubmit) return
        focus.clearFocus()
        scope.launch { state.submit(notify) }
    }
    MochiListSection {
        MochiListRow("社区别名", subtitle = if (approved == 0) "暂无已通过的别名" else "$approved 个已通过别名",
            chevron = true, onClick = openAliases)
        if (state.owner == null) {
            MochiListRow("登录后可以投稿和参与社区别名投票", onClick = login, chevron = true,
                leading = { Symbol("user-round") })
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("今日已投稿：${state.used ?: "—"}/$CommunityAliasDailyQuota",
                    style = type.footnote, color = colors.onSurfaceVariant)
                val used = state.used ?: 0
                MochiProgressBar(used.toFloat() / CommunityAliasDailyQuota, height = 6.dp,
                    color = when {
                        used >= CommunityAliasDailyQuota -> colors.error
                        used == CommunityAliasDailyQuota - 1 -> Color(0xFFE59A3A)
                        else -> colors.primary
                    })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MochiTextField(state.draft, { state.draft = it.take(CommunityAliasMaxLength) },
                        Modifier.weight(1f), placeholder = "输入新别名", enabled = !state.sending,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }))
                    MochiIconButton(onClick = ::submit, enabled = state.canSubmit, size = 46.dp,
                        style = MochiButtonStyle.Filled) {
                        if (state.sending) MochiActivityIndicator(size = 18.dp)
                        else Symbol("send", colors.onPrimary, 19, "提交别名")
                    }
                }
                val rows = state.candidates
                if (rows.isNotEmpty()) {
                    Text("我的投稿", style = type.subhead.copy(fontWeight = FontWeight.SemiBold))
                    (if (expanded) rows else rows.take(4)).forEach { row ->
                        val (label, tint) = when (row.status) {
                            "pool_private", "voting" -> "投票中" to colors.primary
                            "approved" -> "已通过" to if (colors.isDark) Color(0xFF62CE89) else Color(0xFF24834B)
                            "rejected" -> "已拒绝" to colors.error
                            else -> "未知" to colors.onSurfaceVariant
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(row.aliasText, Modifier.weight(1f), style = type.subhead)
                            MochiBadge(label, color = tint.copy(alpha = .12f), contentColor = tint)
                        }
                    }
                }
            }
            if (state.candidates.size > 4) MochiListRow(if (expanded) "收起" else "查看全部 ${state.candidates.size} 条",
                onClick = { expanded = !expanded }, trailing = { MorphSymbol(if (expanded) "chevron-up" else "chevron-down") })
        }
        if (state.failed) MochiListRow("社区别名同步失败，点击重试", destructive = true,
            onClick = { scope.launch { state.refresh(true) } })
    }
}
