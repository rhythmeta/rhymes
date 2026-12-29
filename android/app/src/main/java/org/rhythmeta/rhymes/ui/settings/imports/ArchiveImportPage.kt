package org.rhythmeta.rhymes.ui.settings.imports

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun ArchiveImportPage(
    profile: Profile, best: Best?, catalog: InstalledCatalog?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, openProfiles: () -> Unit, staticData: () -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf<Profile?>(null) }
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable(profile.id) { mutableStateOf<Uri?>(null) }
    var name by remember(selected) { mutableStateOf("") }
    var notice by remember(profile.id) { mutableStateOf<ImportNotice?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pickingFor == profile.id) {
            selected = uri
            notice = null
        }
        pickingFor = null
    }
    LaunchedEffect(selected) {
        val uri = selected ?: return@LaunchedEffect
        name = withContext(Dispatchers.IO) {
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        }
    }
    val ready = !catalog?.songs?.get(profile.server).isNullOrEmpty()
    val busy = importing != null
    fun importFile() {
        val uri = selected ?: return
        if (importing != null || profile.game != Game.CHUNITHM || catalog == null || !ready) return
        importing = profile
        notice = null
        scope.launch {
            var failure = appString(R.string.text_cannot_read_file_select_the_save_again)
            try {
                val archive = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use(::readChuniArchive) ?: throw InvalidChuniArchive()
                }
                failure = appString(R.string.text_cannot_load_the_song_index_check_your)
                val batch = withContext(Dispatchers.Default) {
                    archive.batch(profile, catalog, profile.versionLabel(catalog.versions))
                }
                failure = appString(R.string.text_check_the_target_profile_and_available_storage)
                ensureActive()
                lateinit var result: ImportSummary
                withContext(NonCancellable) {
                    save { library ->
                        val (updated, summary) = batch.merge(library)
                        result = summary
                        updated
                    }
                }
                val title = when {
                    result.updated > 0 -> appString(R.string.text_import_complete)
                    result.fetched == result.skipped -> appString(R.string.text_no_matching_charts)
                    else -> appString(R.string.text_no_new_scores)
                }
                notice = ImportNotice(title, "${profile.name} · CHUNITHM · ${profile.server.displayName}",
                    result, showMatched = true, showDuplicates = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: InvalidChuniArchive) {
                notice = ImportNotice(appString(R.string.text_invalid_save), appString(R.string.text_select_a_chunithm_json_save_with_play))
            } catch (_: Exception) {
                notice = ImportNotice(appString(R.string.text_import_failed), failure)
            } finally {
                importing = null
            }
        }
    }

    MochiLargeTitleScaffold(appString(R.string.text_import_save), navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("CHUNITHM", subtitle = appString(R.string.text_merge_play_history_and_high_scores_into),
                leading = { Symbol("file-input") })
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        HomeProfileCard(profile, best, profiles, activate, openProfiles)
        MochiListSectionHeader(appString(R.string.text_step_1_choose_json_file))
        if (name.isNotBlank()) MochiListSection { MochiListRow(name, leading = { Symbol("file-text") }) }
        ImportButton(appString(R.string.text_choose_json_file), "file-input", primary = false, enabled = !busy) {
            pickingFor = profile.id
            picker.launch(arrayOf("application/json", "text/json", "text/plain", "application/octet-stream"))
        }
        MochiListSectionHeader(appString(R.string.text_step_2_import))
        if (!ready) MochiListSection {
            MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true)
        }
        importing?.let { target ->
            MochiListSection {
                MochiListRow(appString(R.string.text_importing_scores), subtitle = "${target.name} · ${target.server.displayName}",
                    leading = { MochiActivityIndicator(size = 22.dp) })
            }
        }
        ImportButton(if (busy) appString(R.string.text_importing) else appString(R.string.text_import_scores), "download",
            enabled = !busy && ready && selected != null, click = ::importFile)
        notice?.let { ImportResultCard(it) }
    }
}
