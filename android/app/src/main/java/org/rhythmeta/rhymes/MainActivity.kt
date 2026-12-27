package org.rhythmeta.rhymes

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.*
import ui.feice.mochi.navigation.*

internal val Context.store by preferencesDataStore("rhymes")
internal val libraryKey = stringPreferencesKey("manual_library_v1")

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshNotificationState()
    }
    internal var notificationsEnabled by mutableStateOf(true)
        private set

    private fun refreshNotificationState() {
        notificationsEnabled = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationState()
    }

    internal fun requestDownloadNotifications() {
        refreshNotificationState()
        if (Build.VERSION.SDK_INT < 33 || notificationsEnabled) return
        val prefs = getSharedPreferences("notifications", MODE_PRIVATE)
        if (prefs.getBoolean("requested", false)) return
        prefs.edit().putBoolean("requested", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLogin(intent)
    }

    private fun handleLogin(intent: Intent) {
        val uri = intent.data ?: return
        if (uri.scheme == "rhymes" && uri.host == "auth" && uri.path == "/callback") {
            (application as RhymesApplication).cloud.callback(uri.toString())
            intent.data = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLogin(intent)
        enableEdgeToEdge()
        setContent {
            val updates = (application as RhymesApplication).updates
            LaunchedEffect(updates) {
                Game.entries.forEach { game ->
                    launch {
                        updates.status(game).first { it.stage != UpdateStage.RESTORING }
                        kotlinx.coroutines.delay(300)
                        if (updates.covers(game).value.active) {
                            requestDownloadNotifications()
                            CatalogService.start(this@MainActivity)
                        }
                    }
                }
            }
            val mai by remember { updates.status(Game.MAIMAI).map { it.installed }.distinctUntilChanged() }
                .collectAsState(initial = null)
            val chuni by remember { updates.status(Game.CHUNITHM).map { it.installed }.distinctUntilChanged() }
                .collectAsState(initial = null)
            val catalogs = remember(mai, chuni) {
                buildMap {
                    mai?.let { put(Game.MAIMAI, it) }
                    chuni?.let { put(Game.CHUNITHM, it) }
                }
            }
            MochiTheme(materials = mochiGlassMaterials()) {
                var failed by remember { mutableStateOf(false) }
                val data by remember {
                    store.data.map { prefs ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            prefs[libraryKey]?.let(Library::decode) ?: Library()
                        }
                    }
                        .catch { failed = true }
                }.collectAsState(initial = null)
                Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
                    if (failed) Text("无法读取本地档案，原始数据已保留。")
                    CompositionLocalProvider(LocalCatalogs provides catalogs) {
                        val library = data ?: return@CompositionLocalProvider
                        Rhymes(library) { update ->
                            store.edit { prefs ->
                                val current = prefs[libraryKey]?.let(Library::decode) ?: Library()
                                prefs[libraryKey] = update(current).encode()
                            }
                        }
                    }
                }
            }
        }
    }
}

internal enum class Page { HOME, BEST, HISTORY, PROFILES, CREATE, RECORD, PHOTO, STATIC_DATA, SONG, ACCOUNT }

@Composable
internal fun Rhymes(library: Library, save: suspend ((Library) -> Library) -> Unit) {
    val tabs = rememberMochiTabScaffoldState()
    val nav = rememberMochiNavigator(Page.HOME.name)
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as RhymesApplication
    val cloud = app.cloud
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    fun imeVisible(): Boolean =
        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    var imeBeforeSong by remember { mutableStateOf(false) }
    var previousRoute by remember { mutableStateOf(nav.current) }
    var restoreSongsIme by remember { mutableStateOf(false) }
    LaunchedEffect(nav.current) {
        val route = nav.current
        if (previousRoute == Page.SONG.name && route == Page.HOME.name && imeBeforeSong) {
            imeBeforeSong = false
            restoreSongsIme = true
        }
        if (route == Page.SONG.name && previousRoute != Page.SONG.name) keyboard?.hide()
        previousRoute = route
    }
    LaunchedEffect(cloud.openAccount) {
        if (cloud.openAccount) {
            if (nav.current != Page.ACCOUNT.name) nav.push(Page.ACCOUNT.name)
            cloud.openAccount = false
        }
    }
    val profile = library.active
    val favorites = library.favorites[profile?.game] ?: app.songPreferences[profile?.game]?.favorites.orEmpty()
    val catalog = LocalCatalogs.current[profile?.game]
    val tracks = catalog?.songs?.get(profile?.server).orEmpty()
    val resolved = remember(library, tracks) { library.resolveSongs(tracks) }
    val best = remember(resolved) { profile?.let(resolved::best) }
    val history = remember(resolved) { resolved.plays.filter { it.profileId == profile?.id }.asReversed() }
    var songSource by rememberSaveable { mutableStateOf<String?>(null) }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }

    // Only the root owns tab back handling. MochiNavHost drives child back gestures.
    BackHandler(!nav.canPop && tabs.selectedIndex != 0) { tabs.select(0) }
    MochiNavHost(nav, modifier = Modifier.fillMaxSize(), predictiveBack = true) { route ->
        val page = Page.valueOf(route)
        fun open(target: Page, from: String? = null) {
            if (nav.current == route && target != page) {
                songSource = from.takeIf { target == Page.SONG }
                nav.push(target.name, from = from)
            }
        }
        fun back() {
            if (nav.current == route) nav.pop()
        }
        when (page) {
            Page.HOME -> RootPages(
                tabs, profile, best, history,
                profiles = { source -> open(Page.PROFILES, source) },
                scores = { historyTab ->
                    val destination = if (historyTab) Page.HISTORY else Page.BEST
                    open(if (profile == null) Page.CREATE else destination, destination.name)
                },
                record = { open(if (profile == null) Page.CREATE else Page.RECORD) },
                staticData = { open(Page.STATIC_DATA) },
                showSong = { source ->
                    if (nav.current != Page.SONG.name) {
                        imeBeforeSong = imeVisible()
                        if (imeBeforeSong) keyboard?.hide()
                        open(Page.SONG, source)
                    }
                },
                account = { open(Page.ACCOUNT) }, favorites = favorites,
                preview = { uri -> photo = uri; open(Page.PHOTO) },
                active = nav.current == route,
                restoreIme = restoreSongsIme,
                onRestoreImeHandled = { restoreSongsIme = false },
            )
            Page.PROFILES, Page.CREATE -> ProfileScreen(
                library, createRequested = page == Page.CREATE, back = ::back, save = save,
            )
            Page.STATIC_DATA -> StaticDataPage(
                (androidx.compose.ui.platform.LocalContext.current.applicationContext as RhymesApplication).updates, ::back,
            )
            Page.ACCOUNT -> CloudAccountPage(cloud, library, ::back, { open(Page.STATIC_DATA) })
            Page.SONG -> {
                val row = remember(songSource, catalog, profile, history) {
                    if (profile == null) null
                    else if (songSource?.startsWith("manual:") == true) {
                        history.firstOrNull { "manual:${it.chart}" == songSource }?.asRow()
                    } else if (catalog != null) {
                        tracks.firstOrNull { "catalog:${it.id}" == songSource }?.asRow(profile, catalog)
                    } else null
                }
                if (profile != null && row != null) {
                    SongDetailPage(row, profile, history, library, favorites, save, ::back)
                } else {
                    MochiLazyLargeTitleScaffold("歌曲详情", navigationIcon = { MochiBackButton(onClick = ::back) }) {
                        item { Text("暂时无法读取歌曲，请检查曲库。") }
                    }
                }
            }
            Page.PHOTO -> PhotoPreview(photo, ::back)
            Page.BEST, Page.HISTORY, Page.RECORD -> {
                if (profile == null || best == null) {
                    LaunchedEffect(route) { back() }
                } else key(profile.id) {
                    ScorePage(page, profile, best, history.filterNot { it.bestOnly }, save, ::back,
                        profiles = { open(Page.PROFILES) }, record = { open(Page.RECORD) })
                }
            }
        }
    }
}

@Composable
private fun ScorePage(
    page: Page, profile: Profile, best: Best, history: List<Play>,
    save: suspend ((Library) -> Library) -> Unit, back: () -> Unit,
    profiles: () -> Unit, record: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(if (page == Page.HISTORY) 1 else 0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    MochiLazyLargeTitleScaffold(
        title = if (page == Page.RECORD) "录入成绩" else "成绩",
        navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 14.dp,
    ) {
        if (error) item { Text("保存失败，请重试。", color = MochiTheme.colorScheme.error) }
        if (page == Page.RECORD) item {
            PlayForm(profile, !busy) { play ->
                if (!busy) {
                    busy = true
                    error = false
                    scope.launch {
                        try {
                            save { it.record(play) }
                            back()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            error = true
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        } else dashboard(profile, best, history, tab, { tab = it }, profiles, record)
    }
}
