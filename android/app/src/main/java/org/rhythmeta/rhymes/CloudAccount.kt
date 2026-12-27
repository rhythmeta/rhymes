package org.rhythmeta.rhymes

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.edit
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val clients = persistentListOf("rhymes", "maimaid", "chunithmd")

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
    internal val api by lazy { RhythmetaClient(AndroidSecretStore(app)) }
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
                message = "无法打开登录页，请安装或启用支持通行密钥的浏览器。"
            } catch (e: RhythmetaApiError) {
                message = if (e.status == 401) "登录已过期，请重新登录。" else "云端请求失败（${e.status}），请稍后重试。"
            } catch (e: BackupImportError) {
                message = e.message
            } catch (e: IllegalArgumentException) {
                message = e.message?.takeIf { it.startsWith("请先") || it.startsWith("备份超过") }
                    ?: "云端返回的数据格式无效，请刷新后重试。"
            } catch (_: Exception) {
                message = "操作失败，请检查网络和存储空间后重试。"
            } finally {
                user = api.session.value?.user
                if (user == null) backups = emptyMap()
                active = null
            }
        }
    }

    private suspend fun reload() {
        val lists = clients.associateWith { api.listBackups(it) }
        withContext(Dispatchers.Main) { backups = lists }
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
                return@runTask "登录回调无效或已过期，请重新登录。"
            }
            reload()
            "已登录 Rhythmeta"
        }
    }

    fun logout() = runTask(CloudTask.Logout) { api.logout(); "已退出登录" }

    private fun local(encoded: String?): Library {
        val data = encoded?.let(Library::decode) ?: Library()
        return data.copy(favorites = app.songPreferences.mapValues { it.value.favorites } + data.favorites)
    }

    fun backup() = runTask(CloudTask.Backup) {
        val data = local(app.store.data.first()[libraryKey])
        val images = data.profiles.mapNotNull { p -> p.avatarFile?.let { p.id to avatars.bytes(it) } }.toMap()
        api.backup(BackupCodec.encode(data, images), data.profiles.size, Build.MODEL.ifBlank { "Android" })
        reload()
        "已创建 rhymes 备份"
    }

    fun restore(backup: CloudBackup) = runTask(CloudTask.Restore(backup.id)) {
        val replace = backup.game == "rhymes"
        val baseline = app.store.data.first()[libraryKey]
        val parts = api.download(backup)
        val staged = mutableListOf<String>()
        var merged = if (replace) Library(favorites = Game.entries.associateWith { emptySet() }) else local(baseline)
        try {
            for (part in parts) {
                val game = Game.entries.single { it.backupName == part.game }
                val catalog = app.updates.status(game).value.installed
                require(catalog != null || replace || part.scores.isEmpty() && part.playRecords.isEmpty()) {
                    "请先在静态数据中下载 ${games[game.ordinal]} 曲库，再引继成绩。"
                }
                val files = part.profiles.mapIndexedNotNull { index, profile ->
                    if (profile.avatar.isEmpty() || merged.profiles.any { it.game == game && it.sourceId == profile.id }) null
                    else try {
                        profile.id to avatars.stage(profile.avatar).also(staged::add)
                    } catch (e: IllegalArgumentException) {
                        throw BackupImportError("第 ${index + 1} 个档案的头像格式或尺寸不受支持。", e)
                    }
                }.toMap()
                merged = try {
                    merged.mergeBackup(part, catalog, files, Profile::versionLabel)
                } catch (e: IllegalArgumentException) {
                    throw BackupImportError("${part.game} 档案或成绩合并失败，本机数据未更改。", e)
                }
            }
            val encoded = merged.encode()
            app.store.edit { prefs ->
                if (prefs[libraryKey] != baseline) throw BackupImportError("本机档案已变更，请重试引继或恢复。")
                prefs[libraryKey] = encoded
            }
        } catch (error: Exception) {
            withContext(NonCancellable) { staged.forEach { avatars.remove(it) } }
            throw error
        }
        if (replace) local(baseline).profiles.forEach { avatars.remove(it.avatarFile) }
        "已${if (replace) "恢复" else "合并"}，当前共 ${merged.profiles.size} 个档案、${merged.plays.count { !it.bestOnly }} 条游玩记录。"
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
                Text(user?.handle ?: "登录云端", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = styles.navTitle.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp))
                Text(user?.email ?: "通过邮箱登录以启用安全的云端同步", style = styles.subhead, color = muted)
            }
        }
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Symbol("lock", muted, 14)
            Text("账户信息用于启用云端同步，令牌会加密存储在本机。", style = styles.footnote, color = muted)
        }
    }
}

@Composable
private fun CloudLoginActions(cloud: CloudAccount, openRegistration: (String) -> Unit) {
    val context = LocalContext.current
    MochiListSection(header = "Rhythmeta") {
        CloudActionRow("登录", "log-in", !cloud.busy, loading = cloud.active == CloudTask.Login) {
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
        CloudActionRow("注册", "circle-plus", !cloud.busy, loading = cloud.active == CloudTask.Register) {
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
    var source by rememberSaveable { mutableIntStateOf(0) }
    val client = clients[source]
    val legacy = client != "rhymes"
    val entries = cloud.backups[client]
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale).withZone(ZoneId.systemDefault())
    }
    MochiSegmentedControl(source, { source = it }, clients, Modifier.fillMaxWidth())
    if (legacy) {
        MochiListSection(footer = "引继前请先下载对应游戏的曲库。引继会合并本机数据，保留旧客户端的云端备份。") {
            MochiListRow("管理静态曲库", onClick = staticData, chevron = true)
        }
    }
    if (entries.isNullOrEmpty() && !cloud.busy) {
        Text(if (entries == null) "请刷新备份列表。" else "暂无云备份。",
            modifier = Modifier.padding(16.dp), color = MochiTheme.colorScheme.onSurfaceVariant)
    }
    entries.orEmpty().forEach { entry ->
        val date = remember(entry.committedAt, formatter) {
            runCatching { formatter.format(Instant.parse(entry.committedAt)) }.getOrDefault(entry.committedAt)
        }
        MochiListSection(header = date) {
            MochiListRow(entry.deviceName, value = "${entry.profileCount} 个档案")
            CloudActionRow(
                if (legacy) "引继 $client 备份" else "从云端恢复", "cloud-download", !cloud.busy,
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
            Text("退出登录")
        }
    }
    MochiDialog(visible = confirm, onDismissRequest = { confirm = false },
        title = "退出登录", message = "确定退出当前账号吗？本机档案和成绩会保留。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
            MochiDialogAction("退出登录", MochiDialogActionRole.Destructive, enabled = !cloud.busy) {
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
        title = "云端账户",
        navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp,
    ) {
        CloudAccountSummary(user)
        if (user == null) {
            CloudLoginActions(cloud) { registrationUrl = it }
            return@MochiLargeTitleScaffold
        }
        MochiListSection(header = "数据同步",
            footer = "手动创建 rhymes 备份，保留最近三份。持有下载链接的人可读取备份，请勿分享。") {
            CloudActionRow("备份到云端", "cloud-upload", enabled && library.active != null,
                loading = cloud.active == CloudTask.Backup, onClick = cloud::backup)
            CloudActionRow("刷新备份列表", "refresh-cw", enabled,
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
            title = if (restore) "恢复 rhymes 备份？" else "引继 ${entry.game}？",
            message = if (restore) "将替换两个游戏的本地档案、成绩与收藏。建议先备份当前数据。"
                else "下载并校验这份备份，合并档案、成绩和收藏。保留已有记录与当前档案。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirm = false },
                MochiDialogAction(if (restore) "替换并恢复" else "合并", enabled = enabled) {
                    confirm = false
                    cloud.restore(entry)
                },
            ))
    }
    MochiToastHost(toast)
}
