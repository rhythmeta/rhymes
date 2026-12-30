package org.rhythmeta.rhymes.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import ui.feice.mochi.basic.MochiSheetState

internal val LocalPageActive = compositionLocalOf<() -> Boolean> { { true } }

// Two taps can finish before recomposition. Read the live route and overlay
// state in the click handler, including while the previous page is still drawn.
@Composable
internal fun pageActionGuard(
    sheet: MochiSheetState? = null,
    blocked: () -> Boolean = { false },
): () -> Boolean {
    val active = LocalPageActive.current
    return { active() && sheet?.isVisible != true && !blocked() }
}
