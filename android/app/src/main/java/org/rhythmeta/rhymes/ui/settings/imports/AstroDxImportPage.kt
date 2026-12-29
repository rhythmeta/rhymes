package org.rhythmeta.rhymes.ui.settings.imports

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.astrodx.AstroDxCacheReader
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AstroDxImportPage(
    player: Profile?, best: Best?, profiles: List<Profile>, activate: suspend (String) -> Boolean,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit,
    openProfiles: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[Game.MAIMAI]
    val resolver = LocalContext.current.contentResolver
    val reader = remember { AstroDxCacheReader() }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val browser = rememberMochiBrowserState()
    var authorized by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf<Profile?>(null) }
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember(player?.id) { mutableStateOf<ImportNotice?>(null) }
    fun refresh() { authorized = runCatching { reader.isAuthorized() }.getOrDefault(false) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun perform(target: Profile?, uri: Uri? = null) {
        if (busy) return
        busy = true
        importing = target
        notice = null
        scope.launch {
            var saving = false
            try {
                if (target == null) {
                    reader.authorize()
                    return@launch
                }
                check(target.game == Game.MAIMAI && catalog != null && !catalog.songs[target.server].isNullOrEmpty()) {
                    "catalog_empty"
                }
                val bytes = if (uri == null) reader.readAuthorized() else withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use {
                        AstroDxCacheCodec.readLimited(it, AstroDxCacheCodec.MAX_INPUT_BYTES)
                    } ?: error("cache_unreadable")
                }
                val batch = withContext(Dispatchers.Default) {
                    astroDxBatch(bytes, target, catalog, target.versionLabel(catalog.versions))
                }
                lateinit var result: ImportSummary
                ensureActive()
                saving = true
                withContext(NonCancellable) {
                    save { library ->
                        val (next, summary) = batch.merge(library)
                        result = summary
                        next
                    }
                }
                val title = when {
                    result.updated > 0 -> appString(R.string.text_import_complete)
                    result.fetched == 0 -> appString(R.string.text_no_scores_in_this_save)
                    result.fetched == result.skipped -> appString(R.string.text_no_matching_charts)
                    else -> appString(R.string.text_no_new_scores)
                }
                notice = ImportNotice(title, "${target.name} · maimai · ${target.server.displayName}", result, showMatched = true)
            } catch (_: TimeoutCancellationException) {
                notice = ImportNotice(appString(R.string.text_connection_timed_out), appString(R.string.text_make_sure_shizuku_is_running_and_retry))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = when {
                    saving -> ImportNotice(appString(R.string.text_could_not_save), appString(R.string.text_check_the_target_profile_and_available_storage))
                    target == null -> ImportNotice(appString(R.string.text_authorization_failed), astroDxError(e))
                    else -> ImportNotice(appString(R.string.text_import_failed), astroDxError(e))
                }
            } finally {
                refresh()
                busy = false
                importing = null
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = profiles.singleOrNull { it.id == pickingFor }
        pickingFor = null
        if (uri != null) {
            if (target != null) perform(target, uri)
            else notice = ImportNotice(appString(R.string.text_import_failed), appString(R.string.text_profile_no_longer_exists_select_another_one))
        }
    }
    MochiLargeTitleScaffold(title = appString(R.string.text_import_from_astrodx), navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("AstroDX", subtitle = appString(R.string.text_merge_local_best_scores_into_your_maimai),
                leading = { Symbol("download") })
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        if (player == null) {
            MochiListSection {
                MochiListRow(appString(R.string.text_create_a_maimai_profile_first), onClick = openProfiles, chevron = true)
            }
            return@MochiLargeTitleScaffold
        }
        HomeProfileCard(player, best, profiles, activate, openProfiles)
        notice?.let { ImportResultCard(it) }
        if (busy) {
            MochiListSection {
                MochiListRow(if (importing == null) appString(R.string.text_waiting_for_shizuku) else appString(R.string.text_importing_scores),
                    subtitle = importing?.let { "${it.name} · ${it.server.displayName}" },
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
        }
        MochiListSection(header = appString(R.string.text_step_1_allow_access)) {
            MochiListRow(if (authorized) appString(R.string.text_shizuku_authorized) else appString(R.string.text_authorize_rhymes),
                leading = { MorphSymbol(if (authorized) "check" else "key-round") },
                enabled = !busy || authorized, onClick = if (authorized) null else ({ perform(null) }))
        }
        val colors = MochiTheme.colorScheme
        val help = LinkAnnotation.Clickable(
            tag = "shizuku",
            styles = TextLinkStyles(SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)),
        ) { browser.open("https://shizuku.rikka.app/") }
        BasicText(
            text = buildAnnotatedString {
                append(appString(R.string.text_with_permission_rhymes_uses_shizuku_for_read))
                withLink(help) { append(appString(R.string.text_what_is_shizuku)) }
            },
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            style = MochiTheme.textStyles.footnote.copy(color = colors.onSurfaceVariant),
        )
        if (authorized) {
            MochiListSectionHeader(appString(R.string.text_step_2_import))
            if (catalog?.songs?.get(player.server).isNullOrEmpty()) {
                MochiListSection {
                    MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true)
                }
            } else {
                ImportButton(appString(R.string.text_import_local_astrodx_save), "download", enabled = !busy) { perform(player) }
                ImportButton(appString(R.string.text_choose_astrodx_cache_manually), "folder-open", primary = false, enabled = !busy) {
                    pickingFor = player.id
                    picker.launch(arrayOf("*/*"))
                }
            }
        }
    }
    MochiBrowserSheet(browser, onDismiss = {})
}

private fun astroDxError(error: Exception): String {
    val detail = generateSequence<Throwable>(error) { it.cause }.joinToString { it.message.orEmpty() }
    return when {
        "shizuku_unavailable" in detail -> appString(R.string.text_install_or_update_shizuku_start_the_service)
        "shizuku_denied" in detail -> appString(R.string.text_allow_rhymes_in_shizuku_s_authorized_apps)
        "cache_missing" in detail -> appString(R.string.text_save_not_found_open_astrodx_and_save)
        "cache_too_large" in detail -> appString(R.string.text_save_file_is_too_large)
        "cache_version" in detail -> appString(R.string.text_only_astrodx_v_3_and_v_4)
        "catalog_empty" in detail -> appString(R.string.text_download_the_maimai_library_first)
        "cache_unreadable" in detail || error is SecurityException -> appString(R.string.text_cannot_read_save_check_file_permissions)
        else -> appString(R.string.text_return_to_song_selection_in_astrodx_to)
    }
}
