package org.rhythmeta.rhymes

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

private val blue = Color(0xFF3082EA)
private val green = Color(0xFF22A173)
private val violet = Color(0xFF8867CB)
private val orange = Color(0xFFE88930)
private val gray = Color(0xFF818894)

@Composable
private fun Setting(
    icon: String, color: Color, title: String, detail: String? = null, value: String? = null,
    toggle: Boolean? = null, enabled: Boolean = true, action: (() -> Unit)? = null,
) {
    MochiListRow(title = title, subtitle = detail, value = value, enabled = enabled,
        onClick = action, chevron = action != null && toggle == null,
        leadingStyle = MochiListLeadingStyle.Tile,
        leading = { MochiListIconTile(color) { Symbol(icon, Color.White, 18) } },
        trailing = if (toggle == null) null else ({
            MochiSwitch(toggle, onCheckedChange = null, enabled = enabled)
        }))
}

@Composable
internal fun SettingsPage(profile: Profile?, profiles: () -> Unit, staticData: () -> Unit, account: () -> Unit, pending: (String) -> Unit) {
    val mai = profile?.game != Game.CHUNITHM
    val prefs = LocalContext.current.getSharedPreferences("appearance", 0)
    var boxes by remember { mutableStateOf(prefs.getBoolean("boxes", false)) }
    @Composable fun link(icon: String, color: Color, title: String, subtitle: String) {
        Setting(icon, color, title, subtitle) { pending(title) }
    }
    MochiLargeTitleScaffold("设置") {
        MochiListSection(header = if (mai) "用户管理" else "用户") {
            Setting("users", blue, if (mai) "玩家档案" else "用户档案",
                if (mai) "管理多个用户档案，支持不同服务器" else "管理本地档案、头像和地区", action = profiles)
        }
        MochiListSection(header = "数据同步") {
            Setting("download", green, "静态数据", "更新并管理两个游戏的曲库", action = staticData)
            Setting("cloud", blue, "云端账户", "登录 Rhythmeta、管理备份", action = account)
        }
        MochiListSection(header = "成绩同步") {
            val summary = if (mai) "为任意服务器档案导入成绩" else "导入成绩"
            link("fish", blue, if (mai) "水鱼查分器" else "水鱼导入", summary)
            link("snowflake", violet, if (mai) "落雪咖啡屋" else "落雪导入", summary)
            if (mai) {
                when (profile?.server) {
                    Server.CN -> link("qr-code", green, "通过 SGWCMAID 导入", "为国服档案导入成绩")
                    Server.INTL -> link("globe", green, "通过 SDGA 导入", "为国际服档案导入成绩")
                    else -> Unit
                }
                link("download", orange, "从 AstroDX 导入", "通过 Shizuku 导入 AstroDX 成绩")
                if (profile?.server == Server.JP) link("history", green, "Otogame", "导入可获取的游玩记录")
                Setting("refresh-cw", gray, "同步成绩", "将新成绩上传至已绑定的水鱼查分器和落雪咖啡屋账户",
                    toggle = false, enabled = false)
            } else {
                if (profile.server == Server.JP) link("gamepad-2", green, "Otogame 导入", summary)
                if (profile.server == Server.CN) link("lock", green, "从 NET 导入", summary)
                link("file-input", orange, "存档导入", "导入游玩记录和最高成绩")
            }
        }
        MochiListSection(header = if (mai) "外观" else "主题") {
            link("palette", violet, "主题", "选择跟随系统、浅色或深色外观")
            Setting("scan", blue, if (mai) "显示扫描识别框" else "显示识别框", "在扫描结果中显示文字识别区域",
                toggle = boxes) {
                boxes = !boxes
                prefs.edit().putBoolean("boxes", boxes).apply()
            }
        }
        MochiListSection(header = "关于") {
            link("download", blue, "检查更新", "检查 main 分支的最新 CI 构建")
            Setting("cloud", green, "后端状态", value = "未连接")
            link("bug", orange, "发送日志", "收集应用诊断信息并分享，用于排查问题")
            Setting("info", gray, "版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        }
    }
}
