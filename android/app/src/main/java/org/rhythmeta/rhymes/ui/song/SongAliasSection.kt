package org.rhythmeta.rhymes.ui.song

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
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.community.CommunityAliases
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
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
                val detail = result.similarAliases.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = appString(R.string.text_nsimilar_aliases)).orEmpty()
                notify(result.displayMessage + detail)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (current) notify(appString(R.string.text_submission_failed_try_again_later))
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
        MochiListRow(appString(R.string.text_community_aliases), subtitle = if (approved == 0) appString(R.string.text_no_approved_aliases_yet) else appString(R.string.text_approved_aliases, approved),
            chevron = true, onClick = openAliases)
        if (state.owner == null) {
            MochiListRow(appString(R.string.text_sign_in_to_submit_and_vote_on_detail), onClick = login, chevron = true,
                leading = { Symbol("user-round") })
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(appString(R.string.text_submitted_today, state.used ?: "—", CommunityAliasDailyQuota),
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
                        Modifier.weight(1f), placeholder = appString(R.string.text_enter_a_new_alias), enabled = !state.sending,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }))
                    MochiIconButton(onClick = ::submit, enabled = state.canSubmit, size = 46.dp,
                        style = MochiButtonStyle.Filled) {
                        if (state.sending) MochiActivityIndicator(size = 18.dp)
                        else Symbol("send", colors.onPrimary, 19, appString(R.string.text_submit_alias))
                    }
                }
                val rows = state.candidates
                if (rows.isNotEmpty()) {
                    Text(appString(R.string.text_my_submissions_detail), style = type.subhead.copy(fontWeight = FontWeight.SemiBold))
                    (if (expanded) rows else rows.take(4)).forEach { row ->
                        val (label, tint) = when (row.status) {
                            "pool_private", "voting" -> appString(R.string.text_voting) to colors.primary
                            "approved" -> appString(R.string.text_approved) to if (colors.isDark) Color(0xFF62CE89) else Color(0xFF24834B)
                            "rejected" -> appString(R.string.text_rejected) to colors.error
                            else -> appString(R.string.text_unknown) to colors.onSurfaceVariant
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(row.aliasText, Modifier.weight(1f), style = type.subhead)
                            MochiBadge(label, color = tint.copy(alpha = .12f), contentColor = tint)
                        }
                    }
                }
            }
            if (state.candidates.size > 4) MochiListRow(if (expanded) appString(R.string.text_collapse) else appString(R.string.text_view_all, state.candidates.size),
                onClick = { expanded = !expanded }, trailing = { MorphSymbol(if (expanded) "chevron-up" else "chevron-down") })
        }
        if (state.failed) MochiListRow(appString(R.string.text_alias_sync_failed_tap_to_retry), destructive = true,
            onClick = { scope.launch { state.refresh(true) } })
    }
}
