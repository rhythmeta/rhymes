package org.rhythmeta.rhymes.ui.settings.imports

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.nfc.NfcCardRead
import org.rhythmeta.rhymes.core.nfc.rememberNfcCardScanner
import org.rhythmeta.rhymes.ui.components.PlayerAvatar
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.OptionRow
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

private enum class NfcStatus { Idle, Listening, Done, Failed, Unsupported, Disabled }

/**
 * International-server (`SDGA`) score import.
 *
 * The credential is a card identifier, not a QR code: `IDm [PMm]` for a FeliCa card or a
 * 20-digit `AccessCode [M1 UID]`. The country/arcade pickers choose which cabinet's keychip
 * performs the login; leaving them on automatic rotates through the whole catalog.
 */
@Composable
internal fun SdgaPage(
    service: SdgaImport, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val app = context.applicationContext as RhymesApplication

    var credential by rememberSaveable(player.id) { mutableStateOf("") }
    var extra by rememberSaveable(player.id) { mutableStateOf("") }
    var country by remember(player.id) { mutableStateOf(service.country) }
    var placeId by remember(player.id) { mutableStateOf(service.placeId) }
    var places by remember(player.id) { mutableStateOf(service.places(country)) }
    var saved by remember(player.id) { mutableStateOf(service.savedCredential(player.id)) }
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    var target by remember { mutableStateOf<Profile?>(null) }
    var confirmForget by remember(player.id) { mutableStateOf(false) }

    var egress by remember { mutableStateOf<EgressIp?>(null) }
    var egressLoading by remember { mutableStateOf(false) }
    var egressFailed by remember { mutableStateOf(false) }
    var egressRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(egressRevision) {
        egressLoading = true
        val info = runCatching { app.egress.resolve(force = egressRevision > 0) }.getOrNull()
        egress = info
        egressFailed = info == null
        egressLoading = false
    }

    var nfcListening by remember { mutableStateOf(false) }
    var nfcStatus by remember { mutableStateOf(NfcStatus.Idle) }
    // Reader mode is tied to the foreground screen: leaving it must stop the radio and
    // reset the button, otherwise the next screen would show "stop reading" for nothing.
    val nfcScanner = rememberNfcCardScanner { result ->
        when (result) {
            is NfcCardRead.Credential -> {
                credential = result.card
                extra = result.extra.orEmpty()
            }
            is NfcCardRead.MifareUid -> extra = result.uid
            NfcCardRead.Unsupported -> nfcStatus = NfcStatus.Failed
        }
        if (result !is NfcCardRead.Unsupported) nfcStatus = NfcStatus.Done
        nfcListening = false
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                nfcScanner?.stop()
                nfcListening = false
                if (nfcStatus == NfcStatus.Listening) nfcStatus = NfcStatus.Idle
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun toggleNfc() {
        val scanner = nfcScanner ?: return
        if (nfcListening) {
            scanner.stop()
            nfcListening = false
            nfcStatus = NfcStatus.Idle
            return
        }
        if (!scanner.supported) {
            nfcStatus = NfcStatus.Unsupported
            return
        }
        if (!scanner.enabled) {
            nfcStatus = NfcStatus.Disabled
            return
        }
        nfcListening = scanner.start()
        nfcStatus = if (nfcListening) NfcStatus.Listening else NfcStatus.Failed
    }

    val busy = target != null
    val kind = remember(credential) { service.credentialKind(credential) }
    val ready = !catalog?.songs?.get(Server.INTL).isNullOrEmpty()

    fun start(quick: Boolean) {
        if (target != null || catalog == null || !ready) return
        if (!quick && kind == null) return
        focus.clearFocus()
        target = player
        notice = null
        scope.launch {
            var saving = false
            try {
                val version = player.versionLabel(catalog.versions)
                val batch = if (quick) {
                    service.fetchSaved(player, catalog, version)
                } else {
                    service.fetch(player, catalog, version, credential, extra)
                }
                ensureActive()
                saving = true
                lateinit var result: ImportSummary
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, summary) = batch.merge(library)
                        result = summary
                        merged
                    }
                }
                credential = ""
                extra = ""
                saved = service.savedCredential(player.id)
                val title = when {
                    result.updated > 0 -> appString(R.string.text_import_complete)
                    result.fetched == 0 -> appString(R.string.text_no_scores_received)
                    result.fetched == result.skipped -> appString(R.string.text_no_matching_charts)
                    else -> appString(R.string.text_no_new_scores)
                }
                notice = ImportNotice(title, appString(R.string.text_profile_maimai_international, player.name), result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (saving) appString(R.string.text_cannot_save_scores_check_the_target_profile) else sdgaError(e)
                notice = ImportNotice(appString(R.string.text_import_failed), message)
            } finally {
                target = null
            }
        }
    }

    MochiLargeTitleScaffold(title = appString(R.string.text_import_through_sdga), navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("SDGA", subtitle = appString(R.string.text_enter_the_idm_or_access_code_on),
                leading = { Symbol("globe") })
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
        if (!ready) {
            MochiListSection { MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true) }
            return@MochiLargeTitleScaffold
        }
        if (!service.isConfigured) {
            MochiListSection {
                MochiListRow(appString(R.string.text_missing_sdga_configuration), subtitle = appString(R.string.text_international_imports_require_a_build_with_deployment),
                    leading = { Symbol("circle-alert") })
            }
            return@MochiLargeTitleScaffold
        }

        MochiListSection(header = appString(R.string.text_network_exit), footer = appString(R.string.text_access_varies_by_region_check_your_network)) {
            val info = egress
            val subtitle = info?.let {
                listOfNotNull(
                    it.countryCode?.let { code -> "${RegionNames.displayName(code)} ($code)" },
                    it.isp?.takeIf { isp -> isp.isNotBlank() },
                ).joinToString(" · ").takeIf { text -> text.isNotBlank() }
            }
            MochiListRow(
                title = when {
                    info != null -> info.address
                    egressLoading -> appString(R.string.text_checking_public_ip)
                    egressFailed -> appString(R.string.text_cannot_retrieve_public_ip)
                    else -> appString(R.string.text_checking_public_ip)
                },
                subtitle = subtitle,
                leading = { Symbol("globe") },
                trailing = { Symbol("refresh-cw", size = 18) },
                onClick = { egressRevision++ },
            )
        }

        if (service.countries.isNotEmpty()) {
            MochiListSection(header = appString(R.string.text_cabinet_region), footer = appString(R.string.text_auto_rotates_through_all_regions_and_arcades)) {
                val countryLabels = listOf(appString(R.string.text_automatic_all_regions)) + service.countries.map { RegionNames.displayName(it) }
                OptionRow(appString(R.string.text_country_or_region), "globe", countryLabels, service.countries.indexOf(country) + 1) { index ->
                    country = if (index == 0) null else service.countries[index - 1]
                    service.selectCountry(country)
                    places = service.places(country)
                    placeId = null
                    notice = null
                }
                if (places.isNotEmpty()) {
                    val placeLabels = listOf(appString(R.string.text_automatic_all_arcades)) + places.map { it.displayName }
                    val placeIndex = places.indexOfFirst { it.placeId == placeId } + 1
                    OptionRow(appString(R.string.text_arcade), "map-pin", placeLabels, placeIndex.coerceAtLeast(0)) { index ->
                        placeId = if (index == 0) null else places[index - 1].placeId
                        service.selectPlace(placeId)
                        notice = null
                    }
                }
            }
        }

        saved?.let { credential ->
            MochiListSection(header = appString(R.string.text_saved_credential), footer = appString(R.string.text_credentials_are_encrypted_on_this_device_for)) {
                MochiListRow(
                    title = credential.playerName.ifBlank { appString(R.string.text_saved_player) },
                    subtitle = listOfNotNull(
                        credential.masked,
                        credential.extra.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    leading = { Symbol("user") },
                )
                MochiListRow(appString(R.string.text_forget_credential), leading = { Symbol("unlink") }, onClick = { confirmForget = true })
            }
            ImportButton(appString(R.string.text_quick_import), "refresh-cw") { start(quick = true) }
        }

        MochiListSection(header = appString(R.string.text_card_details),
            footer = appString(R.string.text_enter_a_16_digit_idm_or_20)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                MochiTextField(credential, { credential = it.take(128); notice = null },
                    Modifier.fillMaxWidth(), placeholder = appString(R.string.text_idm_or_access_code))
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                val extraLabel = when (kind) {
                    SdgaCredentialKind.IDM -> appString(R.string.text_pmm_16_digits_optional_for_aime)
                    SdgaCredentialKind.ACCESS_CODE -> appString(R.string.text_m_1_uid_8_digits_optional)
                    null -> appString(R.string.text_pmm_m_1_uid_optional)
                }
                MochiTextField(extra, { extra = it.take(64); notice = null },
                    Modifier.fillMaxWidth(), placeholder = extraLabel)
            }
        }
        ImportButton(
            if (nfcListening) appString(R.string.text_stop_reading) else appString(R.string.text_read_card_nfc), "nfc",
            primary = false, enabled = nfcScanner?.supported == true,
        ) { toggleNfc() }
        val nfcMessage = when (nfcStatus) {
            NfcStatus.Listening -> appString(R.string.text_hold_your_card_near_the_nfc_sensor)
            NfcStatus.Failed -> appString(R.string.text_no_supported_card_detected_try_again)
            NfcStatus.Unsupported -> appString(R.string.text_nfc_is_unavailable_enter_card_details_manually)
            NfcStatus.Disabled -> appString(R.string.text_turn_on_nfc_in_system_settings_and)
            NfcStatus.Idle, NfcStatus.Done -> null
        }
        if (nfcMessage != null) {
            MochiListSection {
                MochiListRow(nfcMessage, leading = { Symbol("info") },
                    onClick = if (nfcStatus == NfcStatus.Disabled) {
                        {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                            }
                        }
                    } else null,
                    chevron = nfcStatus == NfcStatus.Disabled)
            }
        }
        ImportButton(appString(R.string.text_import_scores), "download", enabled = kind != null) { start(quick = false) }
    }

    MochiDialog(visible = confirmForget, onDismissRequest = { confirmForget = false },
        title = appString(R.string.text_forget_saved_credentials),
        message = appString(R.string.text_only_this_profile_s_card_details_will),
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirmForget = false },
            MochiDialogAction(appString(R.string.text_forget_credential), MochiDialogActionRole.Destructive) {
                confirmForget = false
                service.forgetCredential(player.id)
                saved = null
                notice = null
            },
        ))
}

private fun sdgaError(error: Exception): String {
    val code = (error as? DirectImportException)?.code ?: error.message.orEmpty()
    return when {
        code == "sdga_not_configured" -> appString(R.string.text_international_server_settings_are_missing)
        code == "sdga_invalid_credential" -> appString(R.string.text_invalid_credentials_enter_a_16_digit_idm)
        code == "sdga_pmm_required" -> appString(R.string.text_this_idm_also_requires_a_16_digit)
        code == "sdga_no_access_code" -> appString(R.string.text_aimedb_found_no_access_code_for_this)
        code == "sdga_no_account_no_uid" -> appString(R.string.text_no_account_for_this_access_code_check)
        code == "sdga_no_account" -> appString(R.string.text_no_account_linked_to_this_card)
        code == "sdga_locked" -> appString(R.string.text_card_locked_or_suspended)
        code == "sdga_no_response" -> appString(R.string.text_aimedb_did_not_respond_after_connecting_the)
        code == "sdga_network" || code == "sdga_bad_response" -> appString(R.string.text_cannot_connect_to_aimedb_check_proxy_settings)
        code == "game_network" -> appString(R.string.text_cannot_connect_to_the_international_server_check)
        code == "game_empty_response" || code.startsWith("game_empty_text_") -> appString(R.string.text_empty_server_response_regional_restrictions_may_apply)
        code == "sdga_no_cabinet" -> appString(R.string.text_no_available_cabinets_in_this_region)
        code == "game_account_already_logged_in" || code == "game_login_100" -> appString(R.string.text_still_signed_in_at_the_cabinet_end)
        code.startsWith("game_login_") -> appString(R.string.text_sign_in_failed_code_try_again_later, code.removePrefix("game_login_"))
        code == "sdga_no_saved_credential" -> appString(R.string.text_no_saved_credentials_enter_them_again)
        code == "game_preview_error" -> appString(R.string.text_cannot_fetch_player_data_try_again_later)
        code.startsWith("game_pagination_") -> appString(R.string.text_cannot_fetch_scores_try_again_later)
        code.startsWith("game_bad_json_") -> appString(R.string.text_unexpected_server_response_format)
        code.startsWith("game_http_") -> appString(R.string.text_server_error_try_again_later)
        else -> appString(R.string.text_check_your_connection_card_details_and_cabinet)
    }
}

@Composable
internal fun SdgaProfilePicker(
    profiles: List<Profile>, activate: suspend (String) -> Boolean, back: () -> Unit, create: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    MochiLargeTitleScaffold(appString(R.string.text_import_through_sdga), navigationIcon = { MochiBackButton(onClick = back) }) {
        MochiListSection(header = appString(R.string.text_select_an_international_maimai_profile), footer = if (failed) appString(R.string.text_could_not_switch_profiles_try_again) else null) {
            profiles.forEach { profile ->
                MochiListRow(profile.name, subtitle = profile.title.takeIf { it.isNotBlank() },
                    leading = { PlayerAvatar(profile.avatarFile, 36.dp) },
                    onClick = { scope.launch { failed = !activate(profile.id) } })
            }
            if (profiles.isEmpty()) MochiListRow(appString(R.string.text_create_profile), onClick = create, chevron = true)
        }
    }
}
