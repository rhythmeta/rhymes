package org.rhythmeta.rhymes.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.effect.content.MochiMorphIcon
import ui.feice.mochi.icons.rememberMochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun ThreeActionGroup(content: @Composable RowScope.(Dp) -> Unit) {
    val titleWidth = with(LocalDensity.current) { MochiTheme.textStyles.navTitle.fontSize.toDp() * 4 + 6.dp }
    BoxWithConstraints {
        // Mochi reserves the wider side on both sides of the centered title.
        val itemWidth = ((maxWidth - titleWidth) / 2 - 16.dp - 4.dp).div(3).coerceIn(32.dp, 44.dp)
        MochiBarGroup { content(itemWidth) }
    }
}

@Composable
internal fun MorphSymbol(
    name: String, tint: Color = MochiTheme.colorScheme.primary, size: Int = 22, label: String? = null,
) {
    val icon = rememberMochiLucideIcon(name) ?: return
    MorphSymbol(icon, tint, size, label)
}

@Composable
internal fun MorphSymbol(icon: ImageVector, tint: Color, size: Int, label: String?) {
    val modifier = if (label == null) Modifier else Modifier.semantics { contentDescription = label }
    MochiMorphIcon(icon, modifier, tint = tint, size = size.dp)
}
