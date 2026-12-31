package org.rhythmeta.rhymes

import org.rhythmeta.rhymes.ui.components.RhymesLazyPage
import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.core.font.AppFontRepository
import org.rhythmeta.rhymes.core.font.LocalAppFontRepository
import org.rhythmeta.rhymes.core.font.withFontFamily
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.update.NightlyUpdates
import org.rhythmeta.rhymes.ui.best.BestPreferences
import org.rhythmeta.rhymes.ui.best.BestTablePage
import org.rhythmeta.rhymes.ui.best.LocalBestPreferences
import org.rhythmeta.rhymes.ui.catalog.asRow
import org.rhythmeta.rhymes.ui.chart.ChartPreviewPage
import org.rhythmeta.rhymes.ui.collectibles.CollectibleDetailPage
import org.rhythmeta.rhymes.ui.collectibles.CollectiblesPage
import org.rhythmeta.rhymes.ui.collectibles.UnlistedSongPage
import org.rhythmeta.rhymes.ui.collections.CollectionsPage
import org.rhythmeta.rhymes.ui.community.CommunityAliasPage
import org.rhythmeta.rhymes.ui.components.sharedArtworkSource
import org.rhythmeta.rhymes.ui.constanttable.ConstantTablePage
import org.rhythmeta.rhymes.ui.dan.DanDetailPage
import org.rhythmeta.rhymes.ui.dan.DanPage
import org.rhythmeta.rhymes.ui.navigation.LocalPageActive
import org.rhythmeta.rhymes.ui.navigation.RootPages
import org.rhythmeta.rhymes.ui.onboarding.OnboardingPage
import org.rhythmeta.rhymes.ui.overpower.OverPowerPage
import org.rhythmeta.rhymes.ui.plate.PlatePage
import org.rhythmeta.rhymes.ui.profile.ProfileScreen
import org.rhythmeta.rhymes.ui.profile.automaticVersion
import org.rhythmeta.rhymes.ui.random.RandomSongPage
import org.rhythmeta.rhymes.ui.random.RandomSongSession
import org.rhythmeta.rhymes.ui.recommendation.RecommendationPage
import org.rhythmeta.rhymes.ui.scorequery.ScoreQueryPage
import org.rhythmeta.rhymes.ui.settings.AppearancePage
import org.rhythmeta.rhymes.ui.settings.CloudAccountPage
import org.rhythmeta.rhymes.ui.settings.StaticDataPage
import org.rhythmeta.rhymes.ui.settings.WidgetPage
import org.rhythmeta.rhymes.ui.settings.about.AboutPage
import org.rhythmeta.rhymes.ui.settings.about.LicenseDocument
import org.rhythmeta.rhymes.ui.settings.about.LicensePage
import org.rhythmeta.rhymes.ui.settings.about.LicenseTextPage
import org.rhythmeta.rhymes.ui.settings.about.rememberAppUpdateSheet
import org.rhythmeta.rhymes.ui.settings.imports.ArchiveImportPage
import org.rhythmeta.rhymes.ui.settings.imports.AstroDxImportPage
import org.rhythmeta.rhymes.ui.settings.imports.OtogamePage
import org.rhythmeta.rhymes.ui.settings.imports.ScoreImportPage
import org.rhythmeta.rhymes.ui.settings.imports.SdgaPage
import org.rhythmeta.rhymes.ui.settings.imports.ImportProfilePrompt
import org.rhythmeta.rhymes.ui.settings.imports.SgwcmaidPage
import org.rhythmeta.rhymes.ui.settings.imports.WahlapImportPage
import org.rhythmeta.rhymes.ui.song.SongDetailPage
import org.rhythmeta.rhymes.ui.theme.ColorPreset
import org.rhythmeta.rhymes.ui.theme.ThemePreferences
import org.rhythmeta.rhymes.ui.theme.ThemeSettings
import org.rhythmeta.rhymes.wahlap.WahlapCapture
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiThemeRevealHost
import ui.feice.mochi.effect.content.MochiThemeRevealState
import ui.feice.mochi.effect.content.rememberMochiThemeRevealState
import ui.feice.mochi.effect.content.revealIfShadeChanges
import ui.feice.mochi.icons.LocalMochiIconStyle
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.ios.iosColorScheme
import ui.feice.mochi.ios.iosControlPalette
import ui.feice.mochi.navigation.*
import ui.feice.mochi.nothing.nothingColorScheme
import ui.feice.mochi.theme.*

internal val Context.store by preferencesDataStore("rhymes")
internal val libraryKey = stringPreferencesKey("manual_library_v1")

class MainActivity : ComponentActivity() {
    // Reuse the immutable snapshot only when it matches the exact DataStore payload.
    @Volatile private var snapshot: Pair<String, Library>? = null

    private fun readLibrary(raw: String?): Library {
        if (raw == null) return Library()
        snapshot?.let { if (it.first == raw) return it.second }
        return Library.decode(raw).also { snapshot = raw to it }
    }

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
        WahlapCapture.setAppForeground(true)
        refreshNotificationState()
    }

    override fun onPause() {
        super.onPause()
        WahlapCapture.setAppForeground(false)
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
        handleLink(intent)
    }

    private var cabinetLink by mutableStateOf<String?>(null)
    private var collectionLink by mutableStateOf<String?>(null)
    private var netReturn by mutableStateOf(false)

    private fun handleLink(intent: Intent) {
        val uri = intent.data ?: return
        val cabinetCode = SgwcmaidDeepLink.extractCode(uri.toString())
        if (cabinetCode != null || SgwcmaidDeepLink.isCabinetLink(uri.toString())) {
            cabinetLink = cabinetCode.orEmpty()
            intent.data = null
        } else if ((uri.scheme == "rhymes" && uri.host == "collection") ||
            (uri.scheme == "https" && uri.host == "dash.rhythmeta.org" && uri.path?.startsWith("/collection/") == true)) {
            collectionLink = uri.toString()
            intent.data = null
        } else if (uri.scheme == "rhymes" && uri.host == "auth" && uri.path == "/callback") {
            (application as RhymesApplication).cloud.callback(uri.toString())
            intent.data = null
        } else if (uri.scheme == "rhymes" && uri.host == "import" && uri.path == "/net") {
            netReturn = true
            intent.data = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLink(intent)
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
            val ongeki by remember { updates.status(Game.ONGEKI).map { it.installed }.distinctUntilChanged() }
                .collectAsState(initial = null)
            val catalogs = remember(mai, chuni, ongeki) {
                buildMap {
                    mai?.let { put(Game.MAIMAI, it) }
                    chuni?.let { put(Game.CHUNITHM, it) }
                    ongeki?.let { put(Game.ONGEKI, it) }
                }
            }
            val preferences = remember { ThemePreferences(this@MainActivity) }
            var theme by remember((application as RhymesApplication).preferenceRevision) { mutableStateOf(preferences.load()) }
            val reveal = rememberMochiThemeRevealState()
            val systemDark = isSystemInDarkTheme()
            RhymesTheme(theme, reveal) {
                var failed by remember { mutableStateOf(false) }
                val data by remember {
                    store.data.map { prefs ->
                        withContext(Dispatchers.Default) {
                            readLibrary(prefs[libraryKey])
                        }
                    }
                        .catch { failed = true }
                }.collectAsState(initial = null)
                Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
                    if (failed) Text(appString(R.string.text_cannot_read_local_profiles_original_data_is))
                    val displayCatalogs = remember(catalogs, data?.active) {
                        val player = data?.active
                        val activeCatalog = catalogs[player?.game]
                        if (player?.server == Server.CN && activeCatalog != null)
                            catalogs + (player.game to activeCatalog.forDisplay(player))
                        else catalogs
                    }
                    CompositionLocalProvider(LocalCatalogs provides displayCatalogs) {
                        val library = data ?: return@CompositionLocalProvider
                        Rhymes(library, theme, collectionLink, { collectionLink = null },
                            cabinetLink, { cabinetLink = null },
                            netReturn, { netReturn = false }, onThemeChange = { transform ->
                            val next = transform(theme)
                            reveal.revealIfShadeChanges(theme.mode.isDark(systemDark), next.mode.isDark(systemDark)) {
                                theme = next
                                preferences.save(next)
                            }
                        }) { update ->
                            withContext(Dispatchers.Default) {
                                store.edit { prefs ->
                                    val next = update(readLibrary(prefs[libraryKey]))
                                    val encoded = next.encode()
                                    snapshot = encoded to next
                                    prefs[libraryKey] = encoded
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RhymesTheme(settings: ThemeSettings, reveal: MochiThemeRevealState, content: @Composable () -> Unit) {
    val controller = remember(settings.mode, settings.accentColor, settings.paletteStyle) {
        ThemeController(
            colorSchemeMode = settings.mode,
            keyColor = settings.accentColor,
            paletteStyle = settings.paletteStyle,
        )
    }
    val dark = settings.mode.isDark(isSystemInDarkTheme())
    val colors = when (settings.preset) {
        ColorPreset.CUSTOM -> controller.currentColorScheme()
        ColorPreset.IOS -> iosColorScheme(dark)
        ColorPreset.NOTHING -> nothingColorScheme(dark)
    }
    val materials = remember(settings.glass, settings.topBarStyle) {
        val edge = MochiScrollEdge.of(settings.topBarStyle)
        if (settings.glass) mochiGlassMaterials(scrollEdge = edge) else MochiMaterials(scrollEdge = edge)
    }
    val app = LocalContext.current.applicationContext
    val repository = remember(app) { AppFontRepository(app) }
    val locale = LocalConfiguration.current.locales[0]
    val styles by produceState(defaultTextStyles(), settings.fonts, locale, repository.cacheRevision) {
        val family = repository.resolve(settings.fonts, locale)
        value = if (family == null) defaultTextStyles() else defaultTextStyles().withFontFamily(family)
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalMochiIconStyle provides MochiIconStyle.Filled,
        LocalMochiControlPalette provides (if (settings.preset == ColorPreset.IOS) iosControlPalette(dark) else null),
        LocalAppFontRepository provides repository,
        LocalDensity provides Density(density.density * settings.pageScale, density.fontScale),
    ) {
        MochiThemeRevealHost(reveal, Modifier.fillMaxSize()) {
            MochiTheme(colors = colors, textStyles = styles, materials = materials, content = content)
        }
    }
}

internal val LocalProfileBests = compositionLocalOf<Map<Profile, Best>> { emptyMap() }

internal fun Library.resolvedFor(player: Profile, catalog: InstalledCatalog?): Library =
    copy(activeId = player.id, plays = playsFor(player.id))
        .resolveSongs(catalog?.songs?.get(player.server).orEmpty())

internal enum class Page { HOME, TOUR, BEST, COLLECTIONS, FOLDER, COLLECTIBLES, COLLECTIBLE, UNLISTED, DAN, DAN_DETAIL, OVERPOWER, OP_LEVEL, SCORES, RECOMMEND, PLATE, CONSTANTS, RANDOM, ALIASES, PROFILES, CREATE, STATIC_DATA, SONG, PREVIEW, ACCOUNT, THEME, WIDGET, ABOUT, LICENSES, LICENSE_TEXT, FISH_IMPORT, LXNS_IMPORT, ARCHIVE, ASTRO_DX, OTOGAME, NET_IMPORT, SGWCMAID, SDGA }

@Composable
internal fun Rhymes(
    stored: Library,
    theme: ThemeSettings,
    collectionLink: String?, consumeLink: () -> Unit,
    cabinetLink: String?, consumeCabinetLink: () -> Unit,
    netReturn: Boolean, consumeNetReturn: () -> Unit,
    onThemeChange: ((ThemeSettings) -> ThemeSettings) -> Unit,
    save: suspend ((Library) -> Library) -> Unit,
) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as RhymesApplication
    val needsProfile = stored.profiles.isEmpty()
    // Keep the first-run host alive until the profile editor has finished closing.
    var firstRun by remember { mutableStateOf(needsProfile) }
    if (firstRun || needsProfile) {
        val tour = rememberMochiNavigator(Page.TOUR.name)
        MochiNavHost(tour, modifier = Modifier.fillMaxSize(), predictiveBack = theme.predictiveBack && Build.VERSION.SDK_INT >= 34) {
            OnboardingPage(
                firstRun = true, needsProfile = needsProfile, updates = app.updates,
                save = save, finish = { if (!needsProfile) firstRun = false },
            )
        }
        return
    }

    val tabs = rememberMochiTabScaffoldState()
    val nav = rememberMochiNavigator(Page.HOME.name)
    val collectionToast = rememberMochiToastState()
    val cloud = app.cloud
    val nightlyUpdates = remember(app) { NightlyUpdates(app) }
    var checkRequested by remember { mutableStateOf(false) }
    val updateSheetState = rememberMochiSheetState()
    val updateSheet = rememberAppUpdateSheet(nightlyUpdates, checkRequested, updateSheetState) { checkRequested = false }
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    fun imeVisible(): Boolean =
        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    var imeBeforeSong by remember { mutableStateOf(false) }
    var previousRoute by remember { mutableStateOf(nav.current) }
    var restoreSongsIme by remember { mutableStateOf(false) }
    LaunchedEffect(nav.current) {
        val route = nav.current
        if (previousRoute.startsWith("SONG:") && route == Page.HOME.name && imeBeforeSong) {
            imeBeforeSong = false
            restoreSongsIme = true
        }
        if (route.startsWith("SONG:") && !previousRoute.startsWith("SONG:")) keyboard?.hide()
        previousRoute = route
    }
    LaunchedEffect(cloud.openAccount) {
        if (cloud.openAccount) {
            if (nav.current != Page.ACCOUNT.name) nav.push(Page.ACCOUNT.name)
            cloud.openAccount = false
        }
    }
    val switchScope = rememberCoroutineScope()
    // Show the selection immediately, until the persisted active profile changes.
    var pendingId by remember(stored.activeId) { mutableStateOf<String?>(null) }
    val library = remember(stored, pendingId) {
        val id = pendingId
        if (id != null && id != stored.activeId && stored.profiles.any { it.id == id }) {
            stored.select(id)
        } else stored
    }
    val profile = library.active
    var cabinetCode by remember { mutableStateOf("") }
    LaunchedEffect(nav.current) {
        if (Page.SGWCMAID.name !in nav.backStack) cabinetCode = ""
    }
    fun openCabinet(code: String) {
        cabinetCode = code
        if (nav.current != Page.SGWCMAID.name) nav.push(Page.SGWCMAID.name)
    }
    LaunchedEffect(cabinetLink) {
        if (cabinetLink != null) {
            openCabinet(cabinetLink)
            consumeCabinetLink()
        }
    }
    LaunchedEffect(netReturn, profile?.id) {
        if (netReturn) {
            if (nav.current != Page.NET_IMPORT.name) nav.push(Page.NET_IMPORT.name)
            consumeNetReturn()
        }
    }
    LaunchedEffect(collectionLink, profile?.id) {
        if (collectionLink != null) {
            val target = if (profile == null) Page.CREATE else Page.COLLECTIONS
            if (nav.current != target.name) nav.push(target.name)
        }
    }
    val favorites = library.favorites[profile?.game] ?: app.songPreferences[profile?.game]?.favorites.orEmpty()
    val catalogs = LocalCatalogs.current
    val catalog = catalogs[profile?.game]
    val tracks = catalog?.songs?.get(profile?.server).orEmpty()
    val chuniItems = remember { org.rhythmeta.rhymes.ui.collectibles.ChuniCollectionState(app.updates.chuniCollectibles) }
    val browsing = profile?.game == Game.CHUNITHM &&
        (Page.COLLECTIBLES.name in nav.backStack || Page.PLATE.name in nav.backStack)
    LaunchedEffect(browsing, chuniItems.attempt) {
        if (browsing) chuniItems.load()
    }
    val resolved = remember(library.plays, profile, catalog) {
        if (profile == null) library.copy(plays = emptyList()) else library.resolvedFor(profile, catalog)
    }
    // Compute the active card first and reuse each result when switching profiles.
    val bests = remember(library.plays, library.profiles, catalogs, java.time.LocalDate.now()) {
        mutableStateMapOf<Profile, Best>()
    }
    LaunchedEffect(bests, profile) {
        if (profile == null) return@LaunchedEffect
        for (player in listOf(profile) + library.profiles.filterNot { it.id == profile.id }) {
            if (player in bests) continue
            val playerCatalog = catalogs[player.game]
            if (player.game != Game.CHUNITHM && playerCatalog == null) continue
            val computed = withContext(Dispatchers.Default) {
                val scores = if (player == profile) resolved else library.resolvedFor(player, playerCatalog)
                val version = player.takeIf { it.game != Game.CHUNITHM }
                    ?.automaticVersion(playerCatalog?.versions ?: VersionIndex.bundled)
                scores.best(player, playerCatalog, version)
            }
            if (computed != null) bests[player] = computed
        }
    }
    val widgets = app.ratingWidgets
    val widgetPlayer = widgets.player(stored)
    val widgetBest = widgetPlayer?.let { bests[it] }
    LaunchedEffect(widgetPlayer, widgetBest, catalogs, theme.fonts,
        LocalAppFontRepository.current.cacheRevision, LocalConfiguration.current.locales[0]) {
        widgets.sync(widgetPlayer, widgetBest)
    }
    val best = profile?.let { bests[it] }
    val history = remember(resolved) { resolved.plays.asReversed() }
    val opReport = key(profile?.id, profile?.server, catalog, history) {
        val report by produceState<OverPowerReport?>(null) {
            if (profile?.game == Game.CHUNITHM && catalog != null) {
                value = withContext(Dispatchers.Default) { catalog.overPowerReport(profile, history, profile.automaticVersion(catalog.versions)) }
            }
        }
        report
    }
    val activateSwitcherProfile: suspend (String) -> Boolean = { id ->
        pendingId = id
        switchScope.async {
            try {
                save { it.select(id) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (pendingId == id) pendingId = null
                false
            }
        }.await()
    }

    // Closing cards still draw above the tabs after the last child has been popped.
    fun finishTabReturn() {
        if (!nav.canPop) nav.popToRootImmediately()
    }
    BackHandler(!nav.canPop && tabs.selectedIndex != 0) {
        finishTabReturn()
        tabs.select(0)
    }
    val randomSession = remember(profile?.id, app.preferenceRevision) { RandomSongSession(app.songPreferences.getValue(profile?.game ?: Game.MAIMAI)) }
    val bestPreferences = remember(profile?.id, app.preferenceRevision) { profile?.let { BestPreferences(app, it) } }
    CompositionLocalProvider(LocalBestPreferences provides bestPreferences, LocalProfileBests provides bests) {
    MochiNavHost(nav, modifier = Modifier.fillMaxSize(), predictiveBack = theme.predictiveBack && Build.VERSION.SDK_INT >= 34) { route ->
        val page = Page.valueOf(route.substringBefore(':'))
        fun open(target: Page, from: String? = null, source: String? = from, chart: String? = null) {
            if (nav.current == route && target != page) {
                // A board can open another song while the original detail page is on the stack.
                val destination = if (target == Page.SONG) {
                    // One song can have multiple visible cards. Keep the clicked card key for the return morph.
                    "SONG:${chart.orEmpty()}:@${Uri.encode(from.orEmpty())}:${requireNotNull(source)}"
                } else target.name
                nav.push(destination, from = from)
            }
        }
        fun back() {
            if (nav.current == route) nav.pop()
        }
        @Composable
        fun WithImportProfile(target: ImportTarget, title: Int, content: @Composable (Profile, List<Profile>) -> Unit) {
            val eligible = remember(library.profiles, target) { library.profiles.filter(target::accepts) }
            if (profile != null && target.accepts(profile)) {
                content(profile, eligible)
            } else {
                ImportProfilePrompt(appString(title), target, profile, best, eligible, activateSwitcherProfile, ::back) {
                    if (nav.current == route) nav.push("CREATE:${target.name}")
                }
            }
        }
        CompositionLocalProvider(LocalPageActive provides { nav.current == route }) {
        when (page) {
            Page.TOUR -> OnboardingPage(
                firstRun = false, needsProfile = false,
                updates = app.updates, save = save, finish = ::back,
            )
            Page.HOME -> RootPages(
                tabs, profile, best, history,
                onTabSelected = ::finishTabReturn,
                allProfiles = library.profiles,
                activateProfile = activateSwitcherProfile,
                saveProfile = { updated -> save { it.edit(updated) } },
                profiles = { source -> open(Page.PROFILES, source) },
                openAliases = { open(Page.ALIASES, Page.ALIASES.name) },
                opReport = opReport,
                openOverPower = { open(Page.OVERPOWER, Page.OVERPOWER.name) },
                openScores = { open(if (profile == null) Page.CREATE else Page.SCORES, Page.SCORES.name) },
                openRecommendations = { open(if (profile == null) Page.CREATE else Page.RECOMMEND, Page.RECOMMEND.name) },
                openDan = { open(if (profile == null) Page.CREATE else Page.DAN, Page.DAN.name) },
                openCollectibles = { open(if (profile == null) Page.CREATE else Page.COLLECTIBLES, Page.COLLECTIBLES.name) },
                openPlate = { open(if (profile == null) Page.CREATE else Page.PLATE, Page.PLATE.name) },
                openConstants = { open(if (profile == null) Page.CREATE else Page.CONSTANTS, Page.CONSTANTS.name) },
                openCollections = { open(if (profile == null) Page.CREATE else Page.COLLECTIONS, Page.COLLECTIONS.name) },
                openRandom = { open(if (profile == null) Page.CREATE else Page.RANDOM, Page.RANDOM.name) },
                openBest = { open(if (profile == null) Page.CREATE else Page.BEST, Page.BEST.name) },
                staticData = { open(Page.STATIC_DATA) },
                showSong = { source ->
                    if (nav.current == route) {
                        imeBeforeSong = imeVisible()
                        if (imeBeforeSong) keyboard?.hide()
                        open(Page.SONG, source)
                    }
                },
                theme = { open(Page.THEME) },
                widget = { open(Page.WIDGET) },
                about = { open(Page.ABOUT) },
                sgwcmaid = ::openCabinet,
                sdga = { open(Page.SDGA) },
                otogame = { open(Page.OTOGAME) },
                importNet = { open(Page.NET_IMPORT) },
                archive = { open(Page.ARCHIVE) },
                astroDx = { open(Page.ASTRO_DX) },
                importScores = { open(if (it == ScoreSource.FISH) Page.FISH_IMPORT else Page.LXNS_IMPORT) },
                account = { open(Page.ACCOUNT) }, favorites = favorites,
                scanData = { if (nav.current == route) nav.push("STATIC_DATA:scan") },
                record = { play -> save { data -> data.record(play) } },
                active = nav.current == route,
                restoreIme = restoreSongsIme,
                onRestoreImeHandled = { restoreSongsIme = false },
            )
            Page.PROFILES, Page.CREATE -> ProfileScreen(
                library, createRequested = page == Page.CREATE, back = ::back, save = save,
                importTarget = ImportTarget.entries.find { it.name == route.substringAfter(':', "") },
            )
            Page.STATIC_DATA -> StaticDataPage(
                (androidx.compose.ui.platform.LocalContext.current.applicationContext as RhymesApplication).updates, ::back, scan = route == "STATIC_DATA:scan",
            )
            Page.SGWCMAID -> WithImportProfile(ImportTarget.SGWCMAID, R.string.text_import_through_sgwcmaid) { player, eligible ->
                SgwcmaidPage(app.sgwcmaid, player, best, eligible, activateSwitcherProfile,
                    save, ::back, { open(Page.STATIC_DATA) }, cabinetCode, { cabinetCode = it })
            }
            Page.SDGA -> WithImportProfile(ImportTarget.SDGA, R.string.text_import_through_sdga) { player, eligible ->
                SdgaPage(app.sdga, player, best, eligible, activateSwitcherProfile,
                    save, ::back, { open(Page.STATIC_DATA) })
            }
            Page.OTOGAME -> WithImportProfile(ImportTarget.OTOGAME, R.string.text_import_from_otogame) { player, eligible ->
                OtogamePage(app.otogame, player, best, eligible, activateSwitcherProfile, save, ::back, { open(Page.STATIC_DATA) })
            }
            Page.ARCHIVE -> WithImportProfile(ImportTarget.ARCHIVE, R.string.text_import_save) { player, eligible ->
                ArchiveImportPage(player, best, catalog, eligible, activateSwitcherProfile, save, ::back,
                    { open(Page.PROFILES) }, { open(Page.STATIC_DATA) })
            }
            Page.ASTRO_DX -> WithImportProfile(ImportTarget.ASTRO, R.string.text_import_from_astrodx) { player, eligible ->
                AstroDxImportPage(player, best, eligible, activateSwitcherProfile, save, ::back,
                    { open(Page.PROFILES) }, { open(Page.STATIC_DATA) })
            }
            Page.NET_IMPORT -> WithImportProfile(ImportTarget.WAHLAP, R.string.text_import_from_net) { player, eligible ->
                WahlapImportPage(app.wahlapClient, player, best, eligible, activateSwitcherProfile, save, ::back,
                    { open(Page.PROFILES) }, { open(Page.STATIC_DATA) })
            }
            Page.FISH_IMPORT, Page.LXNS_IMPORT -> {
                val source = if (page == Page.FISH_IMPORT) ScoreSource.FISH else ScoreSource.LXNS
                ScoreImportPage(app.imports.getValue(source), profile, best, library.profiles,
                    activateSwitcherProfile, save, ::back,
                    { open(Page.PROFILES) }, { open(Page.STATIC_DATA) })
            }
            Page.ABOUT -> AboutPage(
                nightlyUpdates, active = nav.current == route && !nav.isTransitioning && !updateSheetState.isVisible,
                check = { checkRequested = true }, back = ::back, tour = { open(Page.TOUR) },
            ) {
                open(Page.LICENSES)
            }
            Page.LICENSES -> LicensePage(::back) { document ->
                if (nav.current == route) nav.push("${Page.LICENSE_TEXT.name}:${document.name}")
            }
            Page.LICENSE_TEXT -> LicenseTextPage(LicenseDocument.valueOf(route.substringAfter(':')), ::back)
            Page.WIDGET -> WidgetPage(library, widgets, ::back)
            Page.THEME -> AppearancePage(::back, theme, onThemeChange)
            Page.ACCOUNT -> CloudAccountPage(cloud, library, ::back, { open(Page.STATIC_DATA) })
            Page.COLLECTIONS, Page.FOLDER -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else CollectionsPage(profile, library, catalog, history, favorites, { open(Page.STATIC_DATA) },
                    route.substringAfter(':', "").ifEmpty { null },
                    collectionToast, if (nav.current == route && page == Page.COLLECTIONS) collectionLink else null,
                    consumeLink, save, ::back,
                    openFolder = { id -> if (nav.current == route) nav.push("FOLDER:$id") },
                    openSong = { id, from, chart -> open(Page.SONG, from, "catalog:$id", chart) })
                // Keep a single host inside the navigator's window glass scope during transitions.
                if (nav.current == route) MochiToastHost(collectionToast)
            }
            Page.PREVIEW -> {
                val args = remember(route) { route.split(':', limit = 3) }
                val song = remember(tracks, route) { tracks.find { it.id == args[2] } }
                val chart = song?.charts?.getOrNull(args[1].toInt())
                if (profile != null && song != null && chart != null) {
                    ChartPreviewPage(profile, best?.rating ?: 0.0, song, chart, app.updates.previews, ::back)
                } else LaunchedEffect(route) { back() }
            }
            Page.SONG -> {
                val args = remember(route) { route.split(':', limit = 3) }
                val preferredChart = args.getOrNull(1)?.takeIf { it.isNotEmpty() }
                val payload = args.getOrNull(2).orEmpty()
                val jacketSource = remember(payload) {
                    if (payload.startsWith("@")) Uri.decode(payload.substringBefore(':').drop(1)) else payload
                }
                val songSource = if (payload.startsWith("@")) payload.substringAfter(':') else payload
                val row = remember(songSource, catalog, profile, history) {
                    if (profile == null) null
                    else if (songSource.startsWith("manual:")) {
                        val chart = songSource.removePrefix("manual:")
                        history.firstOrNull { it.chart.toString() == chart }?.asRow()
                    } else if (catalog != null && songSource.startsWith("catalog:")) {
                        val id = songSource.removePrefix("catalog:")
                        tracks.firstOrNull { it.id == id }?.asRow(profile, catalog)
                    } else null
                }
                if (profile != null && row != null) {
                    SongDetailPage(row, profile, history, library, favorites, save, ::back, preferredChart,
                        jacketSource = nav.sharedArtworkSource(route, jacketSource),
                        preview = { song, chart ->
                            if (nav.current == route) nav.push("PREVIEW:${song.charts.indexOf(chart)}:${song.id}")
                        },
                        openAliases = {
                            if (nav.backStack.dropLast(1).lastOrNull() == Page.ALIASES.name) back()
                            else open(Page.ALIASES)
                        }, login = { open(Page.ACCOUNT) })
                } else {
                    RhymesLazyPage(appString(R.string.text_song_details), navigationIcon = { MochiBackButton(onClick = ::back) }) {
                        item { Text(appString(R.string.text_cannot_load_song_check_the_library)) }
                    }
                }
            }
            Page.COLLECTIBLES, Page.COLLECTIBLE, Page.UNLISTED -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else {
                    fun showItem(item: Collectible, from: String?) {
                        if (nav.current == route) {
                            keyboard?.hide()
                            if (nav.backStack.dropLast(1).lastOrNull()?.startsWith("COLLECTIBLE:${item.key}:") == true) {
                                nav.pop()
                                return
                            }
                            val artwork = from?.takeIf { it.startsWith("collectible:") && item.imageUrl != null }
                            nav.push("COLLECTIBLE:${item.key}:${Uri.encode(artwork.orEmpty())}", from = from)
                        }
                    }
                    val chuni = chuniItems.takeIf { profile.game == Game.CHUNITHM }
                    val items = chuni?.items ?: catalog?.collectibles.orEmpty()
                    if (page == Page.COLLECTIBLES) {
                        CollectiblesPage(items, chuni, ::back, { open(Page.STATIC_DATA) }, ::showItem)
                    } else if (page == Page.UNLISTED) {
                        val args = remember(route) { route.split(':', limit = 3) }
                        val ref = remember(route) { CollectibleSong(args[1].toIntOrNull(), Uri.decode(args[2])) }
                        UnlistedSongPage(ref, items, ::back, ::showItem)
                    } else {
                        val args = remember(route) { route.split(':', limit = 3) }
                        val item = remember(route, items) { items.find { it.key == args[1] } }
                        val source = remember(route) { args.getOrNull(2)?.let { Uri.decode(it) }?.ifEmpty { null } }
                        if (item == null) LaunchedEffect(route) { back() }
                        else CollectibleDetailPage(item, items, catalog, profile, history, save, ::back, ::showItem,
                            artworkSource = nav.sharedArtworkSource(route, source),
                            showSong = { source, from, chart -> open(Page.SONG, from, source, chart) },
                            unlisted = { ref ->
                                if (nav.current == route) nav.push("UNLISTED:${ref.id ?: ""}:${Uri.encode(ref.title)}")
                            })
                    }
                }
            }
            Page.DAN -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else DanPage(profile.game, catalog, ::back, { open(Page.STATIC_DATA) }) { version, id ->
                    if (nav.current == route) nav.push("DAN_DETAIL:${Uri.encode(version)}:${Uri.encode(id)}")
                }
            }
            Page.DAN_DETAIL -> {
                val args = remember(route) { route.split(':', limit = 3) }
                val version = Uri.decode(args[1])
                val id = Uri.decode(args[2])
                val category = catalog?.dan?.versions?.find { it.name == version }
                    ?.classes?.find { it.id == id }
                if (profile == null || category == null) LaunchedEffect(route) { back() }
                else DanDetailPage(profile, catalog, version, category, history, ::back) { source, from, chart ->
                    open(Page.SONG, from, source, chart)
                }
            }
            Page.OVERPOWER, Page.OP_LEVEL -> {
                if (profile?.game != Game.CHUNITHM) LaunchedEffect(route) { back() }
                else key(profile.id) {
                    val level = if (page == Page.OP_LEVEL) Uri.decode(route.substringAfterLast(':')) else null
                    OverPowerPage(opReport, catalog, level, route.startsWith("OP_LEVEL:true:"), ::back,
                        openLevel = { name, hot, from ->
                            if (nav.current == route) nav.push("OP_LEVEL:$hot:${Uri.encode(name)}", from = from)
                        },
                        openSong = { id, from -> open(Page.SONG, from, "catalog:$id") })
                }
            }
            Page.SCORES -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else key(profile.id) {
                    ScoreQueryPage(profile, catalog, history, favorites, ::back, { open(Page.STATIC_DATA) }) { source, from, chart ->
                        open(Page.SONG, from, source, chart)
                    }
                }
            }
            Page.RECOMMEND -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else key(profile.id) {
                    RecommendationPage(profile, catalog, history, ::back, { open(Page.STATIC_DATA) }) { source, from, chart ->
                        open(Page.SONG, from, source, chart)
                    }
                }
            }
            Page.PLATE -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else key(profile.id) {
                    val trophies = if (profile.game == Game.CHUNITHM) chuniItems.items else emptyList()
                    PlatePage(profile, catalog, history, trophies, ::back, { open(Page.STATIC_DATA) }) { source, from, chart ->
                        open(Page.SONG, from, source, chart)
                    }
                }
            }
            Page.CONSTANTS -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else key(profile.id) {
                    ConstantTablePage(profile, catalog, history, favorites, ::back, { open(Page.STATIC_DATA) }) { source, from, chart ->
                        open(Page.SONG, from, source, chart)
                    }
                }
            }
            Page.RANDOM -> {
                if (profile == null) LaunchedEffect(route) { back() }
                else RandomSongPage(profile, randomSession, history, favorites, ::back) { source, from ->
                    open(Page.SONG, from, source)
                }
            }
            Page.ALIASES -> CommunityAliasPage(
                profile, cloud.api, app.communityAliases, ::back,
                login = { open(Page.ACCOUNT) },
                showSong = { source, from -> open(Page.SONG, from, source) },
            )
            Page.BEST -> {
                if (profile == null) {
                    LaunchedEffect(route) { back() }
                } else key(profile.id) {
                    BestTablePage(profile, best, history, ::back,
                        showSong = { source, from, chart -> open(Page.SONG, from, source, chart) })
                }
            }
        }
        }
        // Share the active route's window backdrop without restarting the startup check.
        if (nav.current == route) updateSheet()
    }
    }
}
