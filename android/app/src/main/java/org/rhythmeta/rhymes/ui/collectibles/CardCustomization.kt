package org.rhythmeta.rhymes.ui.collectibles

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.DataInputStream
import java.io.FileInputStream
import java.io.IOException
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.CardAppearance
import org.rhythmeta.rhymes.CardLabel
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal data class CardPatch(val index: Int, val x: Int, val y: Int, val image: ImageBitmap)

@Composable
internal fun rememberCardPatches(id: Int?): List<CardPatch> {
    val context = LocalContext.current.applicationContext
    return key(id) {
        produceState(emptyList<CardPatch>(), id) {
            if (id != null && id in 100000..109999) {
                value = withContext(Dispatchers.IO) {
                    try { readCardPatches(context, id) } catch (_: IOException) { emptyList() }
                }
            }
        }.value
    }
}

// assets/ongeki/cards.pack is uncompressed in the APK. Read only this card's
// entry using the offset table, independent of how many cards are installed.
private fun readCardPatches(context: Context, id: Int): List<CardPatch> {
    context.assets.openFd("ongeki/cards.pack").use { asset ->
        FileInputStream(asset.fileDescriptor).use { file ->
            val input = DataInputStream(file)
            fun int() = Integer.reverseBytes(input.readInt())
            fun short() = java.lang.Short.reverseBytes(input.readShort()).toInt()
            file.channel.position(asset.startOffset + (id - 100000) * 4)
            val offset = int()
            if (offset < 40000 || offset >= asset.length) return emptyList()
            file.channel.position(asset.startOffset + offset)
            return buildList {
                repeat(4) { index ->
                    val x = short()
                    val y = short()
                    val length = int()
                    if (length == 0) return@repeat
                    if (length !in 1..1_000_000) return emptyList()
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    val image = BitmapFactory.decodeByteArray(bytes, 0, length) ?: return emptyList()
                    add(CardPatch(index, x - 24, y - 21, image.asImageBitmap()))
                }
            }
        }
    }
}

@Composable
internal fun CardCustomization(
    mode: Int, settings: CardAppearance, patches: List<CardPatch>,
    update: (CardAppearance) -> Unit, done: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val layered = patches.isNotEmpty()
    MochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(MochiDefaults.sheetBackground()),
        header = {
            MochiSheetHeader(title = appString(R.string.og_customize), actions = {
                MochiBarIconButton(done, colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled)) {
                    Symbol("check", colors.onPrimary, label = appString(R.string.text_done))
                }
            })
        },
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        @Composable fun toggle(label: CardLabel, title: Int) {
            MochiListRow(appString(title), onClick = { update(settings.toggle(label)) },
                trailing = { MochiSwitch(settings.shows(label), onCheckedChange = null) })
        }
        MochiListSection(header = appString(when (mode) {
            0 -> R.string.og_original
            2 -> R.string.og_foil
            else -> R.string.og_standard
        }), footer = if (patches.isEmpty()) appString(R.string.og_no_layers) else null) {
            if (patches.isNotEmpty()) {
                toggle(CardLabel.ATTRIBUTE, R.string.og_attribute)
                toggle(CardLabel.RARITY, R.string.og_rarity)
                if (patches.any { it.index == 2 }) toggle(CardLabel.EMBLEM, R.string.og_emblem)
                if (patches.any { it.index == 3 }) toggle(CardLabel.NAME, R.string.og_name)
            }
            toggle(CardLabel.POWER, R.string.og_power)
            toggle(CardLabel.STARS, R.string.og_stars)
            toggle(CardLabel.SKILL, R.string.og_skill)
        }
        MochiListSection(header = appString(R.string.og_bloom_mark)) {
            MochiSegmentedControl(settings.bloom, { update(settings.withBloom(it)) },
                persistentListOf(appString(R.string.og_hidden), appString(R.string.og_kaika), appString(R.string.og_super)),
                Modifier.fillMaxWidth().padding(12.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiButton({ update(settings.preset(mode, hideAll = true, layered = layered)) }, Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
                Text(appString(if (layered) R.string.og_hide_all else R.string.og_hide_overlays))
            }
            MochiButton({ update(settings.preset(mode, hideAll = false, layered = layered)) }, Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
                Text(appString(R.string.og_defaults))
            }
        }
    }
}
