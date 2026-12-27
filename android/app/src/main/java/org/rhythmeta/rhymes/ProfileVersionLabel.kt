package org.rhythmeta.rhymes

import java.time.LocalDate

internal fun Game.automaticVersionLabel(server: Server, index: VersionIndex): String {
    val today = LocalDate.now()
    val raw = index.automatic(
        this, server,
        chinaCutoff = today.minusDays(454).toString(),
        intlCutoff = today.minusMonths(4).toString(),
    )
    return index.badge(this, raw)
}

internal fun Profile.versionLabel(index: VersionIndex): String = gameVersion?.takeIf { it.isNotBlank() }?.let { index.badge(game, it) }
        ?: game.automaticVersionLabel(server, index)
