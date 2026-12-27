package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val categories = collectibleKinds.zip(listOf("称号", "头像", "姓名框", "背景", "旅行伙伴", "搭档"))
private val tiers = listOf(null to "全部", "Normal" to "普通", "Bronze" to "铜", "Silver" to "银", "Gold" to "金", "Rainbow" to "彩虹")
internal val Collectible.displayName get() = if (kind == "title" || name.isNotBlank()) name else "未命名"

@Composable
internal fun CollectiblesPage(
    records: List<Collectible>, back: () -> Unit, staticData: () -> Unit, show: (Collectible, String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { context.getSharedPreferences("maimai_collectibles", Context.MODE_PRIVATE) }
    var query by remember {
        mutableStateOf(CollectibleQuery(
            kind = store.getString("kind", null)?.takeIf { it in collectibleKinds } ?: "title",
            text = store.getString("query", null).orEmpty(),
            rarity = store.getString("rarity", null)?.takeIf { value -> tiers.any { it.first == value } },
            byName = store.getBoolean("byName", false), ascending = store.getBoolean("ascending", false),
        ))
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun update(next: CollectibleQuery) {
        if (query == next) return
        query = next
        store.edit().putString("kind", next.kind).putString("query", next.text)
            .putString("rarity", next.rarity).putBoolean("byName", next.byName)
            .putBoolean("ascending", next.ascending).apply()
        scope.launch { list.scrollToItem(0) }
    }
    val requested = query
    val matches by produceState<List<Collectible>?>(null, records, requested) {
        value = withContext(Dispatchers.Default) { requested.filter(records) }
    }
    var sorting by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val options = remember(query.kind) { categories.map { MochiItem(it.second, checked = it.first == query.kind) }.toPersistentList() }
    val colors = MochiTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = query.kind in listOf("title", "plate", "frame")
        val columns = ((maxWidth - 22.dp) / (if (wide) 320.dp else 110.dp)).toInt().coerceAtLeast(1)
        MochiLazyLargeTitleScaffold("收藏品查询", listState = list, contentSpacing = 10.dp,
            navigationIcon = { MochiBackButton(onClick = back) },
            actions = {
                MochiBarIconDropdown(sorting, { sorting = it }, persistentListOf(
                    MochiItem("ID", checked = !query.byName), MochiItem("名称", checked = query.byName),
                    MochiItem(if (query.ascending) "↑ 升序" else "↓ 降序", divider = true),
                ), onItemClick = {
                    sorting = false
                    update(if (it == 2) query.copy(ascending = !query.ascending) else query.copy(byName = it == 1))
                }) { Symbol(if (query.ascending) "arrow-up-narrow-wide" else "arrow-down-wide-narrow", label = "排序") }
                MochiBarIconDropdown(choosing, { choosing = it }, options, onItemClick = {
                    choosing = false
                    val kind = categories[it].first
                    update(query.copy(kind = kind, rarity = query.rarity.takeIf { kind == "title" }))
                }) { Symbol("layers", label = "收藏品分类") }
            }, searchBar = {
                MochiSearchBar(query.text, { update(query.copy(text = it)) },
                    placeholder = "搜索名称、说明、获取条件或 ID", cancelText = "取消")
            },
        ) {
            if (records.isEmpty()) {
                item { MochiEmptyState("请先下载或更新 maimai 曲库", Modifier.fillMaxWidth().padding(top = 36.dp),
                    action = { MochiButton(onClick = staticData) { Text("静态数据") } }) }
                return@MochiLazyLargeTitleScaffold
            }
            if (query.kind == "title") item("tiers") {
                MochiChipGroup(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    tiers.forEach { (tier, label) ->
                        MochiChip(label, selected = query.rarity == tier, onClick = { update(query.copy(rarity = tier)) })
                    }
                }
            }
            val results = matches ?: return@MochiLazyLargeTitleScaffold
            item("summary") {
                val category = categories.first { it.first == query.kind }.second
                Text("$category · 共 ${results.size} 件", color = colors.onSurfaceVariant, style = MochiTheme.textStyles.footnote)
            }
            if (results.isEmpty()) item { MochiEmptyState("没有匹配的收藏品") }
            items((results.size + columns - 1) / columns, contentType = { "collectibleRow" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(columns) { column ->
                        val item = results.getOrNull(row * columns + column)
                        if (item == null) Spacer(Modifier.weight(1f))
                        else key(item.key) { CollectibleCard(item, "grid", Modifier.weight(1f), show) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectibleCard(
    item: Collectible, origin: String, modifier: Modifier, show: (Collectible, String) -> Unit,
) {
    val from = "collectible:$origin:${item.key}"
    val surface = MochiDefaults.groupedContainer()
    MochiSurface(modifier.mochiNavSource(from, 16.dp, surface), shape = RoundedCornerShape(16.dp),
        color = surface, onClick = { show(item, from) }) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (item.kind == "title") TitleRibbon(item.displayName, item.rare)
            else {
                CollectibleArtwork(item)
                Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MochiTheme.textStyles.subhead)
            }
            Text("ID ${item.id}", style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CollectibleArtwork(item: Collectible, large: Boolean = false) {
    val ratio = when (item.kind) {
        "plate" -> 720f / 116f
        "frame" -> 1080f / 452f
        else -> 1f
    }
    val size = if (large && ratio == 1f) Modifier.size(210.dp) else Modifier.fillMaxWidth().aspectRatio(ratio)
    val url = item.imageUrl
    Box(size, contentAlignment = Alignment.Center) {
        var missing by remember(url) { mutableStateOf(url == null) }
        if (url != null) AsyncImage(url, item.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onError = { missing = true }, onSuccess = { missing = false })
        if (missing) Text("暂无图片", style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
    }
}
