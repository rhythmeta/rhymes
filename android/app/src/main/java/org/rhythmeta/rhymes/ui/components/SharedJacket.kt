package org.rhythmeta.rhymes.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.shape.MochiRoundedRectangle

internal fun Modifier.sharedJacket(source: String?, radius: Dp): Modifier =
    if (source.isNullOrEmpty()) this
    else mochiNavSharedElement("jacket:$source", shape = MochiRoundedRectangle(radius))

// Release the overlay at rest or when scrolling. Only fly back from the top.
@Composable
internal fun activeArtworkSource(source: String?, list: LazyListState, settled: State<Boolean>): String? {
    val sharing = remember(list, settled) {
        derivedStateOf {
            !settled.value && !list.isScrollInProgress &&
                list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
        }
    }
    return source.takeIf { sharing.value }
}
