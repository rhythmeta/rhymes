package org.rhythmeta.rhymes.ui.settings.imports

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import org.rhythmeta.rhymes.wahlap.NetLinks
import org.rhythmeta.rhymes.wahlap.WahlapCapture
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun WahlapImportPage(
    client: WahlapClient,
    player: Profile?,
    best: Best?,
    profiles: List<Profile>,
    activate: suspend (String) -> Boolean,
    save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit,
    openProfiles: () -> Unit,
    staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.CHUNITHM]
    val switchableProfiles = remember(profiles) {
        profiles.filter { it.game == Game.CHUNITHM && it.server == Server.CN }
    }
    MochiLargeTitleScaffold(title = appString(R.string.text_import_from_net), navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow(
                title = "CHUNITHM NET",
                subtitle = appString(R.string.text_authorize_via_wechat_to_read_best_scores),
                leading = { Symbol("shield-check") },
            )
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        HomeProfileCard(player, best, switchableProfiles, activate, openProfiles)
        if (!WahlapImportPolicy.isEligible(player)) {
            MochiListSection(
                header = appString(R.string.text_chunithm_china_profile_required),
                footer = appString(R.string.text_current_profile, player?.let { "${it.name} · ${games[it.game.ordinal]} · ${it.server.displayName}" } ?: appString(R.string.text_not_selected)),
            ) {
                MochiListRow(appString(R.string.text_choose_or_create_profile), leading = { Symbol("users-round") },
                    onClick = openProfiles, chevron = true)
            }
            return@MochiLargeTitleScaffold
        }
        val target = player ?: return@MochiLargeTitleScaffold
        key(target.id) {
            WahlapImportContent(client, target, catalog, save, staticData)
        }
    }
}

@Composable
private fun WahlapImportContent(
    client: WahlapClient,
    profile: Profile,
    catalog: InstalledCatalog?,
    save: suspend ((Library) -> Library) -> Unit,
    staticData: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestProfile by rememberUpdatedState(profile)
    val latestCatalog by rememberUpdatedState(catalog)
    val latestSave by rememberUpdatedState(save)
    val controller = remember(profile.id, client, scope) {
        WahlapImportController(client, scope) { _, payload ->
            val installed = latestCatalog ?: throw WahlapException("catalog_empty")
            val player = latestProfile
            val batch = WahlapImportPolicy.batch(
                payload, player, installed, player.versionLabel(installed.versions),
            )
            lateinit var summary: ImportSummary
            try {
                withContext(NonCancellable) {
                    latestSave { library ->
                        val (next, result) = batch.merge(library)
                        summary = result
                        next
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw WahlapException("save_failed")
            }
            WahlapImportResult(summary, batch.skippedTitles)
        }
    }
    LaunchedEffect(profile.id, profile.server) {
        controller.selectProfile(profile.id, profile.server)
    }
    var active by remember { mutableStateOf(true) }
    DisposableEffect(controller) {
        onDispose {
            active = false
            val session = controller.state.value
            controller.cancel()
            if (!session.busy || session.saving) WahlapCapture.stop(context)
        }
    }
    val state by controller.state.collectAsState()
    val phase by WahlapCapture.phase.collectAsState()
    val catalogReady = !catalog?.songs?.get(Server.CN).isNullOrEmpty()
    val ready = state.eligible && state.profileId == profile.id && catalogReady && active
    var captureError by remember(profile.id) { mutableStateOf<String?>(null) }
    var copied by remember(phase) { mutableStateOf(false) }
    var pendingProfile by remember(profile.id) { mutableStateOf<String?>(null) }

    fun stopCapture() {
        val session = controller.state.value
        controller.cancel()
        // 正在读取成绩时先让微信进度页收到取消结果，由抓取会话自行收尾。
        if (!session.busy || session.saving) WahlapCapture.stop(context)
    }

    fun launchCapture() {
        if (!ready || !active) return
        captureError = null
        copied = false
        WahlapCapture.start(
            context, controller.state,
            authUrlSupplier = { runBlocking { controller.authorizationUrl() } },
            onAuthCaptured = { url ->
                controller.captureAuthUrl(profile.id, url)
                controller.importScores()
            },
            onError = { message ->
                captureError = message
                stopCapture()
            },
        )
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingProfile
        pendingProfile = null
        if (!active || pending != profile.id) return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) launchCapture()
        else captureError = appString(R.string.text_vpn_permission_is_required_to_start_the)
    }

    fun requestStart() {
        if (!ready || pendingProfile != null || WahlapCapture.phase.value != WahlapCapture.Phase.Off) return
        controller.disconnect()
        captureError = null
        copied = false
        if (context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT) == null) {
            captureError = appString(R.string.text_cannot_open_wechat_check_that_it_is)
            return
        }
        val intent = WahlapCapture.prepareIntent(context)
        if (intent == null) launchCapture()
        else {
            pendingProfile = profile.id
            permission.launch(intent)
        }
    }

    fun openWeChat() {
        if (phase != WahlapCapture.Phase.VpnActive) return
        runCatching {
            context.startActivity(checkNotNull(context.packageManager.getLaunchIntentForPackage(NetLinks.WECHAT)))
        }.onFailure {
            captureError = appString(R.string.text_cannot_open_wechat_check_that_it_is)
            stopCapture()
        }
    }

    val waitingForWeChat = phase == WahlapCapture.Phase.VpnActive && !state.busy && !state.cancelled &&
        state.result == null && state.error == null && captureError == null
    val failure = captureError ?: state.error
    val result = state.result
    if (result != null) {
        val summary = result.summary
        val title = when {
            summary.updated > 0 -> appString(R.string.text_import_complete)
            summary.fetched == 0 -> appString(R.string.text_no_scores_received)
            summary.skipped == summary.fetched -> appString(R.string.text_no_matching_charts)
            else -> appString(R.string.text_no_new_scores)
        }
        ImportResultCard(ImportNotice(title, appString(R.string.text_profile_chunithm_china, profile.name), summary))
        if (result.skippedTitles.isNotEmpty()) {
            MochiListSection(
                header = appString(R.string.text_unmatched_songs),
                footer = appString(R.string.text_total_the_library_may_be_out_of, result.skippedTitles.size),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        result.skippedTitles.joinToString("\n"),
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (failure != null) ImportResultCard(ImportNotice(appString(R.string.text_import_failed), failure))
    if (!catalogReady) {
        MochiListSection {
            MochiListRow(appString(R.string.text_download_song_data_first), subtitle = appString(R.string.text_download_the_chunithm_china_library_to_match),
                leading = { Symbol("download") }, onClick = staticData, chevron = true)
        }
        return
    }
    MochiListSectionHeader(appString(R.string.text_step_1_local_service))
    MochiListSection(
        footer = if (phase == WahlapCapture.Phase.Off)
            appString(R.string.text_import_temporarily_enables_a_local_vpn_for) else null,
    ) {
        MochiListRow(
            title = when {
                state.busy && state.saving -> appString(R.string.text_saving_scores_detail)
                state.busy -> appString(R.string.text_local_service_running)
                phase == WahlapCapture.Phase.VpnActive && waitingForWeChat -> appString(R.string.text_waiting_for_wechat)
                phase == WahlapCapture.Phase.VpnActive -> appString(R.string.text_local_service_running)
                phase == WahlapCapture.Phase.Starting -> appString(R.string.text_starting_local_service)
                else -> appString(R.string.text_local_service_stopped)
            },
            subtitle = when {
                state.busy && state.saving -> appString(R.string.text_saving_best_scores_to_the_current_profile)
                state.busy -> appString(R.string.text_reading_six_difficulty_pages_stay_connected)
                waitingForWeChat -> appString(R.string.text_use_the_link_below_to_authorize_in)
                phase == WahlapCapture.Phase.VpnActive -> appString(R.string.text_finishing_import_or_stopping_service)
                phase == WahlapCapture.Phase.Starting -> appString(R.string.text_starting_the_local_vpn_and_capture_service)
                else -> appString(R.string.text_start_the_service_when_ready_then_authorize)
            },
            leading = {
                if (phase == WahlapCapture.Phase.Starting || state.busy) {
                    MochiActivityIndicator(size = 22.dp)
                } else {
                    MorphSymbol(if (phase == WahlapCapture.Phase.VpnActive) "shield-check" else "shield")
                }
            },
        )
    }
    if (state.busy) {
        MochiListSection(header = appString(R.string.text_importing_detail)) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiActivityIndicator(size = 20.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (state.saving) appString(R.string.text_saving_scores) else appString(R.string.text_reading_net_scores),
                            style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Text(
                            if (state.saving) appString(R.string.text_saving_to_the_current_profile_please_wait)
                            else appString(R.string.text_fetched_pages, state.page.coerceAtLeast(0), state.totalPages),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                MochiProgressBar(
                    progress = state.page.toFloat() / state.totalPages.coerceAtLeast(1),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else if (phase == WahlapCapture.Phase.Off) {
        ImportButton(
            if (result != null || failure != null) appString(R.string.text_restart_service) else appString(R.string.text_start_service),
            "shield",
            enabled = ready && pendingProfile == null,
        ) { requestStart() }
    } else {
        ImportButton(appString(R.string.text_stop_service), "x", primary = false) { stopCapture() }
    }
    if (state.busy && !state.saving) {
        ImportButton(appString(R.string.text_cancel_import), "x", primary = false) { stopCapture() }
    }
    if (waitingForWeChat) {
        MochiListSection(
            header = appString(R.string.text_step_2_wechat_authorization),
            footer = appString(R.string.text_send_the_link_to_file_transfer_in),
        ) {
            MochiListRow(
                title = if (copied) appString(R.string.text_authorization_link_copied) else appString(R.string.text_copy_authorization_link),
                subtitle = NetLinks.ENTRY,
                leading = { MorphSymbol(if (copied) "check" else "copy") },
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("NET", NetLinks.ENTRY))
                    copied = true
                },
            )
            MochiListRow(
                title = appString(R.string.text_open_wechat),
                subtitle = appString(R.string.text_send_to_file_transfer_then_open_the),
                leading = { Symbol("message-circle") },
                onClick = ::openWeChat,
            )
        }
    }
}
