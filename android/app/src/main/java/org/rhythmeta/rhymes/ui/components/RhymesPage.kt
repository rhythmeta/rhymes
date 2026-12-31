package org.rhythmeta.rhymes.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.effect.scroll.mochiScrollIndicator
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiDefaults

@Composable
private fun pageScrollInsets() = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + MochiTitleBarDefaults.Height,
    bottom = MochiTabScaffoldDefaults.contentBottomPadding(),
)

@Composable
internal fun RhymesLazyPage(
    title: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    searchBar: (@Composable () -> Unit)? = null,
    onRefresh: (suspend () -> Unit)? = null,
    contentSpacing: Dp = MochiListDefaults.SectionSpacing,
    content: LazyListScope.() -> Unit,
) {
    MochiLazyLargeTitleScaffold(
        title = title,
        modifier = modifier.mochiScrollIndicator(listState, insets = pageScrollInsets()),
        listState = listState,
        navigationIcon = navigationIcon,
        actions = actions,
        searchBar = searchBar,
        onRefresh = onRefresh,
        contentSpacing = contentSpacing,
        content = content,
    )
}

@Composable
internal fun RhymesCompactLazyPage(
    title: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    searchBar: (@Composable () -> Unit)? = null,
    background: Color = MochiDefaults.groupedBackground(),
    contentSpacing: Dp = MochiListDefaults.SectionSpacing,
    content: LazyListScope.() -> Unit,
) {
    MochiLazyCompactTitleScaffold(
        title = title,
        modifier = modifier.mochiScrollIndicator(listState, insets = pageScrollInsets()),
        listState = listState,
        navigationIcon = navigationIcon,
        actions = actions,
        searchBar = searchBar,
        background = background,
        contentSpacing = contentSpacing,
        content = content,
    )
}
