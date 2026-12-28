package org.rhythmeta.rhymes

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
private fun Setting(
    icon: String, title: String, detail: String? = null, value: String? = null,
    toggle: Boolean? = null, action: (() -> Unit)? = null,
) {
    MochiListRow(title = title, subtitle = detail, value = value,
        onClick = action, chevron = action != null && toggle == null,
        leading = { Symbol(icon) },
        trailing = if (toggle == null) null else ({
            MochiSwitch(toggle, onCheckedChange = null)
        }))
}

@Composable
internal fun SettingsPage(profile: Profile?, profiles: () -> Unit, staticData: () -> Unit, account: () -> Unit, theme: () -> Unit, importScores: (ScoreSource) -> Unit, archive: () -> Unit, astroDx: () -> Unit, otogame: () -> Unit, importNet: () -> Unit, sgwcmaid: () -> Unit, pending: (String) -> Unit) {
    val mai = profile?.game != Game.CHUNITHM
    val prefs = LocalContext.current.getSharedPreferences("appearance", 0)
    var boxes by remember { mutableStateOf(prefs.getBoolean("boxes", false)) }
    @Composable fun link(icon: String, title: String, subtitle: String) {
        Setting(icon, title, subtitle) { pending(title) }
    }
    MochiLargeTitleScaffold("设置") {
        MochiListSection(header = if (mai) "用户管理" else "用户") {
            Setting("users", if (mai) "玩家档案" else "用户档案",
                if (mai) "管理多个用户档案，支持不同服务器" else "管理本地档案、头像和地区", action = profiles)
        }
        MochiListSection(header = "数据同步") {
            Setting("download", "静态数据", "更新曲库，管理歌曲封面和扫描资源", action = staticData)
            Setting("cloud", "云端账户", "登录 Rhythmeta、管理备份", action = account)
        }
        MochiListSection(header = "成绩同步") {
            val summary = if (mai) "为任意服务器档案导入成绩" else "导入成绩"
            Setting("fish", "水鱼查分器", summary) { importScores(ScoreSource.FISH) }
            Setting("snowflake", "落雪咖啡屋", summary) { importScores(ScoreSource.LXNS) }
            if (mai) {
                when (profile?.server) {
                    Server.CN -> Setting("qr-code", "通过 SGWCMAID 导入", "为国服档案导入成绩", action = sgwcmaid)
                    Server.INTL -> link("globe", "通过 SDGA 导入", "为国际服档案导入成绩")
                    else -> Unit
                }
                Setting("download", "从 AstroDX 导入", "通过 Shizuku 导入 AstroDX 成绩", action = astroDx)
                if (profile?.server == Server.JP) Setting("history", "从 Otogame 导入", "同步日服近期游玩记录", action = otogame)
            } else {
                if (profile.server == Server.JP) Setting("history", "从 Otogame 导入", "同步日服近期游玩记录", action = otogame)
                if (profile.server == Server.CN) Setting("shield-check", "从 NET 导入", "通过微信授权同步国服最佳成绩", action = importNet)
                Setting("file-input", "存档导入", "导入游玩记录和最高成绩", action = archive)
            }
        }
        MochiListSection(header = if (mai) "外观" else "主题") {
            Setting("palette", "主题", "配色、液态玻璃、顶栏样式与界面缩放", action = theme)
            Setting("scan", if (mai) "显示扫描识别框" else "显示识别框", "在扫描结果中显示文字识别区域",
                toggle = boxes) {
                boxes = !boxes
                prefs.edit().putBoolean("boxes", boxes).apply()
            }
        }
        MochiListSection(header = "关于") {
            link("download", "检查更新", "检查 main 分支的最新 CI 构建")
            Setting("cloud", "后端状态", value = "未连接")
            link("bug", "发送日志", "收集应用诊断信息并分享，用于排查问题")
            Setting("info", "版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        }
    }
}
