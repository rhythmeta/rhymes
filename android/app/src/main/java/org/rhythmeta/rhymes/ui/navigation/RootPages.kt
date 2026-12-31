package org.rhythmeta.rhymes.ui.navigation

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.SongsPage
import org.rhythmeta.rhymes.ui.home.HomePage
import org.rhythmeta.rhymes.ui.scanner.ScannerPage
import org.rhythmeta.rhymes.ui.settings.SettingsPage
import ui.feice.mochi.basic.*
import ui.feice.mochi.icons.*
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.MochiTabScaffoldState

private fun tab(label: String, name: String) = MochiTabItem(
    label,
    selectedIcon = { MochiIonicon(name, style = MochiIconStyle.Filled, size = 22.dp, tint = it) },
) { MochiIonicon(name, style = MochiIconStyle.Outline, size = 22.dp, tint = it) }

private val destinations get() = persistentListOf(
    tab(appString(R.string.text_home), "home"), tab(appString(R.string.text_scan), "scan"), tab(appString(R.string.text_songs_detail), "musical-notes"), tab(appString(R.string.text_settings), "settings")
)

@Composable
internal fun RootPages(
    tabs: MochiTabScaffoldState,
    profile: Profile?,
    best: Best?,
    history: List<Play>,
    onTabSelected: () -> Unit,
    allProfiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean,
    saveProfile: suspend (Profile) -> Unit,
    profiles: (String?) -> Unit,
    openBest: () -> Unit,
    openAliases: () -> Unit,
    openCollections: () -> Unit, openRandom: () -> Unit,
    openPlate: () -> Unit, openConstants: () -> Unit,
    opReport: OverPowerReport?, openOverPower: () -> Unit,
    openDan: () -> Unit, openCollectibles: () -> Unit,
    openScores: () -> Unit,
    openRecommendations: () -> Unit,
    staticData: () -> Unit,
    showSong: (String) -> Unit,
    account: () -> Unit,
    theme: () -> Unit, widget: () -> Unit,
    about: () -> Unit,
    importScores: (ScoreSource) -> Unit,
    archive: () -> Unit, astroDx: () -> Unit,
    otogame: () -> Unit,
    importNet: () -> Unit,
    sgwcmaid: (String) -> Unit,
    sdga: () -> Unit,
    favorites: Set<String>,
    scanData: () -> Unit, record: suspend (Play) -> Unit,
    active: Boolean,
    restoreIme: Boolean = false,
    onRestoreImeHandled: () -> Unit = {},
) {
    var notice by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun pending(title: String) { notice = title to appString(R.string.text_this_feature_is_not_yet_available_in) }
    val pageActive = LocalPageActive.current
    MochiTabScaffold(
        items = destinations, state = tabs, collapseOnScroll = false,
        onSelect = { onTabSelected() },
        behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
    ) { index ->
        CompositionLocalProvider(LocalPageActive provides { pageActive() && tabs.selectedIndex == index }) {
        when (index) {
            0 -> HomePage(profile, best, allProfiles, activateProfile, saveProfile,
                { profiles(Page.PROFILES.name) }, openBest, openAliases, openCollections, openRandom, openPlate, openConstants, openScores, openRecommendations, opReport, openOverPower, openDan, openCollectibles, ::pending)
            1 -> key(profile?.id) {
                if (profile?.game == Game.ONGEKI) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center,
                    ) { MochiEmptyState(appString(R.string.text_this_feature_is_not_yet_available_in)) }
                } else ScannerPage(active && tabs.selectedIndex == 1, profile, history, showSong, sgwcmaid,
                    scanData, staticData, { profiles(null) }, record)
            }
            2 -> key(profile?.id) {
                SongsPage(profile, history, staticData, showSong, favorites,
                    profiles = { profiles(null) },
                    restoreIme = restoreIme, onRestoreImeHandled = onRestoreImeHandled)
            }
            3 -> SettingsPage(profile, { profiles(null) }, staticData, account, theme, widget, about, importScores, archive, astroDx, otogame, importNet, { sgwcmaid("") }, sdga)
        }
        }
    }
    MochiDialog(visible = notice != null, onDismissRequest = { notice = null },
        title = notice?.first.orEmpty(), message = notice?.second,
        actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { notice = null }))
}
