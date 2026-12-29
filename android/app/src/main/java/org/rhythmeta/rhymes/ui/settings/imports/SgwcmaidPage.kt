package org.rhythmeta.rhymes.ui.settings.imports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.PlayerAvatar
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun SgwcmaidPage(
    service: SgwcmaidImport, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit, code: String, changeCode: (String) -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val latestCode by rememberUpdatedState(code)
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    var binding by remember(player.id) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var confirm by remember(player.id) { mutableStateOf(false) }
    var province by remember { mutableStateOf(service.province) }
    val provinces by produceState(emptyList<SgwcmaidProvince>(), service) { value = service.provinces() }
    var target by remember { mutableStateOf<Profile?>(null) }
    val busy = target != null
    LaunchedEffect(player.id, revision) { binding = service.playerName(player.id) }

    fun start(token: String?) {
        if (target != null || catalog == null) return
        focus.clearFocus()
        target = player
        notice = null
        scope.launch {
            var saving = false
            try {
                val batch = service.fetch(player, catalog, player.versionLabel(catalog.versions), token)
                if (token != null && SgwcmaidDeepLink.extractCode(latestCode) == token) changeCode("")
                saving = true
                lateinit var result: ImportSummary
                ensureActive()
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, summary) = batch.merge(library)
                        result = summary
                        merged
                    }
                }
                val title = when {
                    result.updated > 0 -> appString(R.string.text_import_complete)
                    result.fetched == 0 -> appString(R.string.text_no_scores_received)
                    result.fetched == result.skipped -> appString(R.string.text_no_matching_charts)
                    else -> appString(R.string.text_no_new_scores)
                }
                notice = ImportNotice(title, appString(R.string.text_profile_maimai_china, player.name), result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val code = (e as? DirectImportException)?.code.orEmpty()
                val message = if (saving) appString(R.string.text_cannot_save_scores_check_the_target_profile) else when (code) {
                    "chime_keychip_missing" -> appString(R.string.sgwcmaid_error_keychipmissing)
                    "chime_empty_credentials" -> appString(R.string.sgwcmaid_error_credentials)
                    "sgwcmaid_not_configured" -> appString(R.string.text_missing_sgwcmaid_configuration)
                    "chime_code_invalid_or_expired", "invalid_sgwcmaid" -> appString(R.string.text_invalid_or_expired_code_scan_again)
                    "chime_code_already_used" -> appString(R.string.text_code_already_used_scan_again)
                    "sgwcmaid_binding_invalid" -> appString(R.string.text_linked_player_not_found_unlink_and_scan)
                    "game_account_already_logged_in", "game_login_100" -> appString(R.string.sgwcmaid_error_sessionbusy)
                    else -> appString(when {
                        e is java.net.SocketTimeoutException || code == "chime_timeout" -> R.string.sgwcmaid_error_timeout
                        e is java.io.IOException || code == "chime_network" -> R.string.sgwcmaid_error_network
                        code.startsWith("game_login_") -> R.string.sgwcmaid_error_login
                        else -> R.string.sgwcmaid_error_service
                    })
                }
                notice = ImportNotice(appString(R.string.text_import_failed), message)
            } finally {
                revision++
                target = null
            }
        }
    }

    MochiLargeTitleScaffold(title = appString(R.string.text_import_through_sgwcmaid), navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("SGWCMAID", subtitle = appString(R.string.text_scan_the_qr_code_in_scan_or),
                leading = { Symbol("qr-code") })
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        HomeProfileCard(player, best, profiles, activate, {})
        notice?.let { ImportResultCard(it) }
        if (busy) {
            MochiListSection {
                MochiListRow(appString(R.string.text_importing_scores), subtitle = target?.name,
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
            return@MochiLargeTitleScaffold
        }
        if (catalog?.songs?.get(Server.CN).isNullOrEmpty()) {
            MochiListSection { MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true) }
            return@MochiLargeTitleScaffold
        }
        binding?.let { name ->
            MochiListSection(header = appString(R.string.text_bound_player), footer = appString(R.string.text_quick_import_uses_rival_to_update_achievement)) {
                MochiListRow(name.ifBlank { appString(R.string.text_sgwcmaid_player) }, leading = { Symbol("user") })
                MochiListRow(appString(R.string.text_unbind), leading = { Symbol("unlink") }, onClick = { confirm = true })
            }
            ImportButton(appString(R.string.text_quick_import), "refresh-cw") { start(null) }
        }
        if (provinces.isNotEmpty()) {
            MochiListSection(header = appString(R.string.text_cabinet_region)) {
                OptionRow(appString(R.string.text_region), "map-pin", listOf(appString(R.string.text_automatic_all_regions)) + provinces.map { it.name },
                    provinces.indexOfFirst { it.id == province } + 1) { index ->
                    province = provinces.getOrNull(index - 1)?.id
                    service.province = province
                }
            }
        }
        val token = remember(code) { SgwcmaidDeepLink.extractCode(code) }
        val hint = when {
            code.isNotBlank() && token == null -> R.string.text_enter_the_full_sgwcmaid_code_or_cabinet
            binding != null -> R.string.sgwcmaid_rebind
            else -> R.string.sgwcmaid_bind
        }
        MochiListSection(header = appString(R.string.text_sgwcmaid_code_detail),
            footer = appString(R.string.sgwcmaid_input_footer) + "\n" + appString(hint)) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                MochiTextField(code, { changeCode(it.take(8192)) }, Modifier.fillMaxWidth(),
                    placeholder = appString(R.string.text_paste_code_or_qr_link), singleLine = false, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    textStyle = MochiTheme.textStyles.body.copy(fontFamily = FontFamily.Monospace))
            }
        }
        ImportButton(appString(R.string.sgwcmaid_action_import), "download", enabled = token != null) { token?.let { start(it) } }
    }
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false }, title = appString(R.string.text_unlink_player),
        message = appString(R.string.text_only_this_profile_will_be_unlinked_imported),
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction(appString(R.string.text_unbind), MochiDialogActionRole.Destructive) {
                confirm = false
                scope.launch {
                    try {
                        service.unbind(player.id)
                        binding = null
                        notice = null
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { notice = ImportNotice(appString(R.string.text_could_not_unlink_player), appString(R.string.text_try_again_later)) }
                }
            },
        ))
}

@Composable
internal fun SgwcmaidProfilePicker(
    profiles: List<Profile>, activate: suspend (String) -> Boolean, back: () -> Unit, create: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    MochiLargeTitleScaffold(appString(R.string.text_import_through_sgwcmaid), navigationIcon = { MochiBackButton(onClick = back) }) {
        MochiListSection(header = appString(R.string.text_choose_a_maimai_china_profile), footer = if (failed) appString(R.string.text_could_not_switch_profiles_try_again) else null) {
            profiles.forEach { profile ->
                MochiListRow(profile.name, subtitle = profile.title.takeIf { it.isNotBlank() },
                    leading = { PlayerAvatar(profile.avatarFile, 36.dp) },
                    onClick = { scope.launch { failed = !activate(profile.id) } })
            }
            if (profiles.isEmpty()) MochiListRow(appString(R.string.text_create_profile), onClick = create, chevron = true)
        }
    }
}
