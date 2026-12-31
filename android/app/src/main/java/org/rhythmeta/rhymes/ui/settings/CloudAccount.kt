package org.rhythmeta.rhymes.ui.settings

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.data.AndroidSecretStore
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val clients = listOf("rhymes") + legacyBackupGames.map { it.backupName }

private fun legacyStatusKey(userId: String, client: String) =
    if (client == "rhymes") null else stringPreferencesKey("legacy_backup_${userId}_$client")

internal sealed interface CloudTask {
    data object Login : CloudTask
    data object Register : CloudTask
    data object Backup : CloudTask
    data object Refresh : CloudTask
    data object Logout : CloudTask
    data class Restore(val backupId: String) : CloudTask
}

internal class CloudAccount(private val app: RhymesApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val secrets = AndroidSecretStore(app)
    private val bindings = CabinetBindings(secrets, SgwcmaidBackupCipher)
    internal val api by lazy { RhythmetaClient(secrets) }
    private val avatars = AvatarFiles(app)
    var openAccount by mutableStateOf(false)
    var user by mutableStateOf<RhythmetaUser?>(null)
        private set
    var backups by mutableStateOf<Map<String, List<CloudBackup>>>(emptyMap())
        private set
    var active by mutableStateOf<CloudTask?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    val busy get() = active != null
    private var authTask: CloudTask = CloudTask.Login
    private val backupGames = mutableStateMapOf<String, Set<Game>>()

    // A null result means some libraries are missing and the header is still unknown.
    fun canRestore(backup: CloudBackup, installed: Set<Game>): Boolean? = when {
        backup.game != "rhymes" -> installed.any { it.backupName == backup.game }
        installed.isEmpty() -> false
        installed.containsAll(Game.entries) -> true
        else -> backupGames[backup.sha256]?.let { installed.containsAll(it) }
    }

    suspend fun inspectBackup(backup: CloudBackup) {
        backupGames[backup.sha256] = api.rhymesBackupGames(backup)
    }

    fun clearMessage() {
        message = null
    }

    private fun runTask(task: CloudTask, action: suspend () -> String?) {
        if (busy) return
        active = task
        message = null
        scope.launch {
            try {
                message = withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ActivityNotFoundException) {
                message = appString(R.string.text_install_or_enable_a_browser_that_supports)
            } catch (e: RhythmetaApiError) {
                message = if (e.status == 401) appString(R.string.text_session_expired_sign_in_again) else appString(R.string.text_cloud_request_failed_try_again_later, e.status)
            } catch (e: BackupImportError) {
                message = e.message
            } catch (e: IllegalArgumentException) {
                message = appString(R.string.text_invalid_cloud_response_refresh_and_retry)
            } catch (_: Exception) {
                message = appString(R.string.text_check_your_connection_and_available_storage_then)
            } finally {
                user = api.session.value?.user
                if (user == null) backups = emptyMap()
                active = null
            }
        }
    }

    private suspend fun reload() {
        val userId = api.session.value?.user?.id ?: return
        val prefs = app.store.data.first()
        val lists = mutableMapOf<String, List<CloudBackup>>()
        var failure: Exception? = null
        for (client in clients) {
            val key = legacyStatusKey(userId, client)
            if (key != null && prefs[key] == "transferred") continue
            val entries = try {
                api.listBackups(client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is RhythmetaApiError && e.status == 401) throw e
                // Keep other lists usable and retry this client on the next refresh.
                if (failure == null) failure = e
                continue
            }
            // Older installs cached "empty". A legacy backup can appear on a later refresh.
            if (key == null || entries.isNotEmpty()) lists[client] = entries
        }
        withContext(Dispatchers.Main) { backups = lists }
        failure?.let { throw it }
    }

    fun refresh() = runTask(CloudTask.Refresh) {
        api.checkSession()
        if (api.session.value != null) reload()
        null
    }

    fun login(mode: String, open: (String) -> Unit) {
        val task = if (mode == "register") CloudTask.Register else CloudTask.Login
        authTask = task
        runTask(task) {
            val link = api.loginUrl(mode)
            withContext(Dispatchers.Main) { open(link) }
            null
        }
    }

    fun callback(uri: String) {
        openAccount = true
        runTask(authTask) {
            try {
                api.handleCallback(uri)
            } catch (_: IllegalArgumentException) {
                return@runTask appString(R.string.text_invalid_or_expired_sign_in_link_sign)
            }
            reload()
            appString(R.string.text_signed_in_to_rhythmeta)
        }
    }

    fun logout() = runTask(CloudTask.Logout) { api.logout(); appString(R.string.text_signed_out) }

    private fun local(encoded: String?): Library {
        val data = encoded?.let(Library::decode) ?: Library()
        return data.copy(favorites = app.songPreferences.mapValues { it.value.favorites } + data.favorites)
    }

    fun backup() = runTask(CloudTask.Backup) {
        val userId = api.session.value?.user?.id ?: return@runTask appString(R.string.text_session_expired_sign_in_again)
        val prefs = app.store.data.first()
        val data = local(prefs[libraryKey])
        val transferred = legacyBackupGames.map { it.backupName }.filter { client ->
            legacyStatusKey(userId, client)?.let { prefs[it] } == "transferred"
        }.toSet()
        val images = data.profiles.mapNotNull { p -> p.avatarFile?.let(avatars::bytes)?.let { p.id to it } }.toMap()
        val preferences = CloudPreferences(app).export(data)
        val encoded = BackupCodec.encode(data, images, transferred, bindings.export(data, userId), preferences)
        api.backup(encoded, data.profiles.size, Build.MODEL.ifBlank { "Android" })
        val entries = api.listBackups("rhymes")
        withContext(Dispatchers.Main) { backups = backups + ("rhymes" to entries) }
        appString(R.string.text_created_a_rhymes_backup)
    }

    fun restore(backup: CloudBackup) = runTask(CloudTask.Restore(backup.id)) {
        val userId = api.session.value?.user?.id ?: return@runTask appString(R.string.text_session_expired_sign_in_again)
        val key = legacyStatusKey(userId, backup.game)
        val replace = key == null
        val initial = app.store.data.first()
        if (key != null && initial[key] == "transferred") return@runTask appString(R.string.text_refresh_the_backup_list)
        val baseline = initial[libraryKey]
        val parts = api.download(backup)
        val legacy = withContext(Dispatchers.Main) { backups.values.flatten().filter { it.game != "rhymes" } }
        val completed = api.completedTransfers(backup, parts, legacy)
        val staged = mutableListOf<String>()
        var changes: BindingChanges? = null
        var applyPreferences: (() -> Unit)? = null
        val current = local(baseline)
        var merged = if (replace) current.retainedForRestore(parts) else current
        try {
            for (part in parts) {
                val game = Game.entries.single { it.backupName == part.game }
                val catalog = app.updates.status(game).value.installed
                if (catalog == null) {
                    throw BackupImportError(appString(R.string.text_download_library, games[game.ordinal]))
                }
                val files = part.profiles.mapIndexedNotNull { index, profile ->
                    if (profile.avatar.isEmpty() || merged.profiles.any { it.game == game && it.sourceId == profile.id }) null
                    else try {
                        val iconId = if (game == Game.MAIMAI) MaiPresetAvatar.fromUrl(profile.avatarUrl) else null
                        profile.id to avatars.stage(profile.avatar, iconId).also(staged::add)
                    } catch (e: IllegalArgumentException) {
                        throw BackupImportError(appString(R.string.text_unsupported_avatar_format_or_size_in_profile, index + 1), e)
                    }
                }.toMap()
                merged = try {
                    merged.mergeBackup(part, catalog, files, Profile::versionLabel)
                } catch (e: IllegalArgumentException) {
                    throw BackupImportError(appString(R.string.text_could_not_merge_profiles_or_scores_local, part.game), e)
                }
            }
            if (replace) applyPreferences = BackupPreferences.read(parts)?.let { CloudPreferences(app).prepare(it, merged) }
            val encoded = merged.encode()
            val pending = bindings.prepare(parts, local(baseline), merged, userId, replace)
            changes = pending
            app.store.edit { prefs ->
                if (prefs[libraryKey] != baseline) throw BackupImportError(appString(R.string.text_local_profiles_changed_retry_the_transfer_or))
                if (key != null) {
                    if (prefs[key] == "transferred") throw BackupImportError(appString(R.string.text_refresh_the_backup_list))
                }
                for (client in completed) {
                    legacyStatusKey(userId, client)?.let { prefs[it] = "transferred" }
                }
                check(api.session.value?.user?.id == userId)
                pending.applyChanges()
                prefs[libraryKey] = encoded
            }
        } catch (error: Exception) {
            withContext(NonCancellable) {
                staged.forEach { avatars.remove(it) }
                changes?.rollback()
            }
            throw error
        }
        applyPreferences?.let { withContext(NonCancellable + Dispatchers.Main) { it() } }
        if (replace) {
            val inUse = merged.profiles.mapNotNull { it.avatarFile }.toSet()
            current.profiles.mapNotNull { it.avatarFile }.filterNot { it in inUse }.forEach { avatars.remove(it) }
        }
        withContext(Dispatchers.Main) { backups = backups - completed }
        appString(R.string.text_complete_profiles_plays, if (replace) appString(R.string.text_restore) else appString(R.string.text_merge), merged.profiles.size, merged.plays.count { !it.bestOnly })
    }
}

@Composable
private fun CloudAccountSummary(user: RhythmetaUser?) {
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val styles = MochiTheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().background(MochiDefaults.groupedContainer(), MochiRoundedRectangle(20.dp))
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MochiIonicon(if (user == null) "person-circle" else "person", style = MochiIconStyle.Filled, size = 64.dp,
                tint = muted, contentDescription = null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(user?.handle ?: appString(R.string.text_cloud_sign_in), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = styles.navTitle.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp))
                Text(user?.email ?: appString(R.string.text_sign_in_with_email_to_enable_secure), style = styles.subhead, color = muted)
            }
        }
        Text(appString(R.string.text_account_information_enables_cloud_sync_tokens_are),
            modifier = Modifier.padding(horizontal = 4.dp), style = styles.footnote, color = muted)
    }
}

@Composable
private fun CloudLoginActions(cloud: CloudAccount, openRegistration: (String) -> Unit) {
    val context = LocalContext.current
    MochiListSection(header = "Rhythmeta") {
        CloudActionRow(appString(R.string.text_sign_in), "log-in", !cloud.busy, loading = cloud.active == CloudTask.Login) {
            // Keep passkey sign-in and the MFA challenge in the same browser session.
            cloud.login("login") { url ->
                CustomTabsIntent.Builder()
                    .setColorScheme(CustomTabsIntent.COLOR_SCHEME_SYSTEM)
                    .setShowTitle(true)
                    .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                    .build()
                    .launchUrl(context, url.toUri())
            }
        }
        CloudActionRow(appString(R.string.text_create_account), "circle-plus", !cloud.busy, loading = cloud.active == CloudTask.Register) {
            cloud.login("register", openRegistration)
        }
    }
}

@Composable
private fun CloudActionRow(
    title: String, icon: String, enabled: Boolean, loading: Boolean = false, onClick: () -> Unit,
) {
    val tint = MochiTheme.colorScheme.onSurfaceVariant
    val trailing: (@Composable () -> Unit)? = if (loading) null else {
        { Symbol("refresh-cw", tint.copy(alpha = 0.55f), 18) }
    }
    MochiListRow(title, enabled = enabled || loading, onClick = if (loading) null else onClick,
        leading = { Symbol(icon, tint, 24) },
        trailing = trailing,
        loading = loading)
}

@Composable
private fun CloudSnapshots(
    cloud: CloudAccount, staticData: () -> Unit, select: (CloudBackup) -> Unit,
) {
    val tabs = clients.filter { it == "rhymes" || it in cloud.backups }.toPersistentList()
    var selected by rememberSaveable(cloud.user?.id) { mutableStateOf("rhymes") }
    val client = selected.takeIf { it in tabs } ?: "rhymes"
    val legacy = client != "rhymes"
    val entries = cloud.backups[client]
    val installed = LocalCatalogs.current.keys
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale).withZone(ZoneId.systemDefault())
    }
    if (tabs.size > 1) {
        MochiSegmentedControl(tabs.indexOf(client), { selected = tabs[it] }, tabs, Modifier.fillMaxWidth())
    }
    if (legacy) {
        MochiListSection(footer = appString(R.string.text_download_the_game_library_first_transferring_merges)) {
            MochiListRow(appString(R.string.text_manage_game_data), onClick = staticData, chevron = true)
        }
    } else if (entries.orEmpty().any { cloud.canRestore(it, installed) == false }) {
        val missing = Game.entries.singleOrNull { it !in installed }
        MochiListSection {
            MochiListRow(
                if (missing == null) appString(R.string.text_download_song_library)
                else appString(R.string.text_download_library, games[missing.ordinal]),
                onClick = staticData, chevron = true,
            )
        }
    }
    if (entries.isNullOrEmpty() && !cloud.busy) {
        Text(if (entries == null) appString(R.string.text_refresh_the_backup_list) else appString(R.string.text_no_cloud_backups_yet),
            modifier = Modifier.padding(16.dp), color = MochiTheme.colorScheme.onSurfaceVariant)
    }
    entries.orEmpty().forEach { entry ->
        val date = remember(entry.committedAt, formatter) {
            runCatching { formatter.format(Instant.parse(entry.committedAt)) }.getOrDefault(entry.committedAt)
        }
        val ready = cloud.canRestore(entry, installed)
        var failed by remember(entry, cloud.busy, ready) { mutableStateOf(false) }
        if (ready == null && !cloud.busy) {
            LaunchedEffect(entry) {
                try {
                    cloud.inspectBackup(entry)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
        }
        val footer = when {
            failed -> appString(R.string.text_refresh_the_backup_list)
            ready == null && !cloud.busy -> appString(R.string.text_loading)
            else -> null
        }
        MochiListSection(header = date, footer = footer) {
            MochiListRow(entry.deviceName, value = appString(R.string.text_profiles, entry.profileCount))
            CloudActionRow(
                if (legacy) appString(R.string.text_transfer_backup, client) else appString(R.string.text_restore_from_cloud),
                "cloud-download", !cloud.busy && ready == true,
                loading = cloud.active == CloudTask.Restore(entry.id),
            ) {
                select(entry)
            }
        }
    }
}

@Composable
private fun CloudLogout(cloud: CloudAccount) {
    var confirm by remember { mutableStateOf(false) }
    val red = MochiTheme.colorScheme.error
    MochiButton(
        onClick = { confirm = true }, enabled = !cloud.busy, modifier = Modifier.fillMaxWidth(),
        style = MochiButtonStyle.Tonal,
        colors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(
            container = red.copy(alpha = 0.14f), content = red,
            pressedContainer = red.copy(alpha = 0.22f), glow = red.copy(alpha = 0.16f),
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cloud.active == CloudTask.Logout) MochiActivityIndicator(size = 24.dp, color = red)
            else Symbol("log-out", red, 24)
            Text(appString(R.string.text_sign_out))
        }
    }
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false },
        title = appString(R.string.text_sign_out), message = appString(R.string.text_sign_out_of_this_account_profiles_and),
        actions = persistentListOf(
            MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction(appString(R.string.text_sign_out), MochiDialogActionRole.Destructive, enabled = !cloud.busy) {
                confirm = false
                cloud.logout()
            },
        ))
}

@Composable
internal fun CloudAccountPage(cloud: CloudAccount, library: Library, back: () -> Unit, staticData: () -> Unit) {
    val user = cloud.user
    val toast = rememberMochiToastState()
    var registrationUrl by remember { mutableStateOf<String?>(null) }
    val enabled = !cloud.busy
    var selected by remember { mutableStateOf<CloudBackup?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(cloud) { if (!cloud.busy) cloud.refresh() }
    LaunchedEffect(cloud.message) {
        val message = cloud.message ?: return@LaunchedEffect
        cloud.clearMessage()
        val separator = message.indexOf('，')
        if (separator > 0) {
            toast.show(message.substring(0, separator), subtitle = message.substring(separator + 1).trimEnd('。'))
        } else {
            toast.show(message)
        }
    }
    MochiLargeTitleScaffold(
        title = appString(R.string.text_cloud_account),
        navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp,
    ) {
        CloudAccountSummary(user)
        if (user == null) {
            CloudLoginActions(cloud) { registrationUrl = it }
            return@MochiLargeTitleScaffold
        }
        MochiListSection(header = appString(R.string.text_data_sync),
            footer = appString(R.string.text_create_a_rhymes_backup_manually_the_last)) {
            CloudActionRow(appString(R.string.text_back_up_to_cloud), "cloud-upload", enabled && library.profiles.isNotEmpty(),
                loading = cloud.active == CloudTask.Backup, onClick = cloud::backup)
            CloudActionRow(appString(R.string.text_refresh_backups), "refresh-cw", enabled,
                loading = cloud.active == CloudTask.Refresh, onClick = cloud::refresh)
        }
        CloudSnapshots(cloud, staticData) { selected = it; confirm = true }
        CloudLogout(cloud)
    }
    registrationUrl?.let { url ->
        val browser = rememberMochiBrowserState()
        LaunchedEffect(url) { browser.open(url) }
        LaunchedEffect(user) {
            if (user != null && browser.isVisible) browser.dismiss()
        }
        MochiBrowserSheet(
            browser,
            onDismiss = { registrationUrl = null },
            onExternalUri = { uri ->
                if (uri.scheme == "rhymes" && uri.host == "auth" && uri.path == "/callback") {
                    browser.dismiss()
                    cloud.callback(uri.toString())
                    true
                } else false
            },
        )
    }
    selected?.let { entry ->
        val restore = entry.game == "rhymes"
        MochiDialog(visible = confirm, onDismissRequest = { confirm = false },
            title = if (restore) appString(R.string.text_restore_rhymes_backup) else appString(R.string.text_transfer, entry.game),
            message = if (restore) appString(R.string.text_this_replaces_local_profiles_scores_and_collections)
                else appString(R.string.text_download_and_verify_the_backup_then_merge),
            content = if (restore) null else {
                {
                    Text(
                        appString(R.string.text_transfer_once, entry.game),
                        modifier = Modifier.fillMaxWidth(),
                        style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                    )
                }
            },
            actions = persistentListOf(
                MochiDialogAction(appString(R.string.text_cancel), MochiDialogActionRole.Cancel) { confirm = false },
                MochiDialogAction(if (restore) appString(R.string.text_replace_and_restore) else appString(R.string.text_merge),
                    enabled = enabled && cloud.canRestore(entry, LocalCatalogs.current.keys) == true) {
                    confirm = false
                    cloud.restore(entry)
                },
            ))
    }
    MochiToastHost(toast)
}
