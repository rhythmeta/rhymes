package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiDefaults

private data class Tool(val icon: String, val title: String, val subtitle: String, val color: Color)

private fun tools(mai: Boolean) = buildList {
    add(Tool("dices", "随机歌曲", "老虎机式随机抽曲", Color(0xFF3686E8)))
    add(Tool("trending-up", "吃分推荐", "定数拟合分析", Color(0xFF15A07E)))
    add(Tool("list-music", "成绩查询", if (mai) "浏览全部成绩" else "查询歌曲成绩", Color(0xFF8265DE)))
    add(Tool(if (mai) "share" else "grid-2x2", "定数表",
        if (mai) "生成并分享定数表图片" else "按定数查看全部谱面", Color(0xFFE77C30)))
    val dan = Tool("medal", "段位认定", if (mai) "查看各版本段位考核曲目" else "历代课程与曲目", Color(0xFFDF9041))
    if (!mai) add(Tool("zap", "OVER POWER", "查看全曲与新曲进度", Color(0xFFDD9734)))
    add(Tool("list-checks", "牌子进度", if (mai) "查看各版本牌子获取进度" else "查看各版本牌子达成情况", Color(0xFFD95C91)))
    if (mai) add(dan)
    add(Tool("users", if (mai) "社区别名" else "社区别名投票", "浏览公示中的别名并支持/反对", Color(0xFF468AC9)))
    add(Tool("folder-heart", "收藏夹", if (mai) "按谱面整理自定义收藏" else "整理喜爱的歌曲谱面", Color(0xFFDD6375)))
    if (mai) add(Tool("library", "收藏品查询", "按名称或 ID 查找称号、头像、姓名框等", Color(0xFF9782D7)))
    else add(dan)
}

@Composable
internal fun HomePage(
    profile: Profile?, best: Best?, profiles: () -> Unit,
    scores: (Boolean) -> Unit, record: () -> Unit, open: (String) -> Unit,
) {
    val mai = profile?.game != Game.CHUNITHM
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val container = MochiDefaults.groupedContainer()
    MochiLargeTitleScaffold(title = "主页", contentSpacing = 14.dp,
        actions = if (profile == null) null else ({
            MochiBarIconButton(onClick = record) { Symbol("plus", label = "录入成绩") }
        })) {
        MochiSurface(Modifier.fillMaxWidth().mochiNavSource(Page.PROFILES.name, 16.dp, container),
            color = container, onClick = profiles) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(60.dp)) {
                    PlayerAvatar(profile?.avatarFile, 56.dp)
                    if (profile != null && best != null) {
                        MochiBadge(profile.game.format(best.rating), Modifier.align(Alignment.BottomEnd),
                            colors.primary, colors.onPrimary)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(profile?.name ?: "未绑定用户", style = type.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(profile?.description ?: "创建档案", style = type.subhead,
                        color = if (profile == null) colors.onSurfaceVariant else colors.primary)
                    if (!profile?.title.isNullOrBlank()) {
                        Text(profile.title, style = type.footnote, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Symbol(if (profile == null) "chevron-right" else "arrow-up-down",
                    label = if (profile == null) null else "切换档案")
            }
        }
        MochiListSection(Modifier.mochiNavSource(Page.BEST.name, 24.dp, container)) {
            MochiListRow(title = "查看 Best 50 成绩表", onClick = { scores(false) }, chevron = true,
                subtitle = if (mai) "基于 B35 + B15 计算的 DX Rating" else "基于 B30 + N20 计算的玩家 Rating",
                leadingStyle = MochiListLeadingStyle.Tile,
                leading = { MochiListIconTile(Color(0xFFEA9425)) { Symbol("trophy", Color.White, 19) } })
        }
        tools(mai).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                pair.forEach { tool ->
                    val card = Modifier.weight(1f).fillMaxHeight()
                    val source = if (tool.icon == "list-music") {
                        card.mochiNavSource(Page.HISTORY.name, 16.dp, container)
                    } else card
                    MochiSurface(source, color = container, onClick = {
                        if (tool.icon == "list-music") scores(true) else open(tool.title)
                    }) {
                        Column(Modifier.padding(16.dp).heightIn(min = 108.dp)) {
                            MochiListIconTile(tool.color, size = 34.dp) { Symbol(tool.icon, Color.White, 21) }
                            Spacer(Modifier.height(12.dp))
                            Text(tool.title, style = type.body.copy(fontWeight = FontWeight.SemiBold))
                            Spacer(Modifier.height(3.dp))
                            Text(tool.subtitle, style = type.footnote, color = colors.onSurfaceVariant)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
