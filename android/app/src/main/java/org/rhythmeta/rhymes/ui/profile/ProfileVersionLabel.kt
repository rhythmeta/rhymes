package org.rhythmeta.rhymes.ui.profile

import java.time.LocalDate
import org.rhythmeta.rhymes.*

internal fun Game.automaticVersionLabel(server: Server, index: VersionIndex): String {
    return index.badge(this, automaticVersion(server, index))
}

/** The raw catalog version (not the badge label) maimaid uses for rating categories. */
internal fun Game.automaticVersion(server: Server, index: VersionIndex): String {
    val today = LocalDate.now()
    return index.automatic(
        this, server,
        chinaCutoff = today.minusDays(454).toString(),
        intlCutoff = today.minusMonths(4).toString(),
    )
}

internal fun Profile.automaticVersion(index: VersionIndex): String = game.automaticVersion(server, index)

internal fun Profile.versionLabel(index: VersionIndex): String = gameVersion?.takeIf { it.isNotBlank() }?.let { index.badge(game, it) }
        ?: game.automaticVersionLabel(server, index)
