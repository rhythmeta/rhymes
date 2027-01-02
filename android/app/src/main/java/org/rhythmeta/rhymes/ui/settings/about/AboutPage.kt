package org.rhythmeta.rhymes.ui.settings.about

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.AsyncImage
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.diagnostics.shareDiagnosticLog
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.update.IncompatibleUpdate
import org.rhythmeta.rhymes.core.update.NightlyUpdate
import org.rhythmeta.rhymes.core.update.NightlyUpdates
import org.rhythmeta.rhymes.core.update.UnsupportedUpdateAbi
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.settings.Setting
import ui.feice.mochi.basic.*
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AboutPage(updates: NightlyUpdates, active: Boolean, check: () -> Unit, back: () -> Unit, tour: () -> Unit, licenses: () -> Unit) {
    var automatic by remember(updates) { mutableStateOf(updates.autoCheck) }
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credits = remember { CreditsState() }
    var sharing by remember { mutableStateOf(false) }

    MochiLargeTitleScaffold(appString(R.string.text_about), navigationIcon = { MochiBackButton(onClick = back) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            var taps by remember { mutableIntStateOf(0) }
            var lastTap by remember { mutableLongStateOf(0L) }
            Column(
                modifier = Modifier.clickable(interactionSource = null, indication = null) {
                    val now = SystemClock.uptimeMillis()
                    taps = if (now - lastTap > 700L) 1 else taps + 1
                    lastTap = now
                    if (taps == 5) {
                        taps = 0
                        tour()
                    }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(112.dp).scale(1.5f))
                Text(stringResource(R.string.app_name), style = MochiTheme.textStyles.largeTitle)
            }
            Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(top = 10.dp)
                    .background(MochiTheme.colorScheme.primary, MochiCapsule)
                    .padding(horizontal = 12.dp, vertical = 4.dp))
            Text(appString(R.string.about_scorebook), style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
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
            CreditsPlayground(credits, active = active, onOpen = { url ->
                runCatching { handler.openUri(url) }.onFailure {
                    Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
}

private enum class UpdateStep { Checking, Current, Available, Downloading, Ready, Failed, Incompatible, UnsupportedAbi }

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
internal fun rememberAppUpdateSheet(
    updates: NightlyUpdates, checkRequested: Boolean, sheet: MochiSheetState, onHandled: () -> Unit,
): @Composable () -> Unit {
    val context = LocalContext.current
    var silent by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
            } catch (_: UnsupportedUpdateAbi) {
                step = UpdateStep.UnsupportedAbi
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

    return {
        MochiSheet(state = sheet, onDismiss = {
            task?.cancel()
            update = null
            file = null
            step = UpdateStep.Checking
        }) {
            UpdatePanel(
                step, update, percent, ::close, { request() }, { request(update) },
                install = {
                    if (context.packageManager.canRequestPackageInstalls()) install()
                    else runCatching {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                    }.onFailure { step = UpdateStep.Failed }
                }
            )
        }
    }
}

@Composable
private fun UpdatePanel(
    step: UpdateStep, update: NightlyUpdate?, percent: Int, close: () -> Unit,
    check: () -> Unit, download: () -> Unit, install: () -> Unit,
) {
    val context = LocalContext.current
    val build = update.takeUnless { step == UpdateStep.Current }
    val title = when {
        build != null -> R.string.text_update_available
        step == UpdateStep.Current -> R.string.text_up_to_date
        else -> R.string.text_check_for_updates
    }
    val canInstall = context.packageManager.canRequestPackageInstalls()
    val message = when (step) {
        UpdateStep.Checking -> R.string.text_checking_versions
        UpdateStep.Current -> R.string.update_latest_description
        UpdateStep.Downloading -> if (percent == 100) R.string.text_verifying else null
        UpdateStep.Ready -> if (canInstall) R.string.update_ready else R.string.update_permission
        UpdateStep.Failed -> R.string.update_failed
        UpdateStep.Incompatible -> R.string.update_incompatible
        UpdateStep.UnsupportedAbi -> R.string.update_unsupported_abi
        UpdateStep.Available -> null
    }

    // Mochi measures the sheet at its largest detent. Limit the scroll viewport to the
    // visible portion as the user drags between the floating and expanded states.
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val visible = remember(windowHeight) { mutableIntStateOf(windowHeight / 2) }
    Column(Modifier.fillMaxSize().onGloballyPositioned {
        visible.intValue = (windowHeight - it.positionInWindow().y.toInt()).coerceAtLeast(windowHeight / 2)
    }.layout { measurable, constraints ->
        val height = visible.intValue.coerceAtMost(constraints.maxHeight)
        val content = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(content.width, constraints.maxHeight) { content.place(0, 0) }
    }.navigationBarsPadding()) {
        MochiSheetHeader(
            title = appString(title),
            navigationIcon = {
                if (build != null && step != UpdateStep.Downloading) {
                    MochiBarIconButton({
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, build.apkUrl())
                        }
                        runCatching { context.startActivity(Intent.createChooser(share, null)) }.onFailure {
                            Toast.makeText(context, appString(R.string.text_could_not_share), Toast.LENGTH_SHORT).show()
                        }
                    }) { Symbol("share", label = appString(R.string.text_share)) }
                }
            },
            actions = {
                if (step == UpdateStep.Available || step == UpdateStep.Failed && build != null ||
                    step == UpdateStep.Incompatible) {
                    MochiBarIconButton(download, enabled = step != UpdateStep.Incompatible,
                        colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                        Symbol("download", MochiTheme.colorScheme.onPrimary, label = appString(R.string.text_download))
                    }
                }
            },
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 26.dp, end = 26.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (build != null) BuildDetails(build)
            if (message != null) Text(appString(message), style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant)
            if (step == UpdateStep.Checking || step == UpdateStep.Downloading && percent == 100)
                MochiProgressBar(modifier = Modifier.fillMaxWidth())
            if (step == UpdateStep.Failed && build != null) {
                MochiButton(check, Modifier.fillMaxWidth(), style = MochiButtonStyle.Tonal) {
                    Text(appString(R.string.text_check_for_updates))
                }
            }
            if (step == UpdateStep.Failed || step == UpdateStep.UnsupportedAbi || step == UpdateStep.Incompatible) {
                val handler = LocalUriHandler.current
                MochiButton({
                    runCatching { handler.openUri(build?.runUrl ?: "https://github.com/rhythmeta/rhymes/actions/workflows/build-apk.yml") }
                        .onFailure { Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show() }
                }, Modifier.fillMaxWidth(), style = MochiButtonStyle.Tonal) { Text(appString(R.string.update_github)) }
            }
            when (step) {
                UpdateStep.Downloading -> Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    MochiButton(close, Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
                        Text(appString(R.string.text_cancel))
                    }
                    DownloadProgress(percent, Modifier.weight(1f))
                }
                UpdateStep.Ready -> MochiButton(install, Modifier.fillMaxWidth()) {
                    Text(appString(if (canInstall) R.string.update_install else R.string.update_allow))
                }
                UpdateStep.Failed -> if (build == null) {
                    MochiButton(check, Modifier.fillMaxWidth()) { Text(appString(R.string.text_retry)) }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun DownloadProgress(percent: Int, modifier: Modifier) {
    val fraction by animateFloatAsState(percent / 100f, tween(320), label = "download")
    val colors = MochiTheme.colorScheme
    val label = appString(R.string.text_download_percent, percent)
    Box(modifier.clip(MochiCapsule).background(colors.primary.copy(alpha = .12f))
        .progressSemantics(percent / 100f).defaultMinSize(minHeight = 46.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = MochiTheme.textStyles.subhead, color = colors.primary)
        Box(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
            clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() }
        }.background(colors.primary), contentAlignment = Alignment.Center) {
            Text(label, style = MochiTheme.textStyles.subhead, color = colors.onPrimary)
        }
    }
}

@Composable
private fun UpdateInfoRow(title: String, value: String, monospace: Boolean = false) {
    Column(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.onSurface.copy(alpha = .055f),
        MochiRoundedRectangle(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        val body = MochiTheme.textStyles.body
        Text(value, style = if (monospace) body.copy(fontFamily = FontFamily.Monospace) else body)
    }
}

@Composable
private fun BuildDetails(build: NightlyUpdate) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val muted = MochiTheme.colorScheme.onSurfaceVariant
    val repo = "https://github.com/rhythmeta/rhymes"
    fun open(url: String) {
        runCatching { handler.openUri(url) }.onFailure {
            Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show()
        }
    }
    Text("${BuildConfig.VERSION_CODE} → ${build.code}", style = MochiTheme.textStyles.body, color = muted)
    val sha = build.commit.takeIf { it.matches(Regex("[0-9a-f]{40}")) }
    if (sha != null) UpdateInfoRow(appString(R.string.update_branch), "main · ${sha.take(8)}", true)
    if (build.author.isNotBlank()) UpdateInfoRow(appString(R.string.update_author), build.author)
    if (build.builtAt > 0) {
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, LocalConfiguration.current.locales[0])
        UpdateInfoRow(appString(R.string.update_built), format.format(Date(build.builtAt * 1000)))
    }
    Text(appString(R.string.update_changes), modifier = Modifier.padding(top = 4.dp),
        style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold))
    build.changes.forEach { change ->
        Column(Modifier.fillMaxWidth().clickable { open("$repo/commit/${change.sha}") },
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("• ${change.title}", style = MochiTheme.textStyles.subhead)
            Text(change.sha.take(8), style = MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace), color = muted)
        }
    }
    if (build.incomplete) Text(appString(R.string.update_incomplete), style = MochiTheme.textStyles.footnote, color = muted)
    val current = BuildConfig.BUILD_COMMIT
    val url = if (sha != null && current != sha && current.matches(Regex("[0-9a-f]{40}")))
        "$repo/compare/$current...$sha" else "$repo/commits/${sha ?: "main"}"
    MochiButton({ open(url) }, Modifier.fillMaxWidth(), style = MochiButtonStyle.Tonal) {
        Text(appString(R.string.update_history))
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
