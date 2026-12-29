package org.rhythmeta.rhymes.ui.settings.about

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
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.settings.Setting
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

internal enum class LicenseDocument(private val resource: Int, val asset: String) {
    CHINESE(R.string.text_chinese_translation, "licenses/LICENSE.zh-CN"),
    ENGLISH(R.string.text_english_original, "licenses/LICENSE"),
    INTER(R.string.text_inter_font, "licenses/Inter-OFL.txt"),
    SORA(R.string.text_sora_font, "fonts/Sora-OFL.txt");

    val title: String get() = appString(resource)
}

@Composable
internal fun LicensePage(back: () -> Unit, open: (LicenseDocument) -> Unit) {
    MochiLazyLargeTitleScaffold(appString(R.string.text_open_source_licenses), navigationIcon = { MochiBackButton(onClick = back) }) {
        item {
            MochiListSection(header = appString(R.string.text_project_license), footer = appString(R.string.text_the_chinese_translation_is_for_reference_the)) {
                MochiListRow("rhymes", subtitle = "GPL-3.0-only AND LicenseRef-GPLNC-1.0")
                Setting("languages", appString(R.string.text_chinese_translation)) { open(LicenseDocument.CHINESE) }
                Setting("file-text", appString(R.string.text_english_original)) { open(LicenseDocument.ENGLISH) }
            }
        }
        item {
            MochiListSection(header = appString(R.string.text_third_party_libraries)) {
                MochiListRow(appString(R.string.text_androidx_and_jetpack_compose), subtitle = "Apache-2.0")
                MochiListRow("Coil", subtitle = "Apache-2.0")
                MochiListRow("jFLAC", subtitle = "LGPL-2.1")
                MochiListRow("JOrbis", subtitle = "LGPL-2.1")
                MochiListRow(appString(R.string.text_kotlin_and_kotlinx_libraries), subtitle = "Apache-2.0")
                MochiListRow("Ktor", subtitle = "Apache-2.0")
                MochiListRow("Material Components", subtitle = "Apache-2.0")
                MochiListRow(appString(R.string.text_mochi_compose_icons_ios_and_nothing), subtitle = "Apache-2.0")
                MochiListRow(appString(R.string.text_okhttp_and_okio), subtitle = "Apache-2.0")
                MochiListRow("ONNX Runtime", subtitle = "MIT")
                MochiListRow(appString(R.string.text_shizuku_api_and_provider), subtitle = "MIT")
                MochiListRow("ZXing", subtitle = "Apache-2.0")
                Setting("type", appString(R.string.text_inter_font), "SIL OFL 1.1") { open(LicenseDocument.INTER) }
                Setting("type", appString(R.string.text_sora_font), "SIL OFL 1.1") { open(LicenseDocument.SORA) }
            }
        }
    }
}

@Composable
internal fun LicenseTextPage(document: LicenseDocument, back: () -> Unit) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState(listOf(appString(R.string.text_loading)), document) {
        value = withContext(Dispatchers.IO) {
            try {
                assets.open(document.asset).bufferedReader().use { it.readText() }
                    .trim().split(Regex("""\n{2,}"""))
            } catch (_: java.io.IOException) {
                listOf(appString(R.string.text_cannot_read_license_file))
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
