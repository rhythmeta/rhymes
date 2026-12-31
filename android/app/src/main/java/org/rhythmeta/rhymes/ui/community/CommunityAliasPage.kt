package org.rhythmeta.rhymes.ui.community

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import org.rhythmeta.rhymes.ui.components.jacketThumbnail
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.Jacket
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.glow.mochiPressIndication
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
        RhymesLazyPage(
            title = appString(R.string.text_community_aliases), listState = list, contentSpacing = 16.dp,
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
                }, persistentListOf(appString(R.string.text_candidates), appString(R.string.text_approved)), Modifier.fillMaxWidth())
            }
            board.syncError?.let { error ->
                item("sync-error") {
                    AliasMessage(appString(R.string.text_alias_sync_failed), appString(R.string.text_nlocal_aliases_are_still_available, error), appString(R.string.text_sync_again)) {
                        scope.launch { board.sync(true) }
                    }
                }
            }
            if (tab == 0) {
                if (user == null) item("login") {
                    AliasMessage(appString(R.string.text_sign_in_required), appString(R.string.text_sign_in_to_submit_and_vote_on), appString(R.string.text_sign_in_to_rhythmeta), login)
                }
                board.error?.let { error ->
                    item("error") {
                        AliasMessage(appString(R.string.text_could_not_load_votes_or_submit_your), error, appString(R.string.text_retry)) { scope.launch { board.load() } }
                    }
                }
                if (!pulling && (board.updating != null || (candidates.isEmpty() && board.loading))) item("candidate-progress") {
                    MochiProgressBar(Modifier.fillMaxWidth())
                }
                if (user != null && !board.loading && candidates.isEmpty() && board.error == null) item {
                    AliasMessage(appString(R.string.text_no_aliases_are_being_voted_on), appString(R.string.text_new_candidates_will_appear_here_during_their))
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
                        Text(if (board.loading) appString(R.string.text_loading) else appString(R.string.text_load_more))
                    }
                }
            } else {
                if (approved.isEmpty() && board.syncing && !pulling) item {
                    MochiProgressBar(Modifier.fillMaxWidth())
                }
                if (approved.isEmpty() && !board.syncing) item {
                    AliasMessage(appString(R.string.text_no_approved_aliases_yet), appString(R.string.text_approved_community_aliases_appear_here))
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
                                        MochiBadge(appString(R.string.text_my_submissions))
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
    val jacket = Modifier.size(46.dp).jacketThumbnail(from, 10.dp)
    MochiListRow(
        title = row?.displayTitle ?: song?.title ?: id,
        modifier = Modifier.mochiNavSource(from, 18.dp, MochiDefaults.groupedContainer()),
        subtitle = appString(R.string.text_candidates_detail, count),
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
            MochiListRow(title, subtitle = message, leading = { Symbol(if (action == appString(R.string.text_sign_in_to_rhythmeta)) "user-round" else "cloud-off") })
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
            AliasCaption(appString(R.string.text_ends, aliasDate(row.voteCloseAt, false) ?: "--"))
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
                val label = (if (selected) appString(R.string.text_cancel) else "") + if (support) appString(R.string.text_support) else appString(R.string.text_oppose)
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
        title = if (approve) appString(R.string.text_approve_this_alias_directly) else appString(R.string.text_reject_this_alias_directly), message = row.aliasText,
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction(if (approve) appString(R.string.text_mark_as_approved) else appString(R.string.text_mark_as_rejected), enabled = enabled) {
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
