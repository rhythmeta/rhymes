package org.rhythmeta.rhymes.ui.community

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString

internal class AliasBoardState(
    private val game: Game,
    private val user: RhythmetaUser?,
    private val api: RhythmetaClient,
    private val store: CommunityAliases,
    private val notify: (String) -> Unit,
) {
    var candidates by mutableStateOf(emptyList<AliasCandidate>())
        private set
    var mine by mutableStateOf(emptySet<Pair<String, String>>())
        private set
    var more by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var updating by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var syncError by mutableStateOf<String?>(null)
        private set
    private var offset = 0
    private val current get() = api.session.value?.user?.id == user?.id
    val busy get() = loading || updating != null

    suspend fun refresh(force: Boolean = true) = coroutineScope {
        if (busy || syncing || !current) return@coroutineScope
        launch { sync(force) }
        launch { load() }
    }

    suspend fun sync(force: Boolean) = coroutineScope {
        if (syncing) return@coroutineScope
        syncing = true
        syncError = null
        try {
            if (user != null && current) launch {
                try {
                    val rows = store.refreshPersonal(game, user.id)
                    if (current) mine = rows.filter { it.status == "approved" }
                        .mapTo(hashSetOf()) { it.songIdentifier to it.aliasText.trim().lowercase() }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // Personal labels are optional on the public board.
                }
            }
            store.refresh(game, force)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            syncError = failure.message.orEmpty()
        } finally {
            syncing = false
        }
    }

    suspend fun load(append: Boolean = false) {
        if (busy || !current || (append && !more)) return
        loading = true
        error = null
        try {
            val start = if (append) offset else 0
            val page = api.votingBoard(game, start)
            if (!current) return
            offset = start + page.size
            candidates = ((if (append) candidates else emptyList()) + page).distinctBy { it.candidateId }
            more = page.size == AliasPageSize
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (candidates.isEmpty()) error = failure.message.orEmpty()
            else notify(failure.message ?: appString(R.string.text_could_not_load_votes_or_submit_your))
        } finally {
            loading = false
        }
    }

    suspend fun update(row: AliasCandidate, support: Boolean, moderate: Boolean) {
        if (busy || !current || user == null || row !in candidates) return
        if (moderate && (!user.isAdmin || row.status != "voting" || syncing)) return
        updating = row.candidateId
        try {
            if (moderate) {
                api.moderateAlias(game, row.candidateId, support)
                candidates = candidates - row
                offset = (offset - 1).coerceAtLeast(0)
                sync(true)
            } else {
                val vote = api.voteAlias(game, row.candidateId, support)
                if (!current) return
                candidates = candidates.map {
                    if (it.candidateId != vote.candidateId) it else it.copy(
                        supportCount = vote.supportCount, opposeCount = vote.opposeCount, myVote = vote.myVote)
                }
                notify(appString(R.string.text_vote_updated))
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            notify(if (moderate) appString(R.string.text_could_not_update_nomination, failure.message.orEmpty()) else failure.message ?: appString(R.string.text_could_not_load_votes_or_submit_your))
        } finally {
            updating = null
        }
    }
}
