package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private data class Tool(val id: String, val icon: String, val title: String, val subtitle: String)

private fun tools(mai: Boolean) = buildList {
    add(Tool("scores", "search", "成绩查询", "浏览全部成绩与分布"))
    add(Tool("random", "dices", "随机歌曲", "老虎机式随机抽曲"))
    add(Tool("recommend", "trending-up", "吃分推荐", if (mai) "定数拟合分析" else "查看推分目标与预计增益"))
    add(Tool("constants", "grid-2x2", "定数表",
        if (mai) "生成并分享定数表图片" else "按定数查看全部谱面"))
    if (!mai) add(Tool("overpower", "zap", "OVER POWER", "查看全曲与新曲进度"))
    add(Tool("plate", "list-checks", "牌子进度", if (mai) "查看各版本牌子获取进度" else "查看各版本牌子达成情况"))
    if (mai) add(Tool("dan", "medal", "段位认定", "查看各版本段位考核曲目"))
    add(Tool("aliases", "users", "社区别名", "浏览公示中的别名并支持/反对"))
    add(Tool("collections", "folder-heart", "收藏夹", if (mai) "按谱面整理自定义收藏" else "整理喜爱的歌曲谱面"))
    if (mai) add(Tool("collectibles", "library", "收藏品查询", "按名称或 ID 查找称号、头像、姓名框等"))
    else add(Tool("dan", "medal", "段位认定", "历代课程与曲目"))
}

private fun decodeOrder(raw: String?): List<String> =
    raw?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

private fun decodeSpans(raw: String?): Map<String, Int> =
    raw?.split(',')?.mapNotNull { entry ->
        val pieces = entry.split(':', limit = 2)
        if (pieces.size != 2) return@mapNotNull null
        val id = pieces[0].trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val span = pieces[1].trim().toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        id to span
    }?.toMap().orEmpty()

private fun encodeSpans(spans: Map<String, Int>): String =
    spans.entries.joinToString(",") { "${it.key}:${it.value}" }

@Composable
internal fun HomePage(
    profile: Profile?, best: Best?, allProfiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean,
    saveProfile: suspend (Profile) -> Unit,
    profiles: () -> Unit,
    openBest: () -> Unit, openAliases: () -> Unit, openCollections: () -> Unit, openRandom: () -> Unit, openPlate: () -> Unit, openConstants: () -> Unit,
    openScores: () -> Unit, openRecommendations: () -> Unit, openDan: () -> Unit, openCollectibles: () -> Unit, open: (String) -> Unit,
) {
    val game = profile?.game ?: Game.MAIMAI
    val mai = game == Game.MAIMAI
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val container = MochiDefaults.groupedContainer()
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val gridRowHeight = with(LocalDensity.current) {
        val bodyLine = type.body.lineHeight
        val footnoteLine = type.footnote.lineHeight
        if (bodyLine.isSp && footnoteLine.isSp) {
            maxOf(128.dp, 26.dp + 10.dp + bodyLine.toDp() + 2.dp + footnoteLine.toDp() * 2 + 32.dp)
        } else {
            128.dp
        }
    }
    val defaults = remember(mai) { tools(mai) }
    val store = remember(game) {
        context.getSharedPreferences("home_grid_${game.name.lowercase()}", Context.MODE_PRIVATE)
    }
    var order by remember(game) { mutableStateOf(decodeOrder(store.getString("order", null))) }
    var spans by remember(game) { mutableStateOf(decodeSpans(store.getString("spans", null))) }
    var editing by rememberSaveable(game) { mutableStateOf(false) }
    val orderedTools = remember(defaults, order) {
        val byId = defaults.associateBy { it.id }
        val seen = hashSetOf<String>()
        buildList {
            for (id in order) {
                val tool = byId[id] ?: continue
                if (seen.add(id)) add(tool)
            }
            for (tool in defaults) if (seen.add(tool.id)) add(tool)
        }
    }

    MochiLargeTitleScaffold(
        title = "主页",
        scrollState = scrollState,
        contentSpacing = 14.dp,
        actions = {
            MochiBarIconButton(onClick = { editing = !editing }) {
                MorphSymbol(if (editing) "check" else "pencil",
                    label = if (editing) "完成" else "整理功能卡片")
            }
        },
    ) {
        HomeProfileCard(
            profile = profile,
            best = best,
            profiles = allProfiles,
            activateProfile = activateProfile,
            onOpenProfiles = profiles,
            saveProfile = saveProfile,
        )
        val settings = LocalBestPreferences.current?.settings ?: BestSettings.defaults(game)
        MochiListSection(Modifier.mochiNavSource(Page.BEST.name, 24.dp, container)) {
            MochiListRow(title = "查看 Best ${settings.old + settings.recent} 成绩表", onClick = openBest, chevron = true,
                subtitle = if (mai) "基于 B${settings.old} + B${settings.recent} 计算的 DX Rating" else "基于 B${settings.old} + N${settings.recent} 计算的玩家 Rating",
                leading = { Symbol("trophy") })
        }
        MochiEditableGrid(
            items = orderedTools.toImmutableList(),
            key = { it.id },
            onMove = { from, to ->
                if (from != to && from in orderedTools.indices && to in orderedTools.indices) {
                    val next = orderedTools.toMutableList().apply { add(to, removeAt(from)) }
                    order = next.map { it.id }
                    store.edit().putString("order", order.joinToString(",")).apply()
                }
            },
            editing = editing,
            span = { spans[it.id] ?: 1 },
            onSpanChange = { tool, count ->
                val value = count.coerceAtLeast(1)
                if (spans[tool.id] != value) {
                    spans = spans + (tool.id to value)
                    store.edit().putString("spans", encodeSpans(spans)).apply()
                }
            },
            onItemClick = if (editing) null else { tool: Tool ->
                when (tool.id) {
                    "aliases" -> openAliases()
                    "collections" -> openCollections()
                    "random" -> openRandom()
                    "plate" -> openPlate()
                    "constants" -> openConstants()
                    "dan" -> openDan()
                    "collectibles" -> openCollectibles()
                    "scores" -> openScores()
                    "recommend" -> openRecommendations()
                    else -> open(tool.title)
                }
            },
            scrollState = scrollState,
            rowHeight = gridRowHeight,
            actionLabels = MochiGridActionLabels("向前移动", "向后移动", "加宽一列", "缩窄一列"),
        ) { tool, _ ->
            Column(
                modifier = Modifier.fillMaxSize()
                    .then(when (tool.id) {
                        "aliases" -> Modifier.mochiNavSource(Page.ALIASES.name, 24.dp, container)
                        "scores" -> Modifier.mochiNavSource(Page.SCORES.name, 24.dp, container)
                        "recommend" -> Modifier.mochiNavSource(Page.RECOMMEND.name, 24.dp, container)
                        "dan" -> Modifier.mochiNavSource(Page.DAN.name, 24.dp, container)
                        "collectibles" -> Modifier.mochiNavSource(Page.COLLECTIBLES.name, 24.dp, container)
                        "plate" -> Modifier.mochiNavSource(Page.PLATE.name, 24.dp, container)
                        "constants" -> Modifier.mochiNavSource(Page.CONSTANTS.name, 24.dp, container)
                        "collections" -> Modifier.mochiNavSource(Page.COLLECTIONS.name, 24.dp, container)
                        "random" -> Modifier.mochiNavSource(Page.RANDOM.name, 24.dp, container)
                        else -> Modifier
                    })
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Symbol(tool.icon, size = 26)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(end = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = tool.title,
                        style = type.body.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tool.subtitle,
                        style = type.footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
