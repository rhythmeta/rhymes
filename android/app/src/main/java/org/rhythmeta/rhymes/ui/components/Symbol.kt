package org.rhythmeta.rhymes.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun Symbol(name: String, tint: Color = MochiTheme.colorScheme.primary, size: Int = 22, label: String? = null) {
    MochiLucideIcon(name, tint = tint, size = size.dp, contentDescription = label)
}
