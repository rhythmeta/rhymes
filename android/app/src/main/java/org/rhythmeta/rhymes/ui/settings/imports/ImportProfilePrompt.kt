package org.rhythmeta.rhymes.ui.settings.imports

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun ImportProfilePrompt(
    title: String, target: ImportTarget, player: Profile?, best: Best?, eligible: List<Profile>,
    activate: suspend (String) -> Boolean, back: () -> Unit, create: () -> Unit,
) {
    val required = listOfNotNull(target.game?.let { games[it.ordinal] }, target.server?.displayName).joinToString(" ")
    val canSwitch = player != null && eligible.isNotEmpty()
    MochiLargeTitleScaffold(title, navigationIcon = { MochiBackButton(onClick = back) }, contentSpacing = 12.dp) {
        if (player != null) {
            MochiListSectionHeader(appString(R.string.text_target_profile))
            HomeProfileCard(player, best, eligible, activate, create)
        }
        MochiListSection {
            MochiListRow(appString(R.string.import_profile_required, required),
                subtitle = if (canSwitch) appString(R.string.import_switch_card) else null)
            if (!canSwitch) MochiListRow(appString(R.string.text_create_profile), onClick = create, chevron = true)
        }
    }
}
