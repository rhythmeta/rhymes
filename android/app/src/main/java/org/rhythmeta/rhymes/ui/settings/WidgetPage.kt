package org.rhythmeta.rhymes.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.font.LocalAppFontRepository
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.profile.ProfileListRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

@Composable
internal fun WidgetPage(library: Library, widgets: RatingWidgets, back: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val profile = widgets.player(library)
    val best = profile?.let { LocalProfileBests.current[it] }
    val config = LocalConfiguration.current
    val preview by produceState<WidgetImage?>(null, profile, best, config.uiMode, config.locales[0],
        LocalAppFontRepository.current.cacheRevision) {
        value = withContext(Dispatchers.IO) { context.widgetImage(profile, best) }
    }
    val groups = remember(library.profiles) { library.profiles.groupBy { it.game } }
    MochiLazyLargeTitleScaffold(appString(R.string.text_widgets), navigationIcon = { MochiBackButton(onClick = back) }) {
        item {
            Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(148.dp).shadow(5.dp, RoundedCornerShape(20.dp))
                    .background(Color(context.getColor(R.color.widget_surface)))) {
                    preview?.let { Image(it.bitmap.asImageBitmap(), it.description, Modifier.fillMaxSize()) }
                }
            }
        }
        item {
            MochiListSection(header = appString(R.string.text_display_profile), footer = appString(R.string.text_all_home_screen_widgets_share_this_setting)) {
                MochiListRow(appString(R.string.text_follow_current_profile), subtitle = library.active?.name,
                    leading = { Symbol("refresh-cw") },
                    selected = widgets.fixedId == null, checked = widgets.fixedId == null,
                    onClick = { widgets.select(null) })
            }
        }
        for (game in Game.entries) {
            val profiles = groups[game] ?: continue
            mochiListSection(key = game.name, header = games[game.ordinal]) {
                rows(profiles.size, key = { profiles[it].id }) { index ->
                    val player = profiles[index]
                    ProfileListRow(player, active = widgets.fixedId == player.id) {
                        widgets.select(player.id)
                    }
                }
            }
        }
    }
}
