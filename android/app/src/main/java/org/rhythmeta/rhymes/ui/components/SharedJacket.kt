package org.rhythmeta.rhymes.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.shape.MochiRoundedRectangle

// Clip outside the recorded layer. Mochi interpolates its own mask during the flight.
internal fun Modifier.jacketThumbnail(source: String, radius: Dp): Modifier =
    clip(MochiRoundedRectangle(radius)).sharedJacket(source, radius)

internal fun Modifier.sharedJacket(source: String?, radius: Dp): Modifier =
    if (source.isNullOrEmpty()) this
    else mochiNavSharedElement("jacket:$source", shape = MochiRoundedRectangle(radius))

// Mochi draws shared artwork above the entire stack. Once another page interrupts
// a return, going back to the same parent must not revive the old overlay.
@Composable
internal fun MochiNavigator.sharedArtworkSource(route: String, source: String?): String? {
    var returnTarget by remember(route) { mutableStateOf<String?>(null) }
    if (current == route) {
        val stack = backStack
        val parent = stack.getOrNull(stack.lastIndex - 1)
        SideEffect { returnTarget = parent }
        return source
    }
    if (current == returnTarget) return source
    SideEffect { returnTarget = null }
    return null
}

// Keep the detail layer recorded at the top so the first back frame has both images.
// Callers that release at rest can supply their settled state.
@Composable
internal fun activeArtworkSource(source: String?, list: LazyListState, settled: State<Boolean>? = null): String? {
    val sharing = remember(list, settled) {
        derivedStateOf {
            settled?.value != true && !list.isScrollInProgress &&
                list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
        }
    }
    return source.takeIf { sharing.value }
}
