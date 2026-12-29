package org.rhythmeta.rhymes.ui.settings

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun Setting(
    icon: String, title: String, detail: String? = null, value: String? = null,
    toggle: Boolean? = null, action: (() -> Unit)? = null,
) {
    MochiListRow(title = title, subtitle = detail, value = value,
        onClick = action, chevron = action != null && toggle == null,
        leading = { Symbol(icon) },
        trailing = if (toggle == null) null else ({
            MochiSwitch(toggle, onCheckedChange = null)
        }))
}

@Composable
internal fun SettingsPage(profile: Profile?, profiles: () -> Unit, staticData: () -> Unit, account: () -> Unit, theme: () -> Unit, widget: () -> Unit, about: () -> Unit, importScores: (ScoreSource) -> Unit, archive: () -> Unit, astroDx: () -> Unit, otogame: () -> Unit, importNet: () -> Unit, sgwcmaid: () -> Unit, sdga: () -> Unit) {
    val mai = profile?.game != Game.CHUNITHM
    val prefs = LocalContext.current.getSharedPreferences("appearance", 0)
    var boxes by remember { mutableStateOf(prefs.getBoolean("boxes", false)) }
    MochiLargeTitleScaffold(appString(R.string.text_settings)) {
        MochiListSection(header = if (mai) appString(R.string.text_user_management) else appString(R.string.text_users)) {
            Setting("users", if (mai) appString(R.string.text_profiles_detail) else appString(R.string.text_user_profiles),
                if (mai) appString(R.string.text_manage_multiple_user_profiles_for_different_servers) else appString(R.string.text_manage_local_profiles_avatars_and_regions), action = profiles)
        }
        MochiListSection(header = appString(R.string.text_data_sync)) {
            Setting("download", appString(R.string.text_game_data), appString(R.string.text_update_songs_covers_and_scan_resources), action = staticData)
            Setting("cloud", appString(R.string.text_cloud_account), appString(R.string.text_sign_in_to_rhythmeta_and_manage_backups), action = account)
        }
        MochiListSection(header = appString(R.string.text_score_sync)) {
            val summary = if (mai) appString(R.string.text_import_scores_for_any_server_profile) else appString(R.string.text_import_scores)
            Setting("fish", appString(R.string.text_diving_fish), summary) { importScores(ScoreSource.FISH) }
            Setting("snowflake", appString(R.string.text_lxns), summary) { importScores(ScoreSource.LXNS) }
            if (mai) {
                when (profile?.server) {
                    Server.CN -> Setting("qr-code", appString(R.string.text_import_through_sgwcmaid), appString(R.string.text_import_scores_into_the_china_server_profile), action = sgwcmaid)
                    Server.INTL -> Setting("globe", appString(R.string.text_import_through_sdga), appString(R.string.text_import_scores_into_the_international_server_profile), action = sdga)
                    else -> Unit
                }
                Setting("download", appString(R.string.text_import_from_astrodx), appString(R.string.text_import_astrodx_scores_with_shizuku), action = astroDx)
                if (profile?.server == Server.JP) Setting("history", appString(R.string.text_import_from_otogame), appString(R.string.text_sync_recent_plays_from_japan), action = otogame)
            } else {
                if (profile.server == Server.JP) Setting("history", appString(R.string.text_import_from_otogame), appString(R.string.text_sync_recent_plays_from_japan), action = otogame)
                if (profile.server == Server.CN) Setting("shield-check", appString(R.string.text_import_from_net), appString(R.string.text_sync_best_scores_from_china_via_wechat), action = importNet)
                Setting("file-input", appString(R.string.text_import_save), appString(R.string.text_import_play_history_and_high_scores), action = archive)
            }
        }
        MochiListSection(header = if (mai) appString(R.string.text_appearance) else appString(R.string.text_theme)) {
            Setting("palette", appString(R.string.text_theme), appString(R.string.text_colors_liquid_glass_top_bar_and_display), action = theme)
            Setting("layout-grid", appString(R.string.text_widgets), appString(R.string.text_preview_the_home_screen_widget_and_choose), action = widget)
            Setting("scan", if (mai) appString(R.string.text_scanner_bounding_boxes) else appString(R.string.text_show_bounding_boxes), appString(R.string.text_show_detected_text_regions_in_scanner_results),
                toggle = boxes) {
                boxes = !boxes
                prefs.edit().putBoolean("boxes", boxes).apply()
            }
        }
        MochiListSection(header = appString(R.string.text_about)) {
            Setting("info", appString(R.string.text_about), appString(R.string.text_version_updates_logs_and_developer_info), action = about)
        }
    }
}
