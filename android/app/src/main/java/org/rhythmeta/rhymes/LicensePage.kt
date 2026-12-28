package org.rhythmeta.rhymes

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

internal enum class LicenseDocument(val title: String, val asset: String) {
    CHINESE("中文译本", "licenses/LICENSE.zh-CN"),
    ENGLISH("英文正本", "licenses/LICENSE"),
    INTER("Inter 字体", "licenses/Inter-OFL.txt"),
    SORA("Sora 字体", "fonts/Sora-OFL.txt"),
}

@Composable
internal fun LicensePage(back: () -> Unit, open: (LicenseDocument) -> Unit) {
    MochiLazyLargeTitleScaffold("开源许可证", navigationIcon = { MochiBackButton(onClick = back) }) {
        item {
            MochiListSection(header = "项目许可证", footer = "中文译本仅供参考，以英文正本为准。") {
                MochiListRow("rhymes", subtitle = "GPL-3.0-only AND LicenseRef-GPLNC-1.0")
                Setting("languages", "中文译本") { open(LicenseDocument.CHINESE) }
                Setting("file-text", "英文正本") { open(LicenseDocument.ENGLISH) }
            }
        }
        item {
            MochiListSection(header = "第三方依赖") {
                MochiListRow("AndroidX 与 Jetpack Compose", subtitle = "Apache-2.0")
                MochiListRow("Coil", subtitle = "Apache-2.0")
                MochiListRow("jFLAC", subtitle = "LGPL-2.1")
                MochiListRow("JOrbis", subtitle = "LGPL-2.1")
                MochiListRow("Kotlin 与 kotlinx 系列库", subtitle = "Apache-2.0")
                MochiListRow("Ktor", subtitle = "Apache-2.0")
                MochiListRow("Material Components", subtitle = "Apache-2.0")
                MochiListRow("Mochi Compose、Icons、iOS 与 Nothing", subtitle = "Apache-2.0")
                MochiListRow("OkHttp 与 Okio", subtitle = "Apache-2.0")
                MochiListRow("ONNX Runtime", subtitle = "MIT")
                MochiListRow("Shizuku API 与 Provider", subtitle = "MIT")
                MochiListRow("ZXing", subtitle = "Apache-2.0")
                Setting("type", "Inter 字体", "SIL OFL 1.1") { open(LicenseDocument.INTER) }
                Setting("type", "Sora 字体", "SIL OFL 1.1") { open(LicenseDocument.SORA) }
            }
        }
    }
}

@Composable
internal fun LicenseTextPage(document: LicenseDocument, back: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(listOf("正在加载…"), document) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open(document.asset).bufferedReader().use { it.readText() }
                    .trim().split(Regex("""\n{2,}"""))
            } catch (_: java.io.IOException) {
                listOf("无法读取许可证文件")
            }
        }
    }
    MochiLazyLargeTitleScaffold(document.title, navigationIcon = { MochiBackButton(onClick = back) }) {
        items(paragraphs) { paragraph ->
            Text(paragraph, style = MochiTheme.textStyles.subhead,
                modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
}
