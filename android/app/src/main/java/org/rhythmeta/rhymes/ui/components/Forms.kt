package org.rhythmeta.rhymes.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.util.Locale
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import ui.feice.mochi.basic.*

internal val games = Game.entries.map { if (it == Game.MAIMAI) "maimai DX" else it.name }
internal val Server.displayName: String
    get() = when (this) {
        Server.JP -> appString(R.string.text_japan)
        Server.INTL -> appString(R.string.text_international)
        Server.CN -> appString(R.string.text_china)
    }

internal fun Game.format(value: Double) =
    when (this) {
        Game.MAIMAI -> value.toInt().toString()
        Game.CHUNITHM -> "%.2f".format(Locale.ROOT, value)
        Game.ONGEKI -> "%.3f".format(Locale.ROOT, value)
    }

@Composable
internal fun Action(title: String, enabled: Boolean = true, click: () -> Unit) {
    MochiButton(onClick = click, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text(title) }
}
