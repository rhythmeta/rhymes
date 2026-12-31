package org.rhythmeta.rhymes.ui.song

import org.rhythmeta.rhymes.ui.components.sharedJacket
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.catalog.SongRow
import org.rhythmeta.rhymes.ui.catalog.displayTitle
import org.rhythmeta.rhymes.ui.components.JacketImage
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiLightboxState
import ui.feice.mochi.basic.MochiSurface
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.mochiLightboxSource
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiTheme

internal data class DetailTones(val background: Color, val surface: Color, val selected: Color, val accent: Color)

@Stable
internal class DetailColors(start: DetailTones, end: DetailTones, private val progress: State<Float>) {
    private fun tone(from: Color, to: Color) = derivedStateOf {
        when (val fraction = progress.value) {
            0f -> from
            1f -> to
            else -> lerp(from, to, fraction)
        }
    }
    val background by tone(start.background, end.background)
    val surface by tone(start.surface, end.surface)
    val selected by tone(start.selected, end.selected)
    val accent by tone(start.accent, end.accent)
}

private fun Modifier.dashedCapsuleBorder(color: Color): Modifier = drawWithCache {
    val stroke = 1.dp.toPx()
    val inset = stroke / 2f
    val effect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
    val radius = ((size.height - stroke) / 2f).coerceAtLeast(0f)
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = stroke, pathEffect = effect),
        )
    }
}

@Composable
internal fun DetailCard(colors: DetailColors, content: @Composable ColumnScope.() -> Unit) {
    MochiSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = MochiTheme.shapes.extraLarge,
        color = colors.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

@Composable
private fun SongArtist(artist: String, colors: DetailColors, copy: () -> Unit) {
    MochiMarqueeText(artist, Modifier.fillMaxWidth().clickable(onClick = copy),
        color = colors.accent, style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Medium))
}

@Composable
internal fun SongHeader(
    row: SongRow, game: Game, colors: DetailColors, version: String?, model: String?, jacketSource: String?,
    communityAliases: List<String>, lightbox: MochiLightboxState, canAct: () -> Boolean,
    showMessage: (String) -> Unit, onScheme: (MochiColorScheme) -> Unit,
) {
    val context = LocalContext.current
    val song = row.song
    val catalog = LocalCatalogs.current[game]
    val styles = MochiTheme.textStyles
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(value, value))
        showMessage(appString(R.string.text_copied))
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val jacketKey = "jacket:${row.source}"
        MochiContextMenu(
            items = jacketMenuItems(model, row.displayTitle, showMessage),
            enabled = model != null,
            shape = MochiTheme.shapes.extraLarge,
            cornerRadius = 28.dp,
        ) {
            MochiSurface(
                modifier = Modifier.size(220.dp).mochiLightboxSource(lightbox, jacketKey, cornerRadius = 28.dp),
                shape = MochiTheme.shapes.extraLarge,
                color = Color.Transparent,
                onClick = if (model != null) ({ if (canAct()) lightbox.open(jacketKey) }) else null,
            ) {
                Box(Modifier.fillMaxSize().sharedJacket(jacketSource, 28.dp).background(colors.surface),
                    contentAlignment = Alignment.Center) {
                    Symbol("music", colors.accent, 56)
                    if (model != null) JacketImage(model, row.title, Modifier.fillMaxSize(), onScheme = onScheme)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val title = row.displayTitle
        val artist = song?.artist?.ifBlank { appString(R.string.text_unknown_artist) } ?: row.subtitle
        MochiMarqueeText(title, Modifier.fillMaxWidth().clickable { copy(title) },
            color = MochiTheme.colorScheme.onSurface,
            style = styles.headlineMedium.copy(fontWeight = FontWeight.Bold))
        SongArtist(artist, colors) { copy(artist) }
        if (song == null) return@Column
        val communityKeys = remember(communityAliases) {
            communityAliases.map { it.trim().lowercase() }.toSet()
        }
        val aliases = remember(catalog, song, communityAliases) {
            val staticAliases = catalog?.aliasIndex?.aliasesFor(song, catalog.aliases).orEmpty()
            (staticAliases + communityAliases).map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(song.title, true) }.distinctBy { it.lowercase() }
                .map { it to (it.lowercase() in communityKeys) }
        }
        if (aliases.isNotEmpty()) {
            LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(aliases, key = { it.first }) { (alias, isCommunity) ->
                    if (isCommunity) {
                        Box(Modifier.dashedCapsuleBorder(colors.accent.copy(alpha = 0.6f))) {
                            MochiChip(label = alias, selected = false, onClick = { copy(alias) })
                        }
                    } else {
                        MochiChip(label = alias, selected = false, onClick = { copy(alias) })
                    }
                }
            }
        }
        val info = listOfNotNull(
            song.bpm?.let { "timer" to it.toString().removeSuffix(".0") },
            song.category.ifBlank { if (game == Game.MAIMAI) "maimai" else "" }.takeIf { it.isNotBlank() }?.let { "grid-2x2" to it },
            version?.takeIf { it.isNotBlank() }?.let { "disc-3" to it },
            song.releaseDate?.takeIf { it.isNotBlank() }?.let { "calendar-days" to it },
        )
        if (info.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                val columns = if (info.size == 3 || maxWidth >= 520.dp) info.size else 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    info.chunked(columns).forEach { line ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            line.forEach { (icon, value) ->
                                MochiChip(
                                    label = value, selected = false, onClick = { copy(value) },
                                    leadingIcon = { Symbol(icon, MochiTheme.colorScheme.onSurfaceVariant, 15) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SongRegions(song: CatalogSong, game: Game, colors: DetailColors) {
    val catalog = LocalCatalogs.current[game]
    val theme = MochiTheme.colorScheme
    val regions = remember(catalog, song) {
        listOf(Triple(Server.JP, "🇯🇵", appString(R.string.text_region_japan)), Triple(Server.INTL, "🌏", appString(R.string.text_region_intl)), Triple(Server.CN, "🇨🇳", appString(R.string.text_region_china)))
            .filter { it.first in game.servers }
            .map { (server, flag, name) ->
                Triple(flag, name, catalog?.songs?.get(server)?.firstOrNull { it.id == song.id }?.playable == true)
            }
    }
    DetailCard(colors) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            regions.forEach { (flag, name, playable) ->
                RegionFlag(flag, name, playable, colors.accent)
            }
            if (game == Game.MAIMAI) {
                Spacer(Modifier.weight(1f))
                val tint = if (song.locked) {
                    if (theme.isDark) Color(0xFFD98B8B) else Color(0xFFB45F62)
                } else if (theme.isDark) Color(0xFF8FBC98) else Color(0xFF5F916B)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Symbol(if (song.locked) "lock" else "lock-open", tint, 16)
                    Text(if (song.locked) appString(R.string.text_lock_required) else appString(R.string.text_no_lock), color = tint, style = MochiTheme.textStyles.footnote)
                }
            }
        }
    }
}

@Composable
private fun RegionFlag(flag: String, name: String, playable: Boolean, accent: Color) {
    val theme = MochiTheme.colorScheme
    val appearance = if (playable) Modifier else Modifier.drawWithCache {
        val paint = Paint().apply {
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        }
        val bounds = Rect(Offset.Zero, size)
        onDrawWithContent {
            drawContext.canvas.withSaveLayer(bounds, paint) { drawContent() }
        }
    }
    Column(modifier = appearance, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            flag,
            style = MochiTheme.textStyles.navTitle.copy(fontSize = 20.sp),
            modifier = Modifier.alpha(if (playable) 1f else 0.55f),
        )
        Text(
            name,
            style = MochiTheme.textStyles.footnote,
            color = if (playable) accent else theme.onSurface.copy(alpha = 0.55f),
        )
    }
}

private fun Context.openSongSearch(youtube: Boolean, query: String): Boolean {
    fun open(url: String, packageName: String? = null) = runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(packageName))
    }.isSuccess

    if (youtube) return open("https://www.youtube.com/results?search_query=$query")
    val search = "bilibili://search?keyword=$query"
    return open(search, "tv.danmaku.bili") ||
        open(search, "tv.danmaku.bilibilihd") ||
        open(search) ||
        open("https://search.bilibili.com/all?keyword=$query")
}

@Composable
internal fun SongSearch(title: String, game: Game, colors: DetailColors, showMessage: (String) -> Unit) {
    val context = LocalContext.current
    val dark = MochiTheme.colorScheme.isDark
    val query = Uri.encode("${games[game.ordinal]} $title")
    DetailCard(colors) {
        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (youtube in listOf(true, false)) {
                val fg = if (youtube) {
                    if (dark) Color(0xFFFFA0A9) else Color(0xFFC92D3B)
                } else if (dark) Color(0xFF8BDCF7) else Color(0xFF007EAA)
                MochiButton(
                    onClick = {
                        if (!context.openSongSearch(youtube, query)) showMessage(appString(R.string.text_could_not_open_search))
                    },
                    modifier = Modifier.weight(1f),
                    style = MochiButtonStyle.Tonal,
                    colors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(
                        container = fg.copy(alpha = if (dark) 0.20f else 0.12f),
                        content = fg,
                        pressedContainer = fg.copy(alpha = if (dark) 0.28f else 0.20f),
                        glow = fg.copy(alpha = 0.16f),
                    ),
                ) {
                    Symbol(if (youtube) "play" else "music", fg, 17)
                    Text(if (youtube) "YouTube" else "bilibili", color = fg, style = MochiTheme.textStyles.subhead, maxLines = 1)
                }
            }
        }
    }
}
