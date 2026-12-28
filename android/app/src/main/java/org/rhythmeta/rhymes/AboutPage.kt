package org.rhythmeta.rhymes

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import java.io.File
import kotlinx.coroutines.Job
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import ui.feice.mochi.theme.MochiDefaults
import java.text.DateFormat
import java.util.Date
import ui.feice.mochi.basic.*
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AboutPage(updates: NightlyUpdates, check: () -> Unit, back: () -> Unit, licenses: () -> Unit) {
    var automatic by remember(updates) { mutableStateOf(updates.autoCheck) }
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credits = remember { CreditsState() }
    var sharing by remember { mutableStateOf(false) }

    MochiLargeTitleScaffold(appString(R.string.text_about), navigationIcon = { MochiBackButton(onClick = back) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(112.dp).scale(1.5f))
            Text(stringResource(R.string.app_name), style = MochiTheme.textStyles.largeTitle)
            Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(top = 10.dp)
                    .background(MochiTheme.colorScheme.primary, MochiCapsule)
                    .padding(horizontal = 12.dp, vertical = 4.dp))
            Text(appString(R.string.text_a_companion_app_for_maimai_dx_and), style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
            UpdateButton(check)
        }
        MochiListSection(header = appString(R.string.text_app)) {
            Setting("refresh-cw", appString(R.string.auto_check_updates), appString(R.string.auto_check_updates_detail),
                toggle = automatic) {
                automatic = !automatic
                updates.autoCheck = automatic
            }
            Setting("bug", if (sharing) appString(R.string.text_preparing_logs) else appString(R.string.text_send_logs), appString(R.string.text_share_device_info_and_recent_app_warnings)) {
                if (!sharing) {
                    sharing = true
                    scope.launch {
                        try {
                            shareDiagnosticLog(context)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Toast.makeText(context, appString(R.string.text_could_not_share_logs_try_again_later), Toast.LENGTH_SHORT).show()
                        } finally {
                            sharing = false
                        }
                    }
                }
            }
        }
        AuthorSection()
        MochiListSection(header = appString(R.string.text_project)) {
            Setting("git-branch", appString(R.string.text_github_repository), "rhythmeta/rhymes") {
                runCatching { handler.openUri("https://github.com/rhythmeta/rhymes") }.onFailure {
                    Toast.makeText(context, appString(R.string.text_could_not_open_the_github_repository), Toast.LENGTH_SHORT).show()
                }
            }
            Setting("file-text", appString(R.string.text_open_source_licenses), appString(R.string.text_licenses_for_rhymes_and_its_dependencies), action = licenses)
        }
        MochiListSection(header = appString(R.string.text_credits)) {
            CreditsPlayground(credits, onOpen = { url ->
                runCatching { handler.openUri(url) }.onFailure {
                    Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
}

private enum class UpdateStep { Checking, Current, Available, Downloading, Ready, Failed, Incompatible }

@Composable
private fun UpdateButton(check: () -> Unit) {
    Row(
        modifier = Modifier.padding(top = 12.dp)
            .clip(MochiCapsule)
            .background(MochiTheme.colorScheme.primary.copy(alpha = 0.1f))
            .clickable(role = Role.Button, onClick = check)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Symbol("refresh-cw", size = 15)
        Text(appString(R.string.text_check_for_updates), style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.primary)
    }
}

@Composable
internal fun AppUpdateHost(updates: NightlyUpdates, checkRequested: Boolean, onHandled: () -> Unit) {
    val context = LocalContext.current
    var silent by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheet = rememberMochiSheetState()
    var step by remember { mutableStateOf(UpdateStep.Checking) }
    var update by remember { mutableStateOf<NightlyUpdate?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var percent by remember { mutableIntStateOf(0) }
    var task by remember { mutableStateOf<Job?>(null) }

    fun close() {
        sheet.hide()
        task?.cancel()
    }

    fun request(download: NightlyUpdate? = null) {
        step = if (download == null) UpdateStep.Checking else UpdateStep.Downloading
        task?.cancel()
        if (download == null) update = null
        file = null
        percent = 0
        task = scope.launch {
            try {
                if (download == null) {
                    val latest = updates.check()
                    val available = latest.isAvailable(BuildConfig.VERSION_CODE.toLong())
                    if (silent && (!available || !updates.autoCheck)) return@launch
                    update = latest
                    step = if (available) UpdateStep.Available else UpdateStep.Current
                    if (silent) {
                        silent = false
                        sheet.show()
                    }
                } else {
                    file = updates.download(download) { percent = it }
                    step = UpdateStep.Ready
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IncompatibleUpdate) {
                step = UpdateStep.Incompatible
            } catch (_: Exception) {
                step = UpdateStep.Failed
            }
        }
    }

    fun install() {
        val apk = file
        if (apk == null || !apk.isFile) {
            step = UpdateStep.Failed
            return
        }
        runCatching { context.startActivity(updates.installIntent(apk)) }
            .onSuccess { close() }
            .onFailure { step = UpdateStep.Failed }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (step == UpdateStep.Ready && context.packageManager.canRequestPackageInstalls()) install()
    }

    // A manual check can reveal an in-flight startup check without starting another request.
    var startupHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(checkRequested) {
        if (checkRequested) {
            startupHandled = true
            silent = false
            if (task?.isActive != true) request()
            sheet.show()
            onHandled()
        } else if (!startupHandled) {
            startupHandled = true
            if (updates.autoCheck) {
                silent = true
                request()
            }
        }
    }

    MochiSheet(state = sheet, onDismiss = {
        task?.cancel()
        update = null
        file = null
        step = UpdateStep.Checking
    }) {
        val build = update
        val title = when {
            step == UpdateStep.Current -> R.string.text_up_to_date
            step == UpdateStep.Failed || step == UpdateStep.Incompatible -> R.string.text_update_failed
            build != null -> R.string.text_update_available
            else -> R.string.text_check_for_updates
        }
        val message = when (step) {
            UpdateStep.Checking -> appString(R.string.text_checking_versions)
            UpdateStep.Downloading -> if (percent == 100) appString(R.string.text_verifying)
                else appString(R.string.text_download_percent, percent)
            UpdateStep.Ready -> appString(R.string.update_ready)
            UpdateStep.Failed -> appString(R.string.update_failed)
            UpdateStep.Incompatible -> appString(R.string.update_incompatible)
            else -> null
        }
        val canInstall = context.packageManager.canRequestPackageInstalls()
        Column(Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()).navigationBarsPadding()) {
            MochiSheetHeader(title = appString(title), actions = {
                MochiBarIconButton(::close) { Symbol("x", label = appString(R.string.text_close)) }
            })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BuildDetails(build, step == UpdateStep.Failed)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (message != null) Text(message, style = MochiTheme.textStyles.subhead)
                if (step == UpdateStep.Checking || step == UpdateStep.Downloading && percent == 100)
                    MochiProgressBar(modifier = Modifier.fillMaxWidth())
                else if (step == UpdateStep.Downloading) MochiProgressBar(percent / 100f, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (build != null && step != UpdateStep.Downloading) {
                        MochiButton(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "rhymes v${build.name} (${build.code})\n${build.artifactUrl}")
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, null)) }.onFailure {
                                Toast.makeText(context, appString(R.string.text_could_not_share), Toast.LENGTH_SHORT).show()
                            }
                        }, modifier = Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
                            Text(appString(R.string.text_share))
                        }
                    }
                    val action = when (step) {
                        UpdateStep.Ready -> if (canInstall) R.string.update_install else R.string.update_allow
                        UpdateStep.Available -> R.string.text_download
                        UpdateStep.Failed -> R.string.text_retry
                        UpdateStep.Checking, UpdateStep.Downloading -> R.string.text_cancel
                        else -> R.string.text_done
                    }
                    MochiButton(onClick = {
                        when (step) {
                            UpdateStep.Available -> request(build)
                            UpdateStep.Failed -> request()
                            UpdateStep.Ready -> if (context.packageManager.canRequestPackageInstalls()) install()
                                else runCatching {
                                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                                }.onFailure { step = UpdateStep.Failed }
                            else -> close()
                        }
                    }, modifier = Modifier.weight(1f)) { Text(appString(action)) }
                }
            }
        }
    }
}

@Composable
private fun BuildDetails(build: NightlyUpdate?, failed: Boolean) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    fun open(url: String) {
        runCatching { handler.openUri(url) }.onFailure {
            Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show()
        }
    }
    val repo = "https://github.com/rhythmeta/rhymes"
    MochiListSection {
        MochiListRow(title = appString(R.string.update_current), value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        if (build != null) {
            MochiListRow(title = appString(R.string.update_latest), value = "v${build.name} (${build.code})")
            MochiListRow(title = appString(R.string.update_size), value = android.text.format.Formatter.formatFileSize(context, build.bytes))
        } else if (failed) {
            MochiListRow(title = appString(R.string.update_github), chevron = true,
                onClick = { open("$repo/actions/workflows/build-apk.yml") })
        }
    }
    if (build == null) return
    val sha = build.commit.takeIf { it.matches(Regex("[0-9a-f]{40}")) }
    MochiListSection {
        if (sha != null) MochiListRow(title = appString(R.string.update_branch), value = "main · ${sha.take(8)}",
            onClick = { open("$repo/commit/$sha") }, chevron = true)
        if (build.author.isNotBlank()) MochiListRow(title = appString(R.string.update_author), value = build.author)
        if (build.builtAt > 0) {
            val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, LocalConfiguration.current.locales[0])
            MochiListRow(title = appString(R.string.update_built), value = format.format(Date(build.builtAt * 1000)))
        }
        MochiListRow(title = appString(R.string.update_source), value = if (build.viaProxy) "GH-Proxy" else "nightly.link")
        MochiListRow(title = appString(R.string.update_github), onClick = { open(build.runUrl) }, chevron = true)
    }
    if (build.changes.isNotEmpty()) MochiListSection(header = appString(R.string.update_changes)) {
        build.changes.forEach { change ->
            MochiListRow(title = change.title, subtitle = change.sha.take(8),
                onClick = { open("$repo/commit/${change.sha}") }, chevron = true)
        }
        MochiListRow(title = appString(R.string.update_history), chevron = true,
            onClick = { open("$repo/commits/${sha ?: "main"}") })
    }
}

@Composable
private fun AuthorSection() {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    fun openProfile() {
        runCatching { handler.openUri("https://github.com/Shikochin") }.onFailure {
            Toast.makeText(context, appString(R.string.text_could_not_open_github_profile), Toast.LENGTH_SHORT).show()
        }
    }
    MochiListSection(header = appString(R.string.text_developer)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MochiAvatarButton(onClick = ::openProfile, size = 56.dp) {
                Box(Modifier.matchParentSize().background(MochiAvatarDefaults.Gradient),
                    contentAlignment = Alignment.Center) {
                    Text("西", style = MochiTheme.textStyles.body, color = Color.White)
                    AsyncImage("https://avatars.githubusercontent.com/u/60309542?v=4", appString(R.string.text_developer_avatar),
                        Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("西宮 缄", style = MochiTheme.textStyles.body)
                Text("@Shikochin", style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant)
            }
        }
        MochiListRow(title = "GitHub", value = "Shikochin", onClick = ::openProfile, chevron = true,
            leading = {
                MochiIonicon("logo-github", style = MochiIconStyle.Filled, size = 22.dp,
                    tint = MochiTheme.colorScheme.primary)
            })
    }
}
