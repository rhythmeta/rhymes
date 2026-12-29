package org.rhythmeta.rhymes.ui.settings.imports

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

internal data class ImportNotice(val title: String, val message: String, val summary: ImportSummary? = null, val showMatched: Boolean = false, val showDuplicates: Boolean = false)
private typealias ShowNotice = (ImportNotice?) -> Unit

internal class ImportSession(val api: ScoreImport) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    var target by mutableStateOf<Profile?>(null)
        private set
    var connected by mutableStateOf(api.connected())
        private set
    var phase by mutableStateOf("")
        private set
    var deviceCode by mutableStateOf("")
        private set
    var browserUrl by mutableStateOf<String?>(null)
    val busy get() = target != null
    var saving by mutableStateOf(false)
        private set
    var deviceUrl by mutableStateOf<String?>(null)
        private set

    fun cancel() {
        if (!saving) job?.cancel()
    }

    fun disconnect(profile: Profile, report: ShowNotice) = perform(profile, report) {
        phase = appString(R.string.text_revoking_access)
        withContext(Dispatchers.IO) { api.disconnect() }
    }

    fun start(profile: Profile, catalog: InstalledCatalog, save: suspend ((Library) -> Library) -> Unit,
              code: String? = null, report: ShowNotice) = perform(profile, report) {
        if (!connected) {
            phase = appString(R.string.text_requesting_access)
            if (api.source == ScoreSource.FISH) {
                api.authorizeFish { url, userCode ->
                    phase = appString(R.string.text_waiting_for_diving_fish)
                    deviceCode = userCode
                    deviceUrl = url
                    browserUrl = url
                }
                deviceUrl = null
                deviceCode = ""
                browserUrl = null
            } else if (code == null) {
                browserUrl = api.beginSnow()
                return@perform
            } else {
                api.exchange(code)
            }
            connected = true
        }
        phase = appString(R.string.text_fetching_scores)
        val batch = withContext(Dispatchers.Default) {
            api.fetch(profile, catalog, profile.versionLabel(catalog.versions))
        }
        ensureActive()
        saving = true
        phase = appString(R.string.text_saving_scores_detail)
        lateinit var result: ImportSummary
        save { current ->
            val (next, summary) = batch.merge(current)
            result = summary
            next
        }
        val title = when {
            result.updated > 0 -> appString(R.string.text_import_complete)
            result.fetched == 0 -> appString(R.string.text_no_scores_received)
            result.skipped == result.fetched -> appString(R.string.text_no_matching_charts)
            else -> appString(R.string.text_no_new_scores)
        }
        report(ImportNotice(title, "${profile.name} · ${games[profile.game.ordinal]} · ${profile.server.displayName}", result))
    }

    private fun perform(profile: Profile, report: ShowNotice, work: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        report(null)
        target = profile
        job = scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                browserUrl = null
                throw e
            } catch (e: Exception) {
                browserUrl = null
                val error = when (e) {
                    is DivingFishException -> e.code
                    is LxnsException -> e.code
                    else -> null
                }
                val message = when (error) {
                    "invalid_grant", "unauthorized", "missing_pkce", "expired_token" -> appString(R.string.text_authorization_expired_authorize_again)
                    "invalid_client", "unauthorized_client", "invalid_scope", "forbidden" -> appString(R.string.text_check_the_client_id_and_score_read)
                    "access_denied" -> appString(R.string.text_access_denied)
                    "invalid_code" -> appString(R.string.text_check_the_authorization_code_you_pasted)
                    "player_missing" -> appString(R.string.text_this_account_has_no_player_data_for)
                    "rate_limited" -> appString(R.string.text_too_many_requests_try_again_later)
                    "invalid_response" -> appString(R.string.text_unexpected_response_from_score_service)
                    else -> if (saving) appString(R.string.text_cannot_save_scores_check_the_target_profile) else appString(R.string.text_request_failed_check_your_connection_and_retry)
                }
                report(ImportNotice(appString(R.string.text_action_failed), message))
            } finally {
                connected = api.connected()
                deviceUrl = null
                deviceCode = ""
                phase = ""
                saving = false
                target = null
            }
        }
    }
}

@Composable
internal fun ScoreImportPage(
    session: ImportSession, player: Profile?, best: Best?, allProfiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, profiles: () -> Unit, staticData: () -> Unit,
) {
    val fish = session.api.source == ScoreSource.FISH
    val name = if (fish) appString(R.string.text_diving_fish) else appString(R.string.text_lxns)
    val target = session.target
    val catalog = LocalCatalogs.current[player?.game]
    val focus = LocalFocusManager.current
    var code by remember(session, player?.id, session.connected) { mutableStateOf("") }
    val feedback = remember(session, player?.id) { mutableStateOf<ImportNotice?>(null) }
    val report: ShowNotice = { feedback.value = it }
    var confirm by remember { mutableStateOf(false) }
    val browser = rememberMochiBrowserState()
    LaunchedEffect(session.browserUrl) {
        val url = session.browserUrl
        if (url != null) browser.open(url) else if (browser.isVisible) browser.dismiss()
    }
    MochiLargeTitleScaffold(title = name, navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow(title = if (session.connected) appString(R.string.text_authorized) else appString(R.string.text_not_authorized),
                subtitle = if (target != null && target.id != player?.id) appString(R.string.text_this_task_is_still_assigned_to, target.name, games[target.game.ordinal], target.server.displayName)
                    else appString(R.string.text_all_local_profiles_can_reuse_this_authorization),
                leading = { Symbol(if (fish) "fish" else "snowflake", size = 28) })
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        if (player == null) {
            MochiListSection {
                MochiListRow(appString(R.string.text_select_or_create_a_profile), onClick = profiles, chevron = true)
            }
        } else {
            HomeProfileCard(
                profile = player, best = best, profiles = allProfiles,
                activateProfile = activateProfile, onOpenProfiles = profiles,
            )
        }
        feedback.value?.let { ImportResultCard(it) }
        if (session.busy) {
            MochiListSection {
                MochiListRow(session.phase, leading = { MochiActivityIndicator(size = 22.dp) },
                    subtitle = session.deviceCode.takeIf { it.isNotEmpty() }?.let { appString(R.string.text_device_code, it) })
            }
            session.deviceUrl?.let { url ->
                ImportButton(appString(R.string.text_back_to_authorization), "globe", primary = false) { session.browserUrl = url }
            }
            if (!session.saving) MochiButton(onClick = session::cancel, modifier = Modifier.fillMaxWidth(),
                style = MochiButtonStyle.Tonal) { Text(appString(R.string.text_cancel)) }
        } else {
            if (player == null) return@MochiLargeTitleScaffold
            if (catalog == null || catalog.songs[player.server].isNullOrEmpty()) {
                MochiListSection {
                    MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true)
                }
                return@MochiLargeTitleScaffold
            }
            val linked = session.connected
            if (!linked && !fish) {
                MochiListSection(header = appString(R.string.text_authorization_code), footer = appString(R.string.text_authorize_in_the_in_app_browser_copy)) {
                    Box(Modifier.fillMaxWidth().padding(14.dp)) {
                        MochiTextField(code, { code = it.take(4096) }, Modifier.fillMaxWidth(), placeholder = appString(R.string.text_paste_lxns_code))
                    }
                }
            }
            if (!linked && !fish) {
                ImportButton(appString(R.string.text_open_authorization_page), "globe", primary = false) {
                    focus.clearFocus()
                    code = ""
                    val pending = session.api.pendingUrl()
                    if (pending != null) session.browserUrl = pending
                    else session.start(player, catalog, save, report = report)
                }
            }
            ImportButton(if (linked) appString(R.string.text_quick_import) else appString(R.string.text_authorize_and_import), if (linked) "refresh-cw" else "download",
                enabled = linked || fish || code.isNotBlank()) {
                focus.clearFocus()
                session.start(player, catalog, save, code.takeIf { !linked && !fish }, report)
            }
            if (linked) {
                ImportButton(appString(R.string.text_revoke_access), "unlink", primary = false) { confirm = true }
            }
        }
    }
    MochiBrowserSheet(browser, onDismiss = { session.browserUrl = null })
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = appString(R.string.text_revoke_access_detail, name),
        message = appString(R.string.text_all_profiles_on_this_device_will_need),
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction(appString(R.string.text_revoke_access), MochiDialogActionRole.Destructive) {
                confirm = false
                if (player != null) session.disconnect(player, report)
            },
        ))

}

@Composable
internal fun ImportResultCard(notice: ImportNotice) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val summary = notice.summary
    MochiListSection {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    summary == null -> Symbol("circle-alert", colors.error)
                    summary.updated > 0 -> Symbol("circle-check", colors.primary)
                    else -> Symbol("info", colors.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(notice.title, style = type.body.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface)
                    Text(notice.message, style = type.footnote, color = colors.onSurfaceVariant)
                }
            }
            if (summary != null) {
                Row(Modifier.fillMaxWidth()) {
                    val counts = buildList {
                        add((if (notice.showMatched) appString(R.string.text_read) else appString(R.string.text_fetched)) to summary.fetched)
                        if (notice.showMatched) add(appString(R.string.text_matched) to summary.fetched - summary.skipped)
                        add(appString(R.string.text_updated_detail) to summary.updated)
                        if (notice.showDuplicates) add(appString(R.string.text_duplicates) to summary.fetched - summary.skipped - summary.updated)
                        add((if (notice.showDuplicates) appString(R.string.text_unmatched) else appString(R.string.text_skipped)) to summary.skipped)
                    }
                    for ((label, count) in counts) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(count.toString(), style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (label == appString(R.string.text_updated_detail) && count > 0) colors.primary else colors.onSurface)
                            Text(label, style = type.footnote, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (summary.skipped > 0) {
                    Text(appString(R.string.text_some_scores_are_invalid_or_have_no),
                        style = type.footnote, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun ImportButton(label: String, icon: String, primary: Boolean = true, enabled: Boolean = true, click: () -> Unit) {
    val colors = MochiTheme.colorScheme
    MochiButton(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        style = if (primary) MochiButtonStyle.Filled else MochiButtonStyle.Tonal) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(icon, if (primary) colors.onPrimary else colors.primary, 20)
            Text(label)
        }
    }
}
