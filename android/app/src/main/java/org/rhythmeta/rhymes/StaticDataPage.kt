package org.rhythmeta.rhymes

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

class RhymesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installAppStrings(this)
    }

    internal val sgwcmaid by lazy { SgwcmaidImport(this, AndroidSecretStore(this), BuildConfig.SGWCMAID_CONFIG) }
    internal val sdga by lazy { SdgaImport(this, AndroidSecretStore(this), BuildConfig.SDGA_CONFIG) }
    internal val egress by lazy { EgressIpService(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }) }
    internal val otogame by lazy { OtogameClient() }
    internal val wahlapClient by lazy { WahlapClient() }
    internal val imports by lazy {
        val secrets = AndroidSecretStore(this)
        ScoreSource.entries.associateWith { ImportSession(ScoreImport(it, secrets)) }
    }
    internal val ratingWidgets by lazy { RatingWidgets(this) }
    internal val cloud by lazy { CloudAccount(this) }
    internal val communityAliases by lazy { CommunityAliases(this) }
    internal val songPreferences by lazy { Game.entries.associateWith { SongPreferences(this, it) } }
    internal val scanFiles by lazy { ScanFiles(noBackupFilesDir.resolve("scanner")) }
    val updates by lazy { CatalogUpdates(noBackupFilesDir.resolve("catalog").path) }
}

internal val LocalCatalogs = compositionLocalOf<Map<Game, InstalledCatalog>> { emptyMap() }

@Composable
internal fun StaticDataPage(updates: CatalogUpdates, back: () -> Unit, scan: Boolean = false) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if (scan) 1 else 0) }
    val context = LocalContext.current
    val activity = LocalActivity.current as MainActivity
    fun download(action: () -> Unit) {
        action()
        CatalogService.start(context)
    }
    val mai by updates.status(Game.MAIMAI).collectAsState()
    val chuni by updates.status(Game.CHUNITHM).collectAsState()
    val states = listOf(mai, chuni)
    val checking = states.any { it.stage == UpdateStage.CHECKING || it.stage == UpdateStage.RESTORING }
    val busy = states.any { it.busy }
    val pending = states.filter { it.stage != UpdateStage.READY }
    val size = pending.takeIf { it.isNotEmpty() && it.all { state -> state.remote?.bytes != null } }
        ?.sumOf { it.remote?.bytes ?: 0L }
    LaunchedEffect(updates, tab) {
        if (tab != 0) return@LaunchedEffect
        activity.requestDownloadNotifications()
        updates.checkAll()
    }

    // Mochi calls onRefresh at the pull threshold, while the gesture is still active.
    val touching = remember { MutableStateFlow(false) }
    MochiLargeTitleScaffold(
        modifier = Modifier.pointerInput(touching) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        touching.value = event.changes.any { it.pressed }
                    }
                }
            } finally {
                touching.value = false
            }
        },
        title = appString(R.string.text_game_data),
        navigationIcon = { MochiBackButton(onClick = back) },
        onRefresh = if (busy || tab != 0) null else {
            {
                touching.first { !it }
                updates.checkAll()
            }
        },
        contentSpacing = 16.dp,
    ) {
        MochiSegmentedControl(tab, { tab = it }, persistentListOf(appString(R.string.text_song_library), appString(R.string.text_scan)), Modifier.fillMaxWidth())
        if (tab == 1) {
            ScanResources((context.applicationContext as RhymesApplication).scanFiles)
            return@MochiLargeTitleScaffold
        }
        Action(when {
            checking -> appString(R.string.text_checking_versions)
            busy -> appString(R.string.text_updating_2_ready, states.count { it.stage == UpdateStage.READY })
            pending.isEmpty() -> appString(R.string.text_all_up_to_date)
            size != null -> appString(R.string.text_update_all, size.fileSize())
            else -> appString(R.string.text_update_all_detail)
        }, enabled = !busy && pending.isNotEmpty(), click = { download(updates::updateAll) })
        if (!activity.notificationsEnabled) {
            MochiListSection {
                MochiListRow(appString(R.string.text_enable_download_notifications), subtitle = appString(R.string.text_allow_progress_notifications_in_system_settings),
                    chevron = true, onClick = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    })
            }
        }
        Game.entries.forEach { game ->
            BundleSection(game, states[game.ordinal], updates, ::download)
        }
    }
}

@Composable
internal fun BundleSection(
    game: Game, status: BundleStatus, updates: CatalogUpdates,
    download: (() -> Unit) -> Unit, compact: Boolean = false,
) {
    val covers by updates.covers(game).collectAsState()
    val title = games[game.ordinal]
    val local = status.installed
    val remote = status.remote
    val stage = status.stage
    val message = when (stage) {
        UpdateStage.RESTORING -> appString(R.string.text_reading_local_library)
        UpdateStage.IDLE -> appString(R.string.text_waiting_to_check)
        UpdateStage.CHECKING -> appString(R.string.text_checking_version)
        UpdateStage.AVAILABLE -> if (local == null) appString(R.string.text_available) else appString(R.string.text_update_available)
        UpdateStage.DOWNLOADING -> appString(R.string.text_download_active)
        UpdateStage.VERIFYING -> appString(R.string.text_verifying_and_parsing_library)
        UpdateStage.APPLYING -> appString(R.string.text_applying_update)
        UpdateStage.READY -> appString(R.string.text_up_to_date)
        UpdateStage.CANCELLED -> appString(R.string.text_download_canceled)
        UpdateStage.FAILED -> status.error ?: appString(R.string.text_update_failed)
    }
    val action = when {
        stage == UpdateStage.FAILED || stage == UpdateStage.CANCELLED -> appString(R.string.text_retry)
        stage == UpdateStage.READY -> appString(R.string.text_download_again)
        local == null -> appString(R.string.text_download)
        else -> appString(R.string.text_updated_detail)
    }
    val downloading = stage == UpdateStage.DOWNLOADING
    val buttonState = when {
        downloading && status.progress != null -> MochiDownloadState.Loading(requireNotNull(status.progress))
        status.busy -> MochiDownloadState.Waiting
        else -> MochiDownloadState.Idle
    }
    MochiListSection {
        MochiListRow(
            title = title,
            subtitle = if (compact && stage == UpdateStage.AVAILABLE && remote != null)
                remote.bytes?.let { "$message · " + it.fileSize() } ?: message else message,
            trailing = {
                if (compact && stage == UpdateStage.READY) {
                    Symbol("check")
                    return@MochiListRow
                }
                MochiDownloadButton(
                    state = buttonState, label = action,
                    modifier = Modifier.semantics { contentDescription = if (downloading) appString(R.string.text_cancel_download, title) else "$action $title" },
                    enabled = !status.busy || downloading,
                    onClick = {
                        if (downloading) updates.cancel(game)
                        else download { updates.update(game, reinstall = stage == UpdateStage.READY) }
                    },
                )
            },
        )
        if (downloading || stage == UpdateStage.VERIFYING || stage == UpdateStage.APPLYING) {
            val bytes = listOfNotNull(status.downloaded.fileSize(), status.total?.fileSize()).joinToString(" / ")
            TransferRow(bytes, if (downloading) status.bytesPerSecond.speed() else null,
                if (downloading) status.progress else null)
        }
        if (compact) return@MochiListSection
        MochiListRow(appString(R.string.text_local_bundle), subtitle = local?.manifest?.version ?: appString(R.string.text_not_installed))
        val count = appString(R.string.text_cover_count, covers.saved, covers.total)
        if (covers.active) {
            TransferRow(appString(R.string.text_local_covers, count), covers.bytesPerSecond.speed(), covers.fraction)
        } else {
            MochiListRow(appString(R.string.text_local_covers_detail), subtitle = if (local == null) appString(R.string.text_not_installed) else count,
                trailing = {
                    if (covers.failed > 0) {
                        MochiDownloadButton(state = MochiDownloadState.Idle, label = appString(R.string.text_retry), enabled = !status.busy,
                            onClick = { download { updates.retryCovers(game) } })
                    }
                })
        }
        if (remote != null) {
            MochiListRow(appString(R.string.text_latest_bundle), subtitle = remote.version, value = remote.bytes?.fileSize())
        }
    }
}

@Composable
private fun TransferRow(detail: String, speed: String?, progress: Float?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val style = MochiTheme.textStyles.subhead.copy(fontFeatureSettings = "tnum")
            Text(detail, modifier = Modifier.weight(1f), style = style)
            if (speed != null) Text(speed, style = style, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        if (progress == null) MochiProgressBar(modifier = Modifier.fillMaxWidth())
        else MochiProgressBar(progress, Modifier.fillMaxWidth())
    }
}

internal fun Long.speed(): String = if (this < 1_000) "$this B/s" else "${fileSize()}/s"

private fun Long.fileSize(): String = if (this >= 1_000_000)
    "%.2f MB".format(Locale.ROOT, this / 1_000_000.0) else "${this / 1_000} KB"

@Composable
private fun ScanResources(files: ScanFiles) {
    val states by files.states.collectAsState()
    val busy = states.values.any { it.progress != null } || states.size < ScanPack.entries.size
    if (states.size == ScanPack.entries.size && ScanPack.Runtime.assets.isNotEmpty()) {
        Game.entries.forEach { game ->
            val missing = requiredPacks(game).filter { states[it]?.ready != true }
            if (missing.isNotEmpty()) {
                Action(appString(R.string.text_download_resources_for, games[game.ordinal], missing.sumOf { it.bytes }.fileSize()), enabled = !busy) {
                    missing.forEach { files.change(it) }
                }
            }
        }
    }
    val colors = MochiTheme.colorScheme
    var deletionTarget by remember { mutableStateOf<ScanPack?>(null) }
    var confirming by remember { mutableStateOf(false) }
    val groups = remember {
        listOf(
            appString(R.string.text_dependencies) to listOf(ScanPack.Runtime),
            appString(R.string.text_models) to listOf(ScanPack.Ocr, ScanPack.Mai, ScanPack.Chuni),
        )
    }
    groups.forEach { (title, packs) ->
        MochiListSection(header = title) {
            packs.forEach { pack ->
                val status = states[pack]
                val percent = status?.progress
                if (status?.ready == true) {
                    val subtitle = appString(R.string.text_installed, pack.assets.sumOf { it.size.toLong() }.fileSize())
                    if (busy) {
                        MochiListRow(pack.label, subtitle = subtitle)
                    } else {
                        MochiSwipeRow(
                            actions = listOf(MochiSwipeAction(appString(R.string.text_delete), colors.error, {
                                deletionTarget = pack
                                confirming = true
                            }, contentColor = colors.onError)),
                            fullSwipe = false,
                            dividerInset = MochiListDefaults.RowPadding,
                        ) {
                            MochiListRow(pack.label, subtitle = subtitle)
                        }
                    }
                } else {
                    MochiListRow(pack.label, subtitle = when {
                        status == null -> appString(R.string.text_verifying)
                        pack.assets.isEmpty() -> appString(R.string.text_unsupported_device)
                        percent != null -> appString(R.string.text_download_progress, percent)
                        else -> status.error ?: pack.bytes.fileSize()
                    }, trailing = {
                        MochiDownloadButton(state = if (percent != null) MochiDownloadState.Loading(percent / 100f)
                            else MochiDownloadState.Idle, label = if (status?.error == null) appString(R.string.text_download) else appString(R.string.text_retry),
                            enabled = pack.assets.isNotEmpty() && (!busy || percent != null),
                            onClick = { if (percent != null) files.cancel(pack) else files.change(pack) })
                    })
                }
            }
        }
    }
    deletionTarget?.let { pack ->
        val affected = when (pack) {
            ScanPack.Runtime, ScanPack.Ocr -> appString(R.string.text_maimai_and_chunithm)
            ScanPack.Mai -> "maimai"
            ScanPack.Chuni -> "CHUNITHM"
        }
        MochiDialog(
            visible = confirming, onDismissRequest = { confirming = false },
            title = appString(R.string.text_delete_detail, pack.label),
            message = appString(R.string.text_to_recognize_songs_and_scores_again_download, affected),
            actions = persistentListOf(
                MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirming = false },
                MochiDialogAction(appString(R.string.text_delete), MochiDialogActionRole.Destructive,
                    enabled = !busy && states[pack]?.ready == true) {
                    confirming = false
                    files.change(pack, remove = true)
                },
            ),
        )
    }
}
